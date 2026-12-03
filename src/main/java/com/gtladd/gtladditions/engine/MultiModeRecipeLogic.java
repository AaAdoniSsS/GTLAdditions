package com.gtladd.gtladditions.engine;

import org.gtlcore.gtlcore.api.machine.multiblock.ParallelMachine;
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
import com.gtladd.gtladditions.engine.BatchScheduler.Thread;
import com.gtladd.gtladditions.engine.BatchScheduler.TickCache;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import org.jetbrains.annotations.NotNull;

import java.util.*;

public class MultiModeRecipeLogic extends MultipleRecipesLogic implements IThreadBatchLogic {

    private final BatchScheduler scheduler;

    private final IThreadedRecipeMachine threaded;

    private final BatchDiagnostics diag;

    private WorkableElectricMultiblockMachine domainHost;
    private RecipeSearchContext domainCtx;

    private final TickCache<GTRecipeType, List<GTRecipe>> domainCandidateCache = new TickCache<>();
    private final TickCache<GTRecipeType, List<GTRecipe>> meCandidateCache = new TickCache<>();

    private double tickEUt;
    private double lastTickEUt;

    private RecipeLogic original;

    private EngineState engineState = EngineState.ENGINE;

    private enum EngineState {
        ENGINE,
        FALLBACK
    }

    public MultiModeRecipeLogic(IRecipeLogicMachine machine) {
        // 构造期不能建原逻辑：mixin 会在 MultipleRecipesLogic 构造里做强转，机器此时也没初始化完
        super((ParallelMachine) machine);
        this.threaded = (IThreadedRecipeMachine) machine;
        this.diag = new BatchDiagnostics(machine);
        this.scheduler = new BatchScheduler(machine, this, diag);
    }

    private void updateEngineGate() {
        if (threaded.engineEngaged()) {
            if (engineState != EngineState.ENGINE) {
                engineState = EngineState.ENGINE;
                if (original != null) {
                    original.resetRecipeLogic();
                }
            }
            return;
        }
        if (original == null) {
            try {
                original = threaded.createEngineFallbackLogic();
            } catch (Throwable ignored) {
                // 建失败就下个 tick 再试
            }
        }
        if (original != null && engineState == EngineState.ENGINE) {
            engineState = EngineState.FALLBACK;
            try {
                original.setWorkingEnabled(isWorkingEnabled());
            } catch (Throwable ignored) {
                // 上游 mixin 抛错不能让机器停摆
            }
            scheduler.resetRecipeLogic();
            endDomainCycle();
        }
    }

    private boolean originalActive() {
        return engineState == EngineState.FALLBACK;
    }

