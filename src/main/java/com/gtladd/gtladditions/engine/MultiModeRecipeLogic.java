package com.gtladd.gtladditions.engine;

import org.gtlcore.gtlcore.api.capability.IMERecipeHandler;
import org.gtlcore.gtlcore.api.machine.multiblock.ParallelMachine;
import org.gtlcore.gtlcore.api.machine.trait.IRecipeCapabilityMachine;
import org.gtlcore.gtlcore.api.machine.trait.MEPatternRecipeHandlePart;
import org.gtlcore.gtlcore.api.recipe.RecipeResult;
import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper;
import org.gtlcore.gtlcore.common.machine.multiblock.part.ae.MERecipePatternBufferPartMachine;
import org.gtlcore.gtlcore.common.machine.trait.MultipleRecipesLogic;

import com.gregtechceu.gtceu.api.capability.IEnergyContainer;
import com.gregtechceu.gtceu.api.capability.recipe.RecipeCapability;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiController;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiPart;
import com.gregtechceu.gtceu.api.machine.multiblock.WorkableElectricMultiblockMachine;
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.GTRecipeType;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import com.gtladd.gtladditions.api.machine.IRecipeSearchProvider;
import com.gtladd.gtladditions.api.machine.IThreadedRecipeMachine;
import com.gtladd.gtladditions.api.recipe.OptimizedRecipeSearch;
import com.gtladd.gtladditions.api.recipe.ledger.RecipeSearchContext;
import com.gtladd.gtladditions.engine.ConcurrentRecipeEngine.Thread;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 挂在 {@link RecipeLogic} 上，让一台机器同时推进多条配方。
 *
 * <p>
 * 本类只做四件事：每 tick 驱动 {@link ConcurrentRecipeEngine}、把第 0 条批次的进度回写给
 * GUI/Jade、按需订阅 tick、转发存读档。找配方 / 扣料 / 诊断分别在
 * {@link BatchFinder}、{@link BatchDiagnostics}。
 *
 * <p>
 * 整体覆写且从不调 {@code super.serverTick()}：配方的挑选与扣料必须由引擎独占。
 * 基类的 {@code isActive} 没有 setter，故本类用 {@code setStatus} 驱动 {@code isWorking()}。
 *
 * @see IThreadedRecipeMachine
 * @see ConcurrentRecipeEngine
 */
public class MultiModeRecipeLogic extends MultipleRecipesLogic implements IThreadBatchLogic {

    /** 并发批次表（纯调度，不依赖任何机器类；见 {@link ConcurrentRecipeEngine}）。 */
    private final ConcurrentRecipeEngine engine = new ConcurrentRecipeEngine();

    /** 机器侧契约（构造时由传入的 machine 强转得到）。 */
    private final IThreadedRecipeMachine threaded;

    /** 找配方（跨表 / 分片 / 并行额度）。 */
    private final BatchFinder finder;

    /** 只在有空位要开批时启用。 */
    private final RecipePrefetchQueue prefetch = new RecipePrefetchQueue();

    /** 诊断（拒绝原因 / 扫描明细 / 缺料探测）。 */
    private final BatchDiagnostics diag;

    private boolean scanForced;

    /** 料池 domain 搜索上下文（每 tick 重建一次快照，跨 tick 保留部件/账本结构）。 */
    private WorkableElectricMultiblockMachine domainHost;
    private RecipeSearchContext domainCtx;

    private long domainCandidateTick = Long.MIN_VALUE;
    private GTRecipeType domainCandidateType;
    private List<GTRecipe> domainCandidateSnapshot;

    /** 本 tick / 上一 tick 实际付出去的 EU/t（供 Jade 显示真实耗电）。 */
    private double tickEUt;
    private double lastTickEUt;

    /**
     * 并发模式关闭时由它代跑（gtlcore 的 {@code MultipleRecipesLogic}，= 移植前的多方块逻辑）；
     * 并发模式才轮到本引擎接管。见 {@link #serverTick()} 的闸门与 {@link #tickOriginal()}。
     */
    private RecipeLogic original;

    /** 当前是不是引擎接管：true = 引擎；false = 原逻辑在跑（仅 {@link #original} != null 时可能为 false）。 */
    private boolean engineMode = true;

    private boolean originalWorkingSynced;

    private boolean originalCreateFailed;

    /**
     * @param machine 必须同时实现 {@link IRecipeLogicMachine} 与 {@link IThreadedRecipeMachine}
     *                （否则构造时强转会抛 {@link ClassCastException}）
     */
    public MultiModeRecipeLogic(IRecipeLogicMachine machine) {
        super((ParallelMachine) machine);
        this.threaded = (IThreadedRecipeMachine) machine;
        this.diag = new BatchDiagnostics(machine);
        this.finder = new BatchFinder(machine, this, engine, diag);
        // 构造期不能创建原逻辑：mixin 会在 MultipleRecipesLogic 构造里做强转，且机器此时
        // 还没初始化完（碰 IvNativeAccess 会 NPE）。改由 updateEngineGate() 惰性创建。
    }

