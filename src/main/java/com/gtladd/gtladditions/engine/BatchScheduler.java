package com.gtladd.gtladditions.engine;

import org.gtlcore.gtlcore.api.recipe.IGTRecipe;
import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper;

import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.GTRecipeSerializer;
import com.gregtechceu.gtceu.api.recipe.GTRecipeType;
import com.gregtechceu.gtceu.api.recipe.RecipeHelper;
import com.gregtechceu.gtceu.common.data.GTRecipeModifiers;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import com.gtladd.gtladditions.api.recipe.UnifiedPatternRecipes;
import com.mojang.datafixers.util.Pair;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class BatchScheduler {

    public static final class Thread {

        public final GTRecipe recipe;
        public final int duration;
        public int progress;
        public final long use;
        public final long eut;
        public final int id;
        public boolean waiting;
        public Tag encodedRecipe;

        public Thread(GTRecipe recipe, int id) {
            this.recipe = recipe;
            this.duration = Math.max(1, recipe.duration);
            this.use = Math.max(1L, recipe.parallels);
            this.eut = RecipeHelper.getInputEUt(recipe);
            this.id = id;
        }

        static Thread restore(GTRecipe recipe, int progress, int id) {
            Thread thread = new Thread(recipe, id);
            thread.progress = Math.max(0, progress);
            return thread;
        }

        public boolean finished() {
            return progress >= duration;
        }

        public float getProgressPercent() {
            return Math.min(1.0F, (float) progress / (float) duration);
        }

        public int getID() {
            return id;
        }
    }

    static final class TickCache<K, V> {

        private long tick = Long.MIN_VALUE;
        private K key;
        private V value;

        @Nullable
        V get(long now, K k) {
            return now == tick && k == key ? value : null;
        }

        V set(long now, K k, V v) {
            tick = now;
            key = k;
            value = v;
            return v;
        }

        void invalidate() {
            tick = Long.MIN_VALUE;
            key = null;
            value = null;
        }
    }

    public static final String TAG_BATCHES = "gtlmodular_print_threads";

    private static final String TAG_PROGRESS = "progress";
    private static final String TAG_ID = "id";
    private static final String TAG_RECIPE = "recipe";

    private static final int MAX_STARTS_PER_TICK = 8;

    private final List<Thread> threads = new ArrayList<>();

    private final List<Thread> finishedScratch = new ArrayList<>();

    private final BitSet usedIds = new BitSet();

    private final IRecipeLogicMachine machine;
    private final IThreadBatchLogic owner;
    private final BatchDiagnostics diag;

    private int startsThisTick;

    private final Map<GTRecipe, GTRecipe> preparedCache = new IdentityHashMap<>();
    private final Set<GTRecipe> failedThisTick = Collections.newSetFromMap(new IdentityHashMap<GTRecipe, Boolean>());
    // 轮转游标：成功开批后推进一格，让多个候选轮流拿到槽位，而不是被第一个吃满
    private final Map<GTRecipeType, Integer> cursors = new IdentityHashMap<>();

    public BatchScheduler(IRecipeLogicMachine machine, IThreadBatchLogic owner, BatchDiagnostics diag) {
        this.machine = machine;
        this.owner = owner;
        this.diag = diag;
    }

    public int size() {
        return threads.size();
    }

    public Thread get(int index) {
        return threads.get(index);
    }

    public boolean isEmpty() {
        return threads.isEmpty();
    }

    int allocId() {
        int id = usedIds.nextClearBit(1);
        usedIds.set(id);
        return id;
    }

    private void freeId(int id) {
        if (id > 0) {
            usedIds.clear(id);
        }
    }

    public void resetRecipeLogic() {
        threads.clear();
        usedIds.clear();
        cursors.clear();
    }

    public void tick() {
        finishedScratch.clear();
        Map<GTRecipe, List<Thread>> pending = new IdentityHashMap<>();
        for (int i = 0; i < threads.size(); i++) {
            Thread thread = threads.get(i);
            pending.computeIfAbsent(thread.recipe, key -> new ArrayList<>()).add(thread);
        }
        for (List<Thread> group : pending.values()) {
            boolean[] paid = owner.tickInputs(group);
            for (int i = 0; i < group.size(); i++) {
                Thread thread = group.get(i);
                thread.waiting = !paid[i];
                if (paid[i]) {
                    thread.progress++;
                }
            }
        }
        int write = 0;
        for (int i = 0; i < threads.size(); i++) {
            Thread thread = threads.get(i);
            if (thread.finished()) {
                finishedScratch.add(thread);
            } else {
                threads.set(write++, thread);
            }
        }
        while (threads.size() > write) {
            threads.removeLast();
        }
        for (Thread scratch : finishedScratch) {
            owner.finishOutputs(scratch);
            freeId(scratch.id);
        }

        int slots = Math.max(1, owner.slots());
        while (threads.size() < slots) {
            Thread thread = owner.openThread();
            if (thread == null) {
                break;
            }
            threads.add(thread);
        }
    }

    public void save(CompoundTag parent) {
        if (parent == null) {
            return;
        }
        ListTag list = new ListTag();
        for (Thread thread : threads) {
            CompoundTag entry = new CompoundTag();
            entry.putInt(TAG_PROGRESS, thread.progress);
            entry.putString(TAG_ID, thread.recipe.getId().toString());
            Tag encoded = thread.encodedRecipe;
            if (encoded == null) {
                encoded = GTRecipeSerializer.CODEC.encodeStart(NbtOps.INSTANCE, thread.recipe).result().orElse(null);
                thread.encodedRecipe = encoded;
            }
            if (encoded != null) {
                entry.put(TAG_RECIPE, encoded);
            }
            list.add(entry);
        }
        parent.put(TAG_BATCHES, list);
    }

    public void load(CompoundTag parent) {
        threads.clear();
        usedIds.clear();
        cursors.clear();
        if (parent == null) {
            return;
        }
        ListTag list = parent.getList(TAG_BATCHES, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            try {
                CompoundTag entry = list.getCompound(i);
                Tag encoded = entry.get(TAG_RECIPE);
                if (encoded == null) {
                    continue;
                }
                GTRecipe recipe = GTRecipeSerializer.CODEC.parse(NbtOps.INSTANCE, encoded)
                        .result()
                        .orElse(null);
                if (recipe == null) {
                    continue;
                }
                ResourceLocation id = ResourceLocation.tryParse(entry.getString(TAG_ID));
                if (id == null) {
                    continue;
                }
                recipe.setId(id);
                threads.add(Thread.restore(recipe, entry.getInt(TAG_PROGRESS), allocId()));
            } catch (RuntimeException ignored) {}
        }
    }

    public interface RecipeCharge {

        boolean check(GTRecipe recipe);

        boolean commit();

        void rollback();
    }

    public void beginTick() {
        startsThisTick = 0;
        preparedCache.clear();
        failedThisTick.clear();
    }

    public void reset() {
        threads.clear();
        usedIds.clear();
        cursors.clear();
        preparedCache.clear();
        failedThisTick.clear();
    }

    @Nullable
    public GTRecipe lookupRecipe(@Nullable RecipeCharge charge) {
        if (startsThisTick >= MAX_STARTS_PER_TICK) {
            return null;
        }
        GTRecipeType current = machine.getRecipeType();

        GTRecipe locked = owner.isLock() ? owner.getLockRecipe() : null;
        if (locked != null) {
            boolean runningNow = owner.runningRecipeIds().contains(locked.getId());
            if (!lockStillValid(locked, runningNow)) {
                diag.reject("配方锁定：锁定的配方当前做不了，停机等待（不改跑其它配方）", locked, null);
                return null;
            }
        }

        int parallelBudget = owner.parallelBudget();
        return findForType(current, charge, parallelBudget);
    }

    private GTRecipe findForType(GTRecipeType type, @Nullable RecipeCharge charge, int parallelBudget) {
        diag.startTableScan();
        // 统合样板总成的派生配方只在 meCachedCandidates 里，整表有候选时也不能跳过它。
        List<GTRecipe> candidates = mergeCandidates(owner.meCachedCandidates(type), owner.domainCandidates(type));
        if (candidates.isEmpty()) {
            diag.reject("候选=0（查表没命中：物品/流体/电路是否齐全）", null, null);
            return null;
        }
        return scanCandidates(type, candidates, charge, parallelBudget);
    }

    private static List<GTRecipe> mergeCandidates(List<GTRecipe> meCandidates, List<GTRecipe> domainCandidates) {
        if (meCandidates.isEmpty()) return domainCandidates;
        if (domainCandidates.isEmpty()) return meCandidates;
        var seen = new HashSet<String>();
        var merged = new ArrayList<GTRecipe>(meCandidates.size() + domainCandidates.size());
        for (var list : List.of(meCandidates, domainCandidates)) {
            for (GTRecipe recipe : list) {
                if (recipe != null && seen.add(UnifiedPatternRecipes.key(recipe))) merged.add(recipe);
            }
        }
        return merged;
    }

    @Nullable
    private GTRecipe scanCandidates(GTRecipeType type, List<GTRecipe> candidates,
                                    @Nullable RecipeCharge charge, int parallelBudget) {
        int total = candidates.size();
        if (total == 0) {
            return null;
        }
        // 候选数会变（整表和 ME 缓存两条来源切换），取值必须取模，否则越界
        int start = cursors.getOrDefault(type, 0) % total;
        for (int i = 0; i < total; i++) {
            int index = (start + i) % total;
            GTRecipe raw = candidates.get(index);
            if (failedThisTick.contains(raw)) {
                continue;
            }
            if (!lockAllows(raw)) {
                failedThisTick.add(raw);
                diag.noteScanReject(raw, "配方锁定：非锁定配方，跳过", null);
                continue;
            }
            if (!owner.acceptsCandidate(raw)) {
                failedThisTick.add(raw);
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
                        failedThisTick.add(raw);
                        diag.noteScanReject(raw, "自备折算异常：" + e, null);
                        continue;
                    }
                    if (selected == null) {
                        failedThisTick.add(raw);
                        diag.noteScanReject(raw, "自备折算返回 null", null);
                        continue;
                    }
                    preparedCache.put(raw, selected);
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
            diag.reject("有配方可跑", raw, null);
            startsThisTick++;
            cursors.put(type, (index + 1) % total);
            if (raw != null && owner.isLock() && owner.getLockRecipe() == null) {
                owner.setLockRecipe(raw);
            }
            return selected;
        }
        return null;
    }

    private boolean lockAllows(@Nullable GTRecipe candidate) {
        if (!owner.isLock() || candidate == null) return true;
        GTRecipe locked = owner.getLockRecipe();
        if (locked == null) return true;
        ResourceLocation idA = locked.getId();
        return idA == null ? locked == candidate : idA.equals(candidate.getId());
    }

    private boolean lockStillValid(@Nullable GTRecipe locked, boolean runningNow) {
        if (locked == null) return true;
        if (runningNow) return true;
        try {
            if (!RecipeRunnerHelper.matchRecipeInput(machine, locked)) return false;
            if (!locked.matchTickRecipe(machine).isSuccess()) return false;
            return locked.checkConditions(owner.asRecipeLogic()).isSuccess();
        } catch (Throwable ignored) {
            return true;
        }
    }
}
