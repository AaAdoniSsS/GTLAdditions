package com.gtladd.gtladditions.engine;

import org.gtlcore.gtlcore.api.recipe.IGTRecipe;
import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper;

import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.GTRecipeType;
import com.gregtechceu.gtceu.common.data.GTRecipeModifiers;

import net.minecraft.resources.ResourceLocation;

import com.mojang.datafixers.util.Pair;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 挑配方：批次读数都来自 {@link IThreadBatchLogic}；挑中后通过 {@link RecipeCharge}
 * 完成资源预留（只看不扣 → 收下时 commit，失败 rollback）。
 *
 * <p>
 * 一条合格线程要过：ME 缓存优先 / 整表分片轮扫 → 原配方输入匹配 → 机器门槛 + 修改器 →
 * 并行额度 → 精确并行后的三重匹配 → check/commit。
 */
public final class BatchFinder {

    /** 开批前的「检查 → 提交 → 回滚」三段式：让找配方看到的库存与真正扣掉的库存是同一份。 */
    public interface RecipeCharge {

        /** 只读检查：这条配方的资源是否还能被这条线程占用。 */
        boolean check(GTRecipe recipe);

        /** 提交预留（真正扣料）；失败返回 false。 */
        boolean commit();

        /** 回滚本次预留（提交前无副作用则为空操作）。 */
        void rollback();
    }

    static final int SCAN_BUDGET = 24;
    static final int IDLE_COOLDOWN_TICKS = 10;

    /** 按输入反查最多收多少条候选（防输入过杂时爆量）。 */
    static final int MAX_STOCK_CANDIDATES = 256;

    /** 每 tick 最多新开几条线程：256 槽机器首轮不把一整个 tick 吃掉。 */
    static final int MAX_STARTS_PER_TICK = 8;

    private final IRecipeLogicMachine machine;
    private final IThreadBatchLogic owner;
    @Getter
    private final ConcurrentRecipeEngine engine;
    private final BatchDiagnostics diag;

    private int startsThisTick;
    /** 本轮候选是否来自料池 domain 反查（true ⇒ 已过料池预判，不再做二次粗筛）。 */
    private boolean domainActive;

    private boolean wantedFallback;

    /**
     * 同一 tick 内同一原配方只折算一次：多条线程共用同一份批次 recipe，
     * 引擎按 recipe 实例分组做合并 tick 匹配。beginTick 清空。
     */
    private final Map<GTRecipe, GTRecipe> preparedCache = new IdentityHashMap<>();

    private static final class TableScanState {

        int cursor;
        int tableCursor;
        long cooldownUntil;
        int idlePasses;
    }

    private final Map<GTRecipeType, TableScanState> scanStates = new IdentityHashMap<>();
    private int lastSuccessfulTypeIdx;

    /** 按输入反查的结果，同一 tick 内复用。 */
    private long stockTick = Long.MIN_VALUE;
    private GTRecipeType stockType;
    private List<GTRecipe> stockSnapshot;

    /** 同一 tick 内同一原配方的 {@code matchRecipeInput} 只算一次：每 tick 最多开 8 条线程，候选表会重复扫。 */
    private final Object2ObjectOpenHashMap<GTRecipe, Boolean> inputMatchCache = new Object2ObjectOpenHashMap<>();
    private long inputMatchTick = Long.MIN_VALUE;

    private boolean matchInputCached(GTRecipe raw) {
        long tick = machine.self().getOffsetTimer();
        if (tick != inputMatchTick) {
            inputMatchCache.clear();
            inputMatchTick = tick;
        }
        Boolean cached = inputMatchCache.get(raw);
        if (cached != null) {
            return cached;
        }
        boolean ok = RecipeRunnerHelper.matchRecipeInput(machine, raw);
        inputMatchCache.put(raw, ok);
        return ok;
    }

    /**
     * 只在主线程单 tick 内读写，无并发问题；beginTick 时不清，跨 tick 保留。
     */
    private final List<GTRecipe> prefetchPending = new ArrayList<>();

    /**
     * 原先每次都 {@code new ArrayList<>()}；这里复用同一份，函数开头 clear、返回的只是 GTRecipe 引用，
     * 不存在跨调用持有 list 的路径（不匹配的候选逐个转存 {@link #prefetchPending}）。
     */
    private final List<GTRecipe> prefetchScratch = new ArrayList<>();