    /**
     * 并发模式 ⇒ 引擎接管；其它模式 ⇒ 交回原逻辑（gtlcore {@code MultipleRecipesLogic}），
     * 引擎只把它的进度镜像过来。切换时清空另一方状态，每 tick 检测一次。
     */
    private void updateEngineGate() {
        if (threaded.engineEngaged()) {
            if (!engineMode) {
                engineMode = true;
                if (original != null) {
                    original.resetRecipeLogic();   // 交回引擎：原逻辑的进度/配方作废
                }
            }
            return;
        }
        // 并发模式关闭 ⇒ 需要原逻辑：第一次真的要用时才创建（构造期不能建，见构造函数注释）。
        if (original == null && !originalCreateFailed) {
            try {
                original = threaded.createEngineFallbackLogic();
                if (original == null && machine instanceof org.gtlcore.gtlcore.api.machine.multiblock.ParallelMachine parallelMachine) {
                    original = new OriginalRecipesLogic(parallelMachine);
                }
                if (original == null) {
                    // 机器既没自带原逻辑、也不是 ParallelMachine ⇒ 没有可回退的东西：
                    // 记下「已尝试」，别每 tick 再试一次。
                    originalCreateFailed = true;
                }
            } catch (Throwable ignored) {
                original = null;
                originalCreateFailed = true;
            }
        }
        if (original != null && engineMode) {
            engineMode = false;
            originalWorkingSynced = false;
            engine.resetRecipeLogic();     // 交回原逻辑：批次清空（已扣料不退）
            endDomainCycle();
            resetPrefetch();
        }
    }

    /** 原逻辑是否正在代跑（并发模式关闭且已建出回退逻辑时为 true）。 */
    private boolean originalActive() {
        return original != null && !engineMode;
    }

    /**
     * 原逻辑代跑一 tick，并把它的公开读数镜像进本类的同步字段 —— 客户端读的是本类字段，
     * 原逻辑不参与同步。
     */
    private void tickOriginal() {
        // 第一次代跑时把「允许工作」开关同步给原逻辑（构造期不能碰，见构造函数注释）。
        if (!originalWorkingSynced) {
            originalWorkingSynced = true;
            try {
                original.setWorkingEnabled(isWorkingEnabled());
            } catch (Throwable t) {
                // 上游 mixin 偶发抛错也不能让机器停摆：保持原逻辑默认（允许工作）。
            }
        }
        original.serverTick();
        this.progress = original.getProgress();
        this.duration = original.getDuration();
        this.lastRecipe = original.getLastRecipe();
        this.totalContinuousRunningTime = original.getTotalContinuousRunningTime();
        Status status = original.getStatus();
        if (status != getStatus()) {
            setStatus(status);
        }
    }

    /**
     * 原逻辑外壳：gtlcore {@code MultipleRecipesLogic}，但<b>绝不自己订阅 tick</b>
     * —— 驱动权统一在 {@link MultiModeRecipeLogic#serverTick()}（否则同一个逻辑会被 tick 两次）。
     */
    private static final class OriginalRecipesLogic
                                                    extends org.gtlcore.gtlcore.common.machine.trait.MultipleRecipesLogic {

        OriginalRecipesLogic(org.gtlcore.gtlcore.api.machine.multiblock.ParallelMachine machine) {
            super(machine);
        }

        @Override
        public void updateTickSubscription() {
            // 由通用引擎统一驱动，这里必须是空实现（双推会把进度/扣料翻倍）。
        }
    }

    /**
     * 每个 server tick：推进引擎 → 展示回写 → 闲时退订。
     *
     * <p>
     * 订阅由 {@link #updateTickSubscription()} 按需管理 —— 没批次、没料、没 ME 样板仓时直接
     * 退订，不再每 tick 进回调。<b>绝不调 {@code super.serverTick()}</b>，否则会抢配方、
     * 抢扣料，且空闲自退订会摘掉订阅。
     */
    @Override
    public void serverTick() {
        if (isSuspend()) {
            return;
        }
        updateEngineGate();
        if (originalActive()) {
            scanForced = false;
            tickOriginal();
            maybeIdleUnsubscribe();
            return;
        }
        scanForced = false;
        // 队列只装静态配方表候选，主线程取用时仍走完整匹配/扣料链（见 BatchFinder.prefetchedCandidate）。
        updatePrefetchQueue();
        // 多方块部件级的「每 tick 工作钩子」（维护仓/消声仓/模块等）：GTCEu 的单配方逻辑
        // 每 tick 在 handleRecipeWorking 里调一次 machine.onWorking()，返回 false ⇒ 整机等待。
        // 本引擎有 N 条批次，但部件钩子只能按机器每 tick 调一次（调 N 次会把部件 upkeep 放大 N 倍）。
        if (!engine.isEmpty() && !machine.onWorking()) {
            setWaiting(null);
            return;
        }
        // ①②③：逐条推进 → 摘掉涨满的 → 有空位就通过 finder.lookupRecipe 开新线程
        beginDomainCycle();
        finder.beginTick();
        lastTickEUt = tickEUt;
        tickEUt = 0D;
        engine.tick(this);
        // ④ 展示回写：把第 0 条批次的进度写进基类的同步字段（GUI/Jade/TOP 由此看到进度条）
        writeDisplay();
        writeStatus();
        maybeIdleUnsubscribe();
    }