    private void tickOriginal() {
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

    @Override
    public void serverTick() {
        if (isSuspend()) {
            return;
        }
        updateEngineGate();
        if (originalActive()) {
            tickOriginal();
            return;
        }
        // 部件级每 tick 钩子（维护仓/消声仓/模块）只能调一次，N 条批次共用
        if (!scheduler.isEmpty() && !machine.onWorking()) {
            setWaiting(null);
            return;
        }
        beginDomainCycle();
        scheduler.beginTick();
        lastTickEUt = tickEUt;
        tickEUt = 0D;
        scheduler.tick();
        writeDisplay();
        writeStatus();
    }

    private void writeDisplay() {
        if (!scheduler.isEmpty()) {
            Thread primary = scheduler.get(0);
            this.lastRecipe = primary.recipe;
            long sumProgress = 0L;
            long sumDuration = 0L;
            for (int i = 0; i < scheduler.size(); i++) {
                Thread batch = scheduler.get(i);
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

    private void writeStatus() {
        try {
            if (!scheduler.isEmpty()) {
                RecipeResult.of(machine, RecipeResult.SUCCESS);
                RecipeResult.ofWorking(machine, RecipeResult.SUCCESS);
            }
        } catch (Throwable ignored) {
            // 显示层异常不能影响生产
        }
    }

    @Override
    public void setProgress(int progress) {
        if (!originalActive() && !scheduler.isEmpty()) {
            int delta = progress - this.progress;
            if (delta > 0) {
                Thread primary = scheduler.get(0);
                primary.progress = Math.min(primary.duration, primary.progress + delta);
                writeDisplay();
            }
            return;
        }
        super.setProgress(progress);
    }

    @Override
    public void updateTickSubscription() {
        // 只管理自己这份逻辑的订阅；NAC 外壳的 delegate 会自己 tick，再挂一份就重复了
        if (!ownsTickSubscription()) {
            return;
        }
        super.updateTickSubscription();
    }

    private boolean ownsTickSubscription() {
        return machine.getRecipeLogic() == this;
    }

    @Override
    public boolean isActive() {
        return isWorking() || !scheduler.isEmpty() || (originalActive() && original.isActive());
    }

    @Override
    public void resetRecipeLogic() {
        super.resetRecipeLogic();
        if (original != null) {
            original.resetRecipeLogic();
        }
        scheduler.reset();
        endDomainCycle();
    }

    @Override
    public void saveCustomPersistedData(@NotNull CompoundTag tag, boolean forDrop) {
        if (original != null) {
            original.saveCustomPersistedData(tag, forDrop);
        }
        super.saveCustomPersistedData(tag, forDrop);
        scheduler.save(tag);
    }

    @Override
    public void loadCustomPersistedData(@NotNull CompoundTag tag) {
        if (original != null) {
            original.loadCustomPersistedData(tag);
        }
        super.loadCustomPersistedData(tag);
        scheduler.reset();
        endDomainCycle();
        scheduler.load(tag);
    }

    public GTRecipe modifyRecipe(GTRecipe raw) {
        return machine.fullModifyRecipe(raw.copy(), ocParams, ocResult);
    }

    public Map<RecipeCapability<?>, Object2IntMap<?>> chanceCaches() {
        return getChanceCaches();
    }

    private final ObjectSet<ResourceLocation> runningIdsScratch = new ObjectOpenHashSet<>();

    public int getThread() {
        return Math.max(1, threaded.baseThreads());
    }

    public int slotCount() {
        return Math.max(1, getThread() / IThreadedRecipeMachine.SLOT_DIVISOR);
    }

    @Override
    public ObjectSet<ResourceLocation> runningRecipeIds() {
        ObjectSet<ResourceLocation> ids = runningIdsScratch;
        ids.clear();
        for (int i = 0; i < scheduler.size(); i++) {
            GTRecipe recipe = scheduler.get(i).recipe;
            if (recipe != null) {
                ids.add(recipe.getId());
            }
        }
        return ids;
    }

    @Override
    public int parallelBudget() {
        return Math.max(1, threaded.parallelMultiplier());
    }

    @Override
    public RecipeLogic asRecipeLogic() {
        return this;
    }

    @Override
    public IRecipeLogicMachine machine() {
        return machine;
    }

    @Override
    public int slots() {
        return slotCount();
    }

    @Override
    public Thread openThread() {
        GTRecipe recipe = scheduler.lookupRecipe(new ThreadCharge());
        if (recipe == null) {
            return null;
        }
        return new Thread(recipe, scheduler.allocId());
    }

    @Override
    public boolean[] tickInputs(List<Thread> group) {
        int size = group.size();
        boolean[] paid = new boolean[size];
        if (size <= 0) {
            return paid;
        }
        long eu = group.getFirst().eut;
        if (eu <= 0L) {
            Arrays.fill(paid, true);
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

    @Override
    public void finishOutputs(Thread thread) {
        finishRecipeOutputs(thread.recipe);
    }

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
        return true;
    }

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

    private final class ThreadCharge implements BatchScheduler.RecipeCharge {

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
            if (domainCtx != null) {
                // 扣料后同步减料池账本，否则本轮后续线程会重复吃同一份料
                domainCtx.deductConsumed(recipe);
            }
            return true;
        }

        @Override
        public void rollback() {
            // commit 前没有副作用
        }
    }

    public int runningBatches() {
        return originalActive() ? 0 : scheduler.size();
    }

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

    public String diagnosticDetail() {
        return diag.detail();
    }

    public List<BatchView> snapshotBatches() {
        if (originalActive()) {
            return List.of();
        }
        List<BatchView> list = new ArrayList<>(scheduler.size());
        for (int i = 0; i < scheduler.size(); i++) {
            Thread batch = scheduler.get(i);
            list.add(new BatchView(batch.recipe, batch.progress, batch.duration,
                    (int) Math.clamp(batch.use, 1L, Integer.MAX_VALUE), batch.getID(), batch.waiting));
        }
        return list;
    }

    public record BatchView(GTRecipe recipe, int progress, int duration, int parallels, int id, boolean waiting) {}

    private void beginDomainCycle() {
        if (domainHost == null) {
            if (!(machine.self() instanceof WorkableElectricMultiblockMachine host)) return;
            if (!(host instanceof IRecipeSearchProvider)) return;
            domainHost = host;
        }
        // 用机器自己的 ctx：ParallelCalculate 折算并行额度读的是同一份，口径才对得上
        domainCtx = ((IRecipeSearchProvider) domainHost).beginSearchCycle(domainHost);
        domainCtx.beginCycle();
        domainCandidateCache.invalidate();
    }

    private void endDomainCycle() {
        // 不收尾的话机器的 ctx 会一直停在忙碌态，ParallelCalculate 继续读旧账本
        if (machine.self() instanceof IRecipeSearchProvider provider) {
            provider.endSearchCycle();
        }
        domainHost = null;
        domainCtx = null;
        domainCandidateCache.invalidate();
    }

    @Override
    public List<GTRecipe> domainCandidates(GTRecipeType type) {
        if (domainCtx == null) return List.of();
        long tick = machine.self() == null ? Long.MIN_VALUE : machine.self().getOffsetTimer();
        List<GTRecipe> hit = domainCandidateCache.get(tick, type);
        if (hit != null) {
            return hit;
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
        return domainCandidateCache.set(tick, type, built);
    }

    public List<GTRecipe> meCachedCandidates(GTRecipeType type) {
        long tick = machine.self() == null ? Long.MIN_VALUE : machine.self().getOffsetTimer();
        List<GTRecipe> hit = meCandidateCache.get(tick, type);
        if (hit != null) {
            return hit;
        }
        return meCandidateCache.set(tick, type, collectMeCandidates(type));
    }

    private List<GTRecipe> collectMeCandidates(GTRecipeType type) {
        ObjectSet<GTRecipe> set = new ObjectOpenHashSet<>();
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

    // 按方块 + 配置版本缓存；自动样板总成 403 条时不能每 tick 重扫
    private static final Map<MERecipePatternBufferPartMachine, PatternCache> PATTERN_CACHE = new WeakHashMap<>();

    private static List<GTRecipe> expandedRecipes(IMultiController controller) {
        // 统合样板总成按控制器配方类型自动展开，结果不一定写进普通样板槽缓存，这里单独补一路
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
                    // 单个部件读取失败不影响其它部件
                }
            }
        } catch (Throwable ignored) {
            return out;
        }
        return out;
    }
}