    /**
     * 全局共享的配方表缓存：配方表只读，展开一次所有机器共用；用 {@code Branch} 引用
     * 加两个节点表的 size 做指纹，reload/换表下一 tick 自动重建。
     */
    private static final class CachedTable {

        final Object branch;
        final int nodes;
        final int specialNodes;
        final List<GTRecipe> recipes;

        CachedTable(Object branch, int nodes, int specialNodes, List<GTRecipe> recipes) {
            this.branch = branch;
            this.nodes = nodes;
            this.specialNodes = specialNodes;
            this.recipes = recipes;
        }

        boolean matches(Object branch, int nodes, int specialNodes) {
            return this.branch == branch && this.nodes == nodes && this.specialNodes == specialNodes;
        }
    }

    private static final Map<GTRecipeType, CachedTable> TABLE_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    static List<GTRecipe> recipesFor(GTRecipeType type) {
        var branch = type.getLookup().getLookup();
        int nodes = branch.getNodes().size();
        int special = branch.getSpecialNodes().size();
        CachedTable cached = TABLE_CACHE.get(type);
        if (cached != null && cached.matches(branch, nodes, special)) {
            return cached.recipes;
        }
        // compute：并发下同一张表只展开一次；返回的 recipes 是不可变 toList()，多线程读安全。
        CachedTable fresh = TABLE_CACHE.compute(type, (k, old) -> {
            if (old != null && old.matches(branch, nodes, special)) {
                return old;
            }
            List<GTRecipe> recipes = branch.getRecipes(true).filter(r -> !r.isFuel()).toList();
            return new CachedTable(branch, nodes, special, recipes);
        });
        return fresh.recipes;
    }

    public BatchFinder(IRecipeLogicMachine machine, IThreadBatchLogic owner,
                       ConcurrentRecipeEngine engine, BatchDiagnostics diag) {
        this.machine = machine;
        this.owner = owner;
        this.engine = engine;
        this.diag = diag;
    }

    public void beginTick() {
        wantedFallback = false;
        lastSuccessfulTypeIdx = 0;
        startsThisTick = 0;
        preparedCache.clear();
    }

    boolean wantedFallback() {
        return wantedFallback;
    }

    public void clearCooldowns() {
        for (TableScanState s : scanStates.values()) {
            s.cooldownUntil = 0;
            s.idlePasses = 0;
        }
    }

    public void reset() {
        scanStates.clear();
        lastSuccessfulTypeIdx = 0;
        prefetchPending.clear();
        preparedCache.clear();
        stockSnapshot = null;
        wantedFallback = false;
    }

    private static long idleCooldown(TableScanState state) {
        state.idlePasses = Math.min(4, state.idlePasses + 1);
        return (long) IDLE_COOLDOWN_TICKS << (state.idlePasses - 1);
    }