    /**
     * 只在「独立线程开 + 还有空位」时需要预取：虚拟线程后台展开<b>静态配方表</b>，
     * 主线程 {@code BatchFinder} 从队列 poll 候选。线程开满时停线程省 CPU。
     */
    private void updatePrefetchQueue() {
        boolean need = engine.size() < Math.max(1, slotCount()) && finder.wantedFallback();
        if (need) {
            prefetch.setScanTypes(machine.getRecipeTypes());
        }
        prefetch.tick(need);
    }

    /** 供 {@link BatchFinder} 从共享队列取预取候选（null = 队列空，回退原扫描）。 */
    @Override
    @Nullable
    public GTRecipe prefetchedCandidate() {
        return prefetch.poll();
    }

    /** 切模式 / 拆机 / 结构失形：停线程并清空队列。 */
    public void resetPrefetch() {
        prefetch.reset();
        prefetch.enable();
    }

    /** ④ 展示回写：全部批次的平均完成度 → 基类同步字段；空表 → 清零并置 IDLE。 */
    private void writeDisplay() {
        if (!engine.isEmpty()) {
            Thread primary = engine.get(0);
            this.lastRecipe = primary.recipe;
            long sumProgress = 0L;
            long sumDuration = 0L;
            for (int i = 0; i < engine.size(); i++) {
                Thread batch = engine.get(i);
                sumProgress += Math.max(0, batch.progress);
                sumDuration += Math.max(1, batch.duration);
            }
            this.duration = primary.duration;
            double ratio = (double) sumProgress / (double) Math.max(1L, sumDuration);
            long scaled = this.duration <= 0 ? 0L : (long) (ratio * this.duration);
            this.progress = (int) Math.clamp(scaled, 0L, this.duration);
            if (!isWorking()) {
                setStatus(Status.WORKING);
            }
        } else {
            this.progress = 0;
            this.duration = 0;
            if (!isIdle()) {
                setStatus(Status.IDLE);
            }
        }
    }

    /**
     * core 的面板/Jade 从 {@code RecipeResult} 读工作状态，而引擎从不调 setter ⇒ 一直是空的。
     * 这里保守回写：有批次 ⇒ SUCCESS；其余不写，保留原值。
     */
    private void writeStatus() {
        try {
            if (!engine.isEmpty()) {
                RecipeResult.of(machine, RecipeResult.SUCCESS);
                RecipeResult.ofWorking(machine, RecipeResult.SUCCESS);
            }
        } catch (Throwable ignored) {
            // 显示层不能影响生产：任何异常都吞掉。
        }
    }

    /**
     * 必须覆写：基类 {@code setProgress} 只写显示镜像字段，而本引擎的进度在批次表里，
     * 外部（无线时间扭曲者之类）改它等于没发生 —— 电被扣了、进度条一格没动。
     *
     * <p>
     * 只推第 0 条并封顶到它的总时长：外部计费口径是「单条批次」，平摊给 N 条等于用 1/N 的
     * 价钱买 N 倍工作量，每条都加满则是 N 倍白送。外部传更小的进度不接受，回退走 resetRecipeLogic。
     */
    @Override
    public void setProgress(int progress) {
        if (!originalActive() && !engine.isEmpty()) {
            int delta = progress - this.progress;
            if (delta > 0) {
                Thread primary = engine.get(0);
                primary.progress = Math.min(primary.duration, primary.progress + delta);
                writeDisplay();
            }
            return;
        }
        super.setProgress(progress);
    }

    /**
     * 按需订阅：暂停 / 逻辑不可用 ⇒ 不订阅；有批次 / {@link #pokeScan()} 强制 ⇒ 订阅；
     * 空表但有料（含 ME 样板仓）⇒ 订阅（要继续扫）；空表且无料 ⇒ 退订。
     *
     * <p>
     * 唤醒由各方块的 handler changed-listener 保证（放料/抽料/AE 推样板/切配方表都会调本方法）。
     */
    @Override
    public void updateTickSubscription() {
        // 只有“机器自己的 recipeLogic 就是本对象”时才由我们管理订阅。
        // 外壳的 serverTick() 再调 delegate.serverTick() —— 这里绝不能给 delegate 再挂一份，
        // 否则同一条逻辑会被 tick 两次。
        if (!ownsTickSubscription()) {
            return;
        }
        if (wantsTick()) {
            if (subscription == null || !subscription.isStillSubscribed()) {
                subscription = machine.self().subscribeServerTick(this::serverTick);
                // 基类这些路径都会调本方法）⇒ 立刻清空扫描退避，保证首件不被空转退避拖慢。
                finder.clearCooldowns();
            }
        } else if (subscription != null) {
            subscription.unsubscribe();
            subscription = null;
        }
    }

    /** 机器自己的 {@code getRecipeLogic()} 是不是本对象（NAC 外壳的 delegate 返回 false）。 */
    private boolean ownsTickSubscription() {
        return machine.getRecipeLogic() == this;
    }

    /** 本 tick 要不要被 tick（= 要不要订阅）。 */
    private boolean wantsTick() {
        if (isSuspend() || !machine.isRecipeLogicAvailable()) {
            return false;
        }
        if (!engine.isEmpty() || scanForced) {
            return true;
        }
        if (originalActive() && (original.isWorking() || original.isWaiting() || original.isActive())) {
            return true;
        }
        return hasAnyItemOrFluidInput();
    }

    /** 空闲收尾：空表 + 无料 + 没被强制 ⇒ 交给 {@link #updateTickSubscription()} 退订。 */
    private void maybeIdleUnsubscribe() {
        if (!ownsTickSubscription()) {
            return;
        }
        if (originalActive() && (original.isWorking() || original.isWaiting())) {
            return;
        }
        if (engine.isEmpty() && !scanForced && !hasAnyItemOrFluidInput()) {
            updateTickSubscription();
        }
    }

    /**
     * AE 推样板 / 换电路 / 换模式后调用：旧版要等 {@code IDLE_COOLDOWN_TICKS} 才重扫，
     * 大单首件会被玩家感知成「下单卡住」；现在推送成功当 tick 就能开始找配方。
     */
    public void pokeScan() {
        finder.clearCooldowns();
        engine.pokeOpen();
        if (originalActive()) {
            original.markLastRecipeDirty();
        }
        scanForced = true;
        updateTickSubscription();
    }

    /**
     * 只读「是否在干活」：基类字段 {@code isActive} 是 private 且无 setter，子类写不进去
     * ⇒ 覆写这个 public 读数口，用「批次表非空」回答同一个问题
     * （与「把 {@code isActive} 写成 true」语义一致，见类注释）。
     *
     * <p>
     * 批次表不参与网络同步，客户端只能靠同步过来的 {@code isWorking()} 判断工作状态。
     */
    @Override
    public boolean isActive() {
        return isWorking() || !engine.isEmpty() || (originalActive() && original.isActive());
    }

    /**
     * 结构失形 / 手动复位：基类只会清它自己的字段，批次表得由本类补一句清空，
     * 否则重形成后旧批次还挂着。已扣的料不退回（与单配方语义一致）。
     */
    @Override
    public void resetRecipeLogic() {
        super.resetRecipeLogic();
        engine.clear();
        engine.pokeOpen();
        onStructureInvalid();
        if (original != null) {
            original.resetRecipeLogic();
        }
        finder.reset();
        endDomainCycle();
        resetPrefetch();
    }

    /**
     * 存自定义持久化数据：先让基类照旧存它自己的字段，再把批次表写成一个<b>追加键</b>
     * （{@link ConcurrentRecipeEngine#TAG_BATCHES}）⇒ 不新增任何 {@code @Persisted} 字段。
     */
    @Override
    public void saveCustomPersistedData(@NotNull CompoundTag tag, boolean forDrop) {
        // 再让本类写权威值覆盖（引擎接管时以批次表为准）。
        if (original != null) {
            original.saveCustomPersistedData(tag, forDrop);
        }
        super.saveCustomPersistedData(tag, forDrop);
        engine.save(tag);
    }

    /**
     * 读档：先让基类读回自己的字段，再让引擎清空并重建批次表（坏档由引擎内部跳过）。
     */
    @Override
    public void loadCustomPersistedData(@NotNull CompoundTag tag) {
        if (original != null) {
            original.loadCustomPersistedData(tag);
        }
        super.loadCustomPersistedData(tag);
        finder.reset();
        endDomainCycle();
        resetPrefetch();
        engine.load(tag);
    }

    // ================= 引擎 ↔ 机器的小桥（把 protected 字段收在子类里） =================

    /**
     * 配方修改器：{@code ocParams}/{@code ocResult} 是 {@link RecipeLogic} 的 protected 字段，
     * 只有子类能碰，所以收在这里由 {@link BatchFinder} 调用。
     */
    public GTRecipe modifyRecipe(GTRecipe raw) {
        return machine.fullModifyRecipe(raw.copy(), ocParams, ocResult);
    }