    /** GTO {@code lookupRecipe(@Nullable RecipeCharge)} 的入口。 */
    @Nullable
    public GTRecipe lookupRecipe(@Nullable RecipeCharge charge) {
        if (startsThisTick >= MAX_STARTS_PER_TICK) {
            return null;
        }
        GTRecipeType current = machine.getRecipeType();

        // 锁定开启且已记住配方时，若这条配方已做不了（缺料/条件不满足）⇒ 整机停机等待，
        // 不转去跑别的配方——这正是玩家点「锁定配方」按钮的语义。
        GTRecipe locked = owner.isLock() ? owner.getLockRecipe() : null;
        if (locked != null) {
            // 锁定配方已有线程在跑 ⇒ 不因瞬时缺料停机（见 lockStillValid 注释）。
            boolean runningNow = owner.runningRecipeIds().contains(locked.getId());
            if (!lockStillValid(locked, runningNow)) {
                diag.reject("配方锁定：锁定的配方当前做不了，停机等待（不改跑其它配方）", locked, null);
                return null;
            }
        }

        int parallelBudget = owner.parallelBudget();

        GTRecipeType[] types = machine.getRecipeTypes();
        boolean allTypes = owner.crossTableScan() && types != null && types.length > 1;
        if (!allTypes) {
            return findForType(current, charge, parallelBudget);
        }
        int n = types.length;
        int startIdx = lastSuccessfulTypeIdx % n;
        int candidatesSum = 0;
        List<String> perTable = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int idx = (startIdx + i) % n;
            diag.forgetScannedThisCall();
            GTRecipe recipe = findForType(types[idx], charge, parallelBudget);
            if (recipe != null) {
                lastSuccessfulTypeIdx = idx;
                return recipe;
            }
            if (diag.scannedThisCall()) {
                candidatesSum += diag.candidates();
                if (BatchDiagnostics.ENABLED) {
                    perTable.add(String.valueOf(types[idx].registryName) + " → " + diag.detail());
                }
                diag.clearRecipeContext();
            }
        }
        if (!perTable.isEmpty()) {
            diag.setCandidates(candidatesSum);
            if (BatchDiagnostics.ENABLED) {
                diag.reject("全部配方表都无可用配方（共 " + n + " 张）｜" + String.join("；", perTable), null, null);
            }
        }
        return null;
    }

    /**
     * 按机器现有输入反查配方（GTCEu 配方树原生支持），替代展开整表。
     * 命中即说明这条配方的输入能被当前 handler 满足，一轮就能开出来。
     */
    private List<GTRecipe> stockCandidates(GTRecipeType type) {
        long now = machine.self() == null ? Long.MIN_VALUE : machine.self().getOffsetTimer();
        if (stockSnapshot != null && now == stockTick && type == stockType) {
            return stockSnapshot;
        }
        List<GTRecipe> built;
        try {
            var iterator = type.getLookup().getRecipeIterator(machine, recipe -> recipe != null && !recipe.isFuel());
            built = new ArrayList<>(SCAN_BUDGET);
            int guard = 0;
            while (iterator.hasNext() && built.size() < MAX_STOCK_CANDIDATES && guard++ < MAX_STOCK_CANDIDATES) {
                GTRecipe recipe = iterator.next();
                if (recipe != null && owner.acceptsType(recipe, type)) {
                    built.add(recipe);
                }
            }
        } catch (Throwable ignored) {
            built = List.of();
        }
        stockTick = now;
        stockType = type;
        stockSnapshot = built;
        return built;
    }

    private GTRecipe findForType(GTRecipeType type, @Nullable RecipeCharge charge, int parallelBudget) {
        long now = machine.self().getOffsetTimer();
        TableScanState state = scanStates.computeIfAbsent(type, t -> new TableScanState());
        if (now < state.cooldownUntil) {
            return null;
        }
        diag.startTableScan();

        // 按输入反查：料池 domain 覆盖活跃样板槽与普通 handler（含 ME 库存总成），
        // 命中即说明这条配方的料在机器里真实存在，比整表分片扫准得多。
        domainActive = false;
        List<GTRecipe> candidates = owner.domainCandidates(type);
        boolean fromMeCache = !candidates.isEmpty();
        if (fromMeCache) {
            domainActive = true;
        } else {
            candidates = owner.meCachedCandidates(type);
            fromMeCache = !candidates.isEmpty();
        }
        int start = 0;
        int limit;
        // 主线程拿到后仍走下面完整的「匹配→折算→预留→commit」链，安全边界不变。
        // 不属本表的放进 prefetchPending，等轮到那张表时用，不白丢。
        List<GTRecipe> prefetched = null;
        if (!fromMeCache) {
            wantedFallback = true;
            prefetched = prefetchScratch;
            prefetched.clear();
            for (int i = prefetchPending.size() - 1; i >= 0; i--) {
                GTRecipe held = prefetchPending.get(i);
                if (owner.acceptsType(held, type)) {
                    prefetched.add(held);
                    prefetchPending.remove(i);
                }
            }
            for (int p = 0; p < SCAN_BUDGET && prefetched.size() < SCAN_BUDGET; p++) {
                GTRecipe pre = owner.prefetchedCandidate();
                if (pre == null) {
                    break;
                }
                if (owner.acceptsType(pre, type)) {
                    prefetched.add(pre);
                } else {
                    prefetchPending.add(pre);
                }
            }
        }
        if (prefetched != null && !prefetched.isEmpty()) {
            candidates = prefetched;
            limit = candidates.size();
            diag.setCandidates(limit);
        } else if (fromMeCache) {
            int total = candidates.size();
            start = state.cursor % total;
            limit = Math.min(SCAN_BUDGET, total);
        } else {
            if (!owner.hasRealItemOrFluidInput() && !owner.hasWaitingMePattern()) {
                diag.reject("无实际物品/流体输入（ME 样板缓存为空、样板仓里也没有样板，跳过整表扫描）｜" + diag.describeInputCaps(), null, null);
                state.cooldownUntil = now + idleCooldown(state);
                return null;
            }
            candidates = stockCandidates(type);
            if (candidates.isEmpty()) {
                candidates = recipesFor(type);
            }
            int total = candidates.size();
            if (total == 0) {
                diag.reject("候选=0（配方表为空）", null, null);
                return null;
            }
            start = state.cursor % total;
            limit = Math.min(SCAN_BUDGET, total);
        }

        GTRecipe picked = scanCandidates(candidates, start, limit, state, false, charge, parallelBudget);
        if (picked != null) {
            return picked;
        }
        // 样板候选用尽仍开不出线程 ⇒ 回落到整表（库存总成/本地仓拉来的料不经过样板槽）
        if (fromMeCache) {
            domainActive = false;
            List<GTRecipe> table = recipesFor(type);
            int tableTotal = table.size();
            if (tableTotal > 0) {
                int tableStart = state.tableCursor % tableTotal;
                int tableLimit = Math.min(SCAN_BUDGET, tableTotal);
                GTRecipe fromTable = scanCandidates(table, tableStart, tableLimit, state, true, charge, parallelBudget);
                if (fromTable != null) {
                    return fromTable;
                }
                state.tableCursor = tableStart + tableLimit >= tableTotal ? 0 : (tableStart + tableLimit) % tableTotal;
            }
            diag.reject("样板候选用尽，已回落整表扫描", null, null);
        }

        int total = candidates.size();
        if (start + limit >= total) {
            state.cooldownUntil = now + idleCooldown(state);
            state.cursor = 0;
        } else {
            state.cursor = (start + limit) % total;
        }
        if (diag.candidates() == 0) {
            diag.reject("候选=0（查表没命中：物品/流体/电路是否齐全）", null, null);
        }
        return null;
    }

    @Nullable
    private GTRecipe scanCandidates(List<GTRecipe> candidates, int start, int limit, TableScanState state,
                                    boolean tableCursor, @Nullable RecipeCharge charge, int parallelBudget) {
        for (int i = 0; i < limit; i++) {
            int idx = (start + i) % candidates.size();
            GTRecipe raw = candidates.get(idx);
            diag.addCandidate();
            if (!lockAllows(raw)) {
                diag.noteScanReject(raw, "配方锁定：非锁定配方，跳过", null);
                continue;
            }
            // 在昂贵的 modifyRecipe/精确并行之前，先用料池账本判断这条候选在当前料池里是否
            // 连 1 份都做不了。是则直接跳过——这类候选本来也过不了下面的 matchRecipeInput，
            // 跳过不改变开批结果，只减少整表空扫开销。判不准一律放行。
            if (!domainActive && owner.poolCannotProduce(raw)) {
                diag.noteScanReject(raw, "料池账本预判：连1份都做不了，跳过空扫", null);
                continue;
            }
            if (!domainActive && raw != null && !matchInputCached(raw)) {
                diag.noteScanReject(raw, "原料不足(含ME样板仓)", null);
                continue;
            }
            if (!owner.acceptsCandidate(raw)) {
                diag.noteScanReject(raw, "机器准入门槛拒绝（层级/条件/温度）", null);
                continue;
            }
            GTRecipe selected;
            if (!owner.usesStandardParallel()) {
                selected = preparedCache.get(raw);
                if (selected == null) {
                    try {
                        selected = owner.prepareBatch(raw);
                    } catch (RuntimeException e) {
                        diag.noteScanReject(raw, "自备折算异常：" + e, null);
                        continue;
                    }
                    if (selected != null) {
                        preparedCache.put(raw, selected);
                    }
                }
                if (selected == null) {
                    diag.noteScanReject(raw, "自备折算返回 null", null);
                    continue;
                }
                if (!RecipeRunnerHelper.matchRecipeOutput(machine, selected)) {
                    diag.noteScanReject(selected, "输出仓放不下产物", null);
                    continue;
                }
            } else {
                GTRecipe modified = owner.modifyRecipe(raw);
                if (modified == null) {
                    diag.noteScanReject(raw, "配方修改器返回 null（去重/门槛拒绝）", null);
                    continue;
                }
                Pair<GTRecipe, Integer> par = GTRecipeModifiers.accurateParallel(
                        machine.self(), modified, parallelBudget, false);
                selected = par.getFirst();
                if (selected == null) {
                    diag.noteScanReject(raw, "并行计算返回 null", null);
                    continue;
                }
                if (selected != modified) {
                    IGTRecipe src = IGTRecipe.of(modified);
                    IGTRecipe dst = IGTRecipe.of(selected);
                    dst.setBatchProcessed(src.isBatchProcessed());
                    dst.setBatchSize(src.getBatchSize());
                }
                if (!RecipeRunnerHelper.matchRecipeInput(machine, selected)) {
                    diag.noteScanReject(selected, "物品/流体不匹配(含ME样板仓)", null);
                    continue;
                }
                GTRecipe.ActionResult tickResult = selected.matchTickRecipe(machine);
                if (!tickResult.isSuccess()) {
                    diag.noteScanReject(selected, "每tick输入不足(EU等)", BatchDiagnostics.reasonText(tickResult));
                    continue;
                }
                GTRecipe.ActionResult conditionResult = selected.checkConditions(owner.asRecipeLogic());
                if (!conditionResult.isSuccess()) {
                    diag.noteScanReject(selected, "配方条件不满足", BatchDiagnostics.reasonText(conditionResult));
                    continue;
                }
                if (!RecipeRunnerHelper.matchRecipeOutput(machine, selected)) {
                    diag.noteScanReject(selected, "输出仓放不下产物", null);
                    continue;
                }
            }

            if (charge != null) {
                if (!charge.check(selected)) {
                    diag.noteScanReject(selected, "资源预留检查失败", null);
                    continue;
                }
                if (!charge.commit()) {
                    charge.rollback();
                    diag.noteScanReject(selected, "资源预留提交失败（已回滚）", null);
                    continue;
                }
            }
            return acceptThread(raw, selected, state, candidates, idx, tableCursor);
        }
        return null;
    }

    /** 收下这条配方：清冷却、推进游标、限速计数，并通知 owner 记下这次开批。 */
    private GTRecipe acceptThread(GTRecipe raw, GTRecipe selected,
                                  TableScanState state, List<GTRecipe> candidates, int idx, boolean tableCursor) {
        diag.reject("有配方可跑", raw, null);
        state.cooldownUntil = 0;
        state.idlePasses = 0;
        if (candidates != null && !candidates.isEmpty()) {
            if (tableCursor) {
                state.tableCursor = (idx + 1) % candidates.size();
            } else {
                state.cursor = (idx + 1) % candidates.size();
            }
        }
        startsThisTick++;
        owner.noteThreadOpened(raw, selected);
        // 后续开批只跑它（对齐 core「第一次通过的配方成为锁定配方」）。
        if (raw != null && owner.isLock() && owner.getLockRecipe() == null) {
            owner.setLockRecipe(raw);
        }
        return selected;
    }

    /** 这条候选是否是当前锁定的配方（未锁定 / 还没记住 ⇒ 放行）。 */
    private boolean lockAllows(@Nullable GTRecipe candidate) {
        if (!owner.isLock() || candidate == null) return true;
        GTRecipe locked = owner.getLockRecipe();
        if (locked == null) return true;
        ResourceLocation idA = locked.getId();
        return idA == null ? locked == candidate : idA.equals(candidate.getId());
    }

    /**
     * 锁定配方是否还"能做"（对齐 core 的 checkRecipe：输入匹配 + 每 tick 输入 + 条件）。
     * 用于锁定配方失效时让整机停机等待，而不是转去跑别的配方。
     */
    private boolean lockStillValid(@Nullable GTRecipe locked, boolean runningNow) {
        if (locked == null) return true;
        // 必然判不足；此时停机等待反而会卡断正常连续生产（core 单线程无此问题，我们多线程有）。
        if (runningNow) return true;
        try {
            if (!RecipeRunnerHelper.matchRecipeInput(machine, locked)) return false;
            if (!locked.matchTickRecipe(machine).isSuccess()) return false;
            return locked.checkConditions(owner.asRecipeLogic()).isSuccess();
        } catch (Throwable ignored) {
            return true;   // 判不准 ⇒ 不否决，交回原逻辑
        }
    }
}