    /** 每 tick 输入的 chance cache（{@link RecipeLogic#getChanceCaches()} 的子类读口）。 */
    public Map<RecipeCapability<?>, Object2IntMap<?>> chanceCaches() {
        return getChanceCaches();
    }

    // ================= 跨配方读数 =================

    /** {@code selected} 经改写后 id 可能被换掉；这里记「selected → raw」，让去重按原始配方记账。 */
    private final Map<ResourceLocation, ResourceLocation> realRecipeIds = new HashMap<>();

    /** 在跑线程占用的配方 id（复用同一份，调用方只在本次 lookup 内同步读取）。 */
    private final ObjectSet<ResourceLocation> runningIdsScratch = new ObjectOpenHashSet<>();

    /** 当前线程数（机器自己的固定/按模块计算值）。 */
    public int getThread() {
        return Math.max(1, threaded.baseThreads());
    }

    /** 同时跑几条：机器线程数除以 {@link IThreadedRecipeMachine#SLOT_DIVISOR}。 */
    public int slotCount() {
        return Math.max(1, getThread() / IThreadedRecipeMachine.SLOT_DIVISOR);
    }

    /** 结构失形 / 复位：已用配方全部作废。 */
    public void onStructureInvalid() {
        realRecipeIds.clear();
    }

    /**
     * {@code raw} 是配方表里的原始配方，{@code selected} 是经修改器/准确并行改写后的副本
     * （它的 id 可能已被换掉）。本方法把两者登记进还原表，并返回<b>原始配方 id</b>——
     * 让去重与诊断都按配方定义记账，而不是按某次改写的临时 id。
     */
    public void getRealRecipe(@Nullable GTRecipe raw, @Nullable GTRecipe selected) {
        ResourceLocation rawId = raw == null ? null : raw.getId();
        ResourceLocation selectedId = selected == null ? null : selected.getId();
        if (rawId != null && selectedId != null && !rawId.equals(selectedId)) {
            if (realRecipeIds.size() >= 256) {
                realRecipeIds.clear();
            }
            realRecipeIds.put(selectedId, rawId);
        }
    }

    /** 把（可能被改写的）配方 id 还原成配方表原始 id；没登记过就原样返回。 */
    public ResourceLocation realIdOf(@Nullable ResourceLocation id) {
        if (id == null) return null;
        ResourceLocation real = realRecipeIds.get(id);
        return real != null ? real : id;
    }

    @Override
    public ObjectSet<ResourceLocation> runningRecipeIds() {
        ObjectSet<ResourceLocation> ids = runningIdsScratch;
        ids.clear();
        for (int i = 0; i < engine.size(); i++) {
            GTRecipe recipe = engine.get(i).recipe;
            if (recipe != null) {
                ids.add(realIdOf(recipe.getId()));
            }
        }
        return ids;
    }

    @Override
    public void noteThreadOpened(@Nullable GTRecipe raw, @Nullable GTRecipe selected) {
        getRealRecipe(raw, selected);
    }

    @Override
    public int parallelBudget() {
        return Math.max(1, threaded.parallelMultiplier());
    }

    @Override
    public RecipeLogic asRecipeLogic() {
        return this;
    }

    /** 宿主机器：就是基类的 {@code machine} 字段（{@code IRecipeLogicMachine}）。 */
    @Override
    public IRecipeLogicMachine machine() {
        return machine;
    }

    /** 同时能跑几条：{@link #slotCount()}。 */
    @Override
    public int slots() {
        return slotCount();
    }

    /**
     * GTO 式开线程：{@link BatchFinder#lookupRecipe(BatchFinder.RecipeCharge)} 内部完成
     * check → commit，返回已经扣好料的配方；这里只包成一条 {@link Thread}。
     */
    @Override
    public Thread openThread() {
        GTRecipe recipe = finder.lookupRecipe(new ThreadCharge());
        if (recipe == null) {
            return null;
        }
        return new Thread(recipe, engine.allocId());
    }

    /** 每 tick 输入：只有 EU，够就扣、不够原地等。 */
    @Override
    public boolean[] tickInputs(List<Thread> group) {
        int size = group.size();
        boolean[] paid = new boolean[size];
        if (size <= 0) {
            return paid;
        }
        long eu = group.getFirst().eut;
        if (eu <= 0L) {
            for (int i = 0; i < size; i++) {
                paid[i] = true;
            }
            return paid;
        }
        IEnergyContainer container = getMachine().getEnergyContainer();
        for (int i = 0; i < size; i++) {
            if (container.getEnergyStored() < eu) {
                break;
            }
            container.changeEnergy(-eu);
            paid[i] = true;
            tickEUt += eu;
        }
        return paid;
    }

    /** 线程收尾出料。 */
    @Override
    public void finishOutputs(Thread thread) {
        onBatchFinished();
        finishRecipeOutputs(thread.recipe);
    }

    /** 原子扣料：{@code beforeWorking} → {@code preWorking} → 扣输入；扣不齐就收尾并拒绝，绝不吞料。 */
    boolean consumeInputs(GTRecipe recipe) {
        if (!machine.beforeWorking(recipe)) {
            diag.reject("beforeWorking 拒绝（线圈温度/配方门槛）: " + recipe.getId(), null, null);
            return false;
        }
        recipe.preWorking(machine);
        if (!RecipeRunnerHelper.handleRecipeInput(machine, recipe)) {
            diag.reject("扣料失败(输入仓/ME样板仓不够): " + recipe.getId(), null, null);
            machine.afterWorking();
            return false;
        }
        finder.clearCooldowns();
        return true;
    }

    /** 批次收尾：机器收尾 → {@code postWorking} → 出料。 */
    void finishRecipeOutputs(GTRecipe recipe) {
        try {
            machine.afterWorking();
        } catch (Throwable ignored) {}
        try {
            recipe.postWorking(machine);
        } catch (Throwable ignored) {}
        try {
            if (!RecipeRunnerHelper.handleRecipeOutput(machine, recipe)) {
                diag.reject("出料失败（输出仓放不下/被拒）: " + recipe.getId(), recipe, null);
            }
        } catch (Throwable ignored) {}
    }

    /** {@link BatchFinder.RecipeCharge} 的机器侧实现：只读匹配交给 GTCEu，真正提交走 {@link #consumeInputs}。 */
    private final class ThreadCharge implements BatchFinder.RecipeCharge {

        private GTRecipe recipe;

        @Override
        public boolean check(GTRecipe recipe) {
            this.recipe = recipe;
            return org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper
                    .matchRecipeInput(machine, recipe);
        }

        @Override
        public boolean commit() {
            if (recipe == null || !consumeInputs(recipe)) {
                return false;
            }
            // 真扣料后把同一 tick 的料池账本一起减掉：否则后续线程会重复吃同一份料。
            if (domainCtx != null) {
                domainCtx.deductConsumed(recipe);
            }
            return true;
        }

        @Override
        public void rollback() {
            // commit 之前没有副作用；真正的扣料是原子的，失败不留下半份库存。
        }
    }

    /**
     * 批次完成回调（<b>出料之前</b>）：子类可在这里记账、或改这条配方的产出。
     * 默认空实现 ⇒ 其它机器行为逐字不变。
     */
    protected void onBatchFinished() {}

    // ================= 只读读数（Jade / 面板 / 子类） =================

    /** 当前在跑的批次数（Jade/面板读取用）。 */
    public int runningBatches() {
        return originalActive() ? 0 : engine.size();
    }

    /** 上一 tick 实际付出去的 EU/t 总和；等电的线程不计入。 */
    @Override
    public long deliveredEUt() {
        if (originalActive()) {
            return 0L;
        }
        return lastTickEUt >= (double) Long.MAX_VALUE ? Long.MAX_VALUE : (long) lastTickEUt;
    }

    @Override
    public double deliveredEUtDouble() {
        return originalActive() ? 0D : lastTickEUt;
    }

    @Override
    public boolean usesThreadEngine() {
        return !originalActive();
    }

    /** {@code BatchDiagnostics.detail()} 的只读转出；诊断关闭时为空串。 */
    public String diagnosticDetail() {
        return diag.detail();
    }

    /**
     * 每条在跑批次的只读快照（进度 / 已钉死的时长 / 并行份数），供 Jade 逐条画进度条。
     */
    public List<BatchView> snapshotBatches() {
        if (originalActive()) {
            return List.of();
        }
        List<BatchView> list = new ArrayList<>(engine.size());
        for (int i = 0; i < engine.size(); i++) {
            Thread batch = engine.get(i);
            list.add(new BatchView(batch.recipe, batch.progress, batch.duration,
                    (int) Math.clamp(batch.use, 1L, Integer.MAX_VALUE), batch.getID(), batch.waiting));
        }
        return list;
    }

    /**
     * 一条批次快照。{@code parallels} 取的是开批时钉死的 {@link Thread#use}，不是现读 recipe。
     */
    public record BatchView(GTRecipe recipe, int progress, int duration, int parallels, int id, boolean waiting) {}

    // ================= 子类扩展点 =================

    /** 每 tick 重置一次料池账本：部件结构与 handle 缓存跨 tick 复用，只重读内容与网络数量。 */
    private void beginDomainCycle() {
        if (domainHost == null) {
            if (!(machine.self() instanceof WorkableElectricMultiblockMachine host)) return;
            if (!(host instanceof IRecipeSearchProvider)) return;
            domainHost = host;
        }
        // 用机器自己的槽位而不是私有字段：ParallelCalculate 由 getActiveSearchContext() 取料池口径，
        // 只有同一份 ctx 才能让「折算时的并行额度」与「挑配方时的可行判定」是同一本账。
        domainCtx = ((IRecipeSearchProvider) domainHost).beginSearchCycle(domainHost);
        domainCtx.beginCycle();
        domainCandidateSnapshot = null;
    }

    /** 交还/停引擎时收掉本轮搜索周期：否则机器的 ctx 会留在「忙碌」态，ParallelCalculate 继续读旧账本。 */
    private void endDomainCycle() {
        if (machine.self() instanceof IRecipeSearchProvider provider) {
            provider.endSearchCycle();
        }
        domainHost = null;
        domainCtx = null;
        domainCandidateSnapshot = null;
    }

    /**
     * 按料池 domain 反查候选：先活跃样板槽，再按输入从配方树命中，全部过料池预判。
     * 同一 tick 内只算一次 —— 开后续线程时账本已由 {@link #domainCtx} 扣减，候选表本身不必重建。
     */
    @Override
    public List<GTRecipe> domainCandidates(GTRecipeType type) {
        if (domainCtx == null) return List.of();
        long tick = machine.self() == null ? Long.MIN_VALUE : machine.self().getOffsetTimer();
        if (domainCandidateSnapshot != null && tick == domainCandidateTick && type == domainCandidateType) {
            return domainCandidateSnapshot;
        }
        List<GTRecipe> built;
        try {
            var found = OptimizedRecipeSearch.collectCandidates(domainHost, domainCtx,
                    type.getLookup().getLookup(), this::acceptsCandidate);
            var filtered = new ArrayList<GTRecipe>(found.size());
            for (GTRecipe recipe : found) {
                if (acceptsType(recipe, type)) filtered.add(recipe);
            }
            built = filtered;
        } catch (Throwable ignored) {
            built = List.of();
        }
        domainCandidateTick = tick;
        domainCandidateType = type;
        domainCandidateSnapshot = built;
        return built;
    }

    /**
     * 料池账本预判：只对「本轮 domain 已绑定」的配方给结论，其余放行。
     */
    @Override
    public boolean poolCannotProduce(GTRecipe recipe) {
        if (domainCtx == null) return false;
        try {
            return domainCtx.cannotProduce(recipe);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 本机可用的样板配方候选：原版 gtlcore 的通道（{@code getMEPatternRecipeHandleParts()} →
     * {@code getCachedGTRecipe()}）加槽级兜底（{@code getSlot2RecipesCache()}，覆盖多页/640 槽总成），
     * 再加统合样板总成的已展开结果。子类可覆写以换候选来源。
     */
    private long meCandidateTick = Long.MIN_VALUE;
    private GTRecipeType meCandidateType;
    private List<GTRecipe> meCandidateSnapshot;

    public List<GTRecipe> meCachedCandidates(GTRecipeType type) {
        long tick = machine.self() == null ? Long.MIN_VALUE : machine.self().getOffsetTimer();
        if (meCandidateSnapshot != null && tick == meCandidateTick && type == meCandidateType) {
            return meCandidateSnapshot;
        }
        List<GTRecipe> built = collectMeCandidates(type);
        meCandidateTick = tick;
        meCandidateType = type;
        meCandidateSnapshot = built;
        return built;
    }

    private List<GTRecipe> collectMeCandidates(GTRecipeType type) {
        ObjectSet<GTRecipe> set = new ObjectOpenHashSet<>();
        if (machine.self() instanceof WorkableElectricMultiblockMachine host) {
            for (GTRecipe recipe : OptimizedRecipeSearch.meCandidates(host, recipe -> acceptsType(recipe, type))) {
                addCandidate(set, recipe, type);
            }
        }
        if (machine.self() instanceof IMultiController controller) {
            for (GTRecipe recipe : expandedRecipes(controller)) {
                addCandidate(set, recipe, type);
            }
        }
        return new ArrayList<>(set);
    }

    protected void addCandidate(ObjectSet<GTRecipe> set, GTRecipe recipe, GTRecipeType type) {
        if (recipe != null && !recipe.isFuel() && acceptsType(recipe, type)) {
            set.add(recipe);
        }
    }

    private record PatternCache(long revision, List<GTRecipe> recipes) {}

    /** 按方块 + 配置版本缓存；自动样板 403 条时不能每 tick 重扫。 */
    private static final Map<MERecipePatternBufferPartMachine, PatternCache> PATTERN_CACHE = new WeakHashMap<>();

    /**
     * gtlcore「ME配方类型统合样板总成」的兼容取数：它按控制器当前配方类型自动展开 AE 样板，
     * 结果放在自己的 {@code availablePatterns} 里、不一定写进普通样板槽缓存，只走
     * {@code getCachedGTRecipe()} 会看到 0 条候选。这里补一路只读来源，失败即空表。
     */
    private static List<GTRecipe> expandedRecipes(IMultiController controller) {
        if (controller == null || !controller.isFormed()) {
            return List.of();
        }
        List<GTRecipe> out = new ArrayList<>();
        try {
            for (IMultiPart part : controller.getParts()) {
                if (!(part instanceof MERecipePatternBufferPartMachine auto)) {
                    continue;
                }
                try {
                    long revision = auto.getConfigurationRevision();
                    PatternCache cached = PATTERN_CACHE.get(auto);
                    if (cached != null && cached.revision() == revision) {
                        out.addAll(cached.recipes());
                        continue;
                    }
                    // 空查询 = 不按名称过滤；空集合 = 不按状态过滤，取全部已展开配方。
                    List<GTRecipe> recipes = new ArrayList<>();
                    var patterns = auto.searchRecipes("", Set.of());
                    if (patterns != null) {
                        for (var pattern : patterns) {
                            if (pattern != null && pattern.recipe() != null) {
                                recipes.add(pattern.recipe());
                            }
                        }
                    }
                    PATTERN_CACHE.put(auto, new PatternCache(revision, List.copyOf(recipes)));
                    out.addAll(recipes);
                } catch (Throwable ignored) {
                    // 单个部件读取失败不影响其它部件/其它候选
                }
            }
        } catch (Throwable ignored) {
            return out;
        }
        return out;
    }

    /**
     * 机器当前是否有任何物品/流体输入（只看 {@code IO.IN}，不看 EU）。空机器没必要每轮扫几百条配方 ——
     * 只判「有没有」，够不够仍交给后面的 {@code matchRecipeInput}。挂了 ME 样板仓时恒 true。
     */
    protected boolean hasAnyItemOrFluidInput() {
        if (hasMePatternPart()) {
            return true;
        }
        return hasRealItemOrFluidInput();
    }

    /**
     * 逐仓看有没有非空物品/流体。拆出来的原因：{@link #hasAnyItemOrFluidInput()} 对挂了 ME 样板仓的
     * 机器恒 true，会让「既没样板也没实物输入」的空机器仍旧每轮扫整张表（实测 6~7ms/轮）。
     */
    public boolean hasRealItemOrFluidInput() {
        var proxy = machine.getCapabilitiesProxy();
        var in = proxy.row(com.gregtechceu.gtceu.api.capability.recipe.IO.IN);
        if (in.isEmpty()) {
            return false;
        }
        for (var entry : in.entrySet()) {
            var cap = entry.getKey();
            if (cap != com.gregtechceu.gtceu.api.capability.recipe.ItemRecipeCapability.CAP && cap != com.gregtechceu.gtceu.api.capability.recipe.FluidRecipeCapability.CAP) {
                continue;
            }
            for (var handler : entry.getValue()) {
                for (Object content : handler.getContents()) {
                    if (content instanceof net.minecraft.world.item.ItemStack stack) {
                        if (!stack.isEmpty()) {
                            return true;
                        }
                    } else if (content instanceof com.lowdragmc.lowdraglib.side.fluid.FluidStack fluid) {
                        if (fluid.getAmount() > 0) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /**
     * ME 样板仓里是否有待跑的样板（「ME 缓存为空时要不要扫整表」的判据）。
     *
     * <p>
     * gtlcore 的 ME 样板仓 handler 不是 GTCEu 的 {@code IRecipeHandler} ⇒ {@link #hasRealItemOrFluidInput()}
     * 看不到它槽里的料，冷槽阶段会被当成空机器而跳过整表扫描。只在冷路径调用，受退避冷却限流。
     */
    @Override
    public boolean hasWaitingMePattern() {
        try {
            if (machine.self() instanceof IRecipeCapabilityMachine rcm) {
                for (MEPatternRecipeHandlePart part : rcm.getMEPatternRecipeHandleParts()) {
                    if (hasActiveMeSlot(part)) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 拿不到部件表就不拦（宁可多扫，绝不因此把该跑的单挡住）
        }
        return false;
    }

    /** 机器结构里是否挂了 ME 样板仓（即使它的库存不在通用 handler 里）。 */
    private boolean hasMePatternPart() {
        try {
            if (machine.self() instanceof IRecipeCapabilityMachine rcm) {
                return !rcm.getMEPatternRecipeHandleParts().isEmpty();
            }
        } catch (Throwable ignored) {
            // 拿不到部件表就不拦（宁可多扫）
        }
        return false;
    }

    /** 该 ME 样板部件是否至少有一个「活跃槽」（有样板且槽里有料）。 */
    private static boolean hasActiveMeSlot(MEPatternRecipeHandlePart part) {
        try {
            for (IMERecipeHandler<?, ?> handler : part.getMERecipeHandlers()) {
                int[] slots = handler.getActiveSlots();
                if (slots != null && slots.length > 0) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            return false;
        }
        return false;
    }
}
