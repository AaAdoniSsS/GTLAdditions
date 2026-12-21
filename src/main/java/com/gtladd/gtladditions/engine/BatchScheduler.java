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
import java.util.Collection;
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

    // Thread.recipe 是 final。批次不变时复用分组，仍逐组按原顺序扣电。
    private Collection<List<Thread>> cachedInputGroups;

    private record MergedCandidates(List<GTRecipe> me, List<GTRecipe> domain, List<GTRecipe> recipes) {}

    private MergedCandidates mergedCandidates;

    private final BitSet usedIds = new BitSet();

    private final IRecipeLogicMachine machine;
    private final IThreadBatchLogic owner;

    private int startsThisTick;

    private final Map<GTRecipe, GTRecipe> preparedCache = new IdentityHashMap<>();
    private final Set<GTRecipe> failedThisTick = Collections.newSetFromMap(new IdentityHashMap<GTRecipe, Boolean>());

    private static final class Cursor {

        int next;
    }

    // 每种配方类型独立轮转，成功时只推进游标，避免反复装箱、写表。
    private final Map<GTRecipeType, Cursor> cursors = new IdentityHashMap<>();

    public BatchScheduler(IRecipeLogicMachine machine, IThreadBatchLogic owner) {
        this.machine = machine;
        this.owner = owner;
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
        cachedInputGroups = null;
        mergedCandidates = null;
        usedIds.clear();
        cursors.clear();
    }

    private Collection<List<Thread>> inputGroups() {
        if (cachedInputGroups != null) return cachedInputGroups;
        if (threads.isEmpty()) return List.of();
        GTRecipe first = threads.getFirst().recipe;
        int prefix = 1;
        while (prefix < threads.size() && threads.get(prefix).recipe == first) prefix++;
        if (prefix == threads.size()) {
            cachedInputGroups = List.of(new ArrayList<>(threads));
            return cachedInputGroups;
        }
        // 初始容量和插入顺序会影响缺电时各组得到的电量，保持与原实现一致。
        Map<GTRecipe, List<Thread>> pending = new IdentityHashMap<>();
        for (int i = 0; i < threads.size(); i++) {
            Thread thread = threads.get(i);
            pending.computeIfAbsent(thread.recipe, key -> new ArrayList<>(1)).add(thread);
        }
        cachedInputGroups = pending.values();
        return cachedInputGroups;
    }

    public void tick() {
        for (List<Thread> group : inputGroups()) {
            boolean[] paid = owner.tickInputs(group);
            for (int i = 0; i < group.size(); i++) {
                Thread thread = group.get(i);
                thread.waiting = !paid[i];
                if (paid[i]) {
                    thread.progress++;
                }
            }
        }
        // 保留原开批顺序出料，仅在移除批次后搬移后续元素。
        int write = 0;
        for (int i = 0; i < threads.size(); i++) {
            Thread thread = threads.get(i);
            if (thread.finished()) {
                finishedScratch.add(thread);
            } else {
                if (write != i) threads.set(write, thread);
                write++;
            }
        }
        if (!finishedScratch.isEmpty()) {
            cachedInputGroups = null;
            while (threads.size() > write) {
                threads.removeLast();
            }
            try {
                for (Thread scratch : finishedScratch) {
                    owner.finishOutputs(scratch);
                    freeId(scratch.id);
                }
            } finally {
                finishedScratch.clear();
            }
        }

        int slots = Math.max(1, owner.slots());
        while (threads.size() < slots) {
            Thread thread = owner.openThread();
            if (thread == null) {
                break;
            }
            cachedInputGroups = null;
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
        resetRecipeLogic();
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
        mergedCandidates = null;
        if (!preparedCache.isEmpty()) preparedCache.clear();
        if (!failedThisTick.isEmpty()) failedThisTick.clear();
    }

    public void reset() {
        resetRecipeLogic();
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
            boolean runningNow = owner.isRecipeRunning(locked.getId());
            if (!lockStillValid(locked, runningNow)) {
                return null;
            }
        }

        int parallelBudget = owner.parallelBudget();
        return findForType(current, charge, parallelBudget);
    }

    private GTRecipe findForType(GTRecipeType type, @Nullable RecipeCharge charge, int parallelBudget) {
        // 统合样板总成的派生配方只在 meCachedCandidates 里，整表有候选时也不能跳过它。
        List<GTRecipe> candidates = mergeCandidates(owner.meCachedCandidates(type), owner.domainCandidates(type));
        if (candidates.isEmpty()) {
            return null;
        }
        return scanCandidates(type, candidates, charge, parallelBudget);
    }

    private List<GTRecipe> mergeCandidates(List<GTRecipe> meCandidates, List<GTRecipe> domainCandidates) {
        if (meCandidates.isEmpty()) return domainCandidates;
        if (domainCandidates.isEmpty()) return meCandidates;
        // 两路都是本轮搜索的快照。仅复用候选顺序，仓容、预检和实扣仍逐批执行。
        var cached = mergedCandidates;
        if (cached != null && cached.me() == meCandidates && cached.domain() == domainCandidates) {
            return cached.recipes();
        }
        Set<String> seen = HashSet.newHashSet(meCandidates.size() + domainCandidates.size());
        var merged = new ArrayList<GTRecipe>(meCandidates.size() + domainCandidates.size());
        for (var list : List.of(meCandidates, domainCandidates)) {
            for (GTRecipe recipe : list) {
                if (recipe != null && seen.add(UnifiedPatternRecipes.key(recipe))) merged.add(recipe);
            }
        }
        mergedCandidates = new MergedCandidates(meCandidates, domainCandidates, merged);
        return merged;
    }

    @Nullable
    private GTRecipe scanCandidates(GTRecipeType type, List<GTRecipe> candidates,
                                    @Nullable RecipeCharge charge, int parallelBudget) {
        int total = candidates.size();
        if (total == 0) {
            return null;
        }
        // 候选列表缩短时才需取模。失败时只推进本次扫描，成功后才更新轮转游标。
        Cursor cursor = cursors.computeIfAbsent(type, key -> new Cursor());
        int index = cursor.next;
        if (index >= total) index %= total;
        for (int i = 0; i < total; i++) {
            GTRecipe raw = candidates.get(index);
            if (++index == total) index = 0;
            if (!failedThisTick.isEmpty() && failedThisTick.contains(raw)) {
                continue;
            }
            if (!lockAllows(raw)) {
                failedThisTick.add(raw);
                continue;
            }
            if (!owner.acceptsCandidate(raw)) {
                failedThisTick.add(raw);
                continue;
            }
            GTRecipe selected;
            if (!owner.usesStandardParallel()) {
                selected = preparedCache.get(raw);
                if (selected == null) {
                    try {
                        selected = owner.prepareBatch(raw);
                    } catch (RuntimeException ignored) {
                        failedThisTick.add(raw);
                        continue;
                    }
                    if (selected == null) {
                        failedThisTick.add(raw);
                        continue;
                    }
                    preparedCache.put(raw, selected);
                }
                if (!RecipeRunnerHelper.matchRecipeOutput(machine, selected)) {
                    continue;
                }
            } else {
                GTRecipe modified = owner.modifyRecipe(raw);
                if (modified == null) {
                    continue;
                }
                Pair<GTRecipe, Integer> par = GTRecipeModifiers.accurateParallel(
                        machine.self(), modified, parallelBudget, false);
                selected = par.getFirst();
                if (selected == null) {
                    continue;
                }
                if (selected != modified) {
                    IGTRecipe src = IGTRecipe.of(modified);
                    IGTRecipe dst = IGTRecipe.of(selected);
                    dst.setBatchProcessed(src.isBatchProcessed());
                    dst.setBatchSize(src.getBatchSize());
                }
                if (!RecipeRunnerHelper.matchRecipeInput(machine, selected)) {
                    continue;
                }
                GTRecipe.ActionResult tickResult = selected.matchTickRecipe(machine);
                if (!tickResult.isSuccess()) {
                    continue;
                }
                GTRecipe.ActionResult conditionResult = selected.checkConditions(owner.asRecipeLogic());
                if (!conditionResult.isSuccess()) {
                    continue;
                }
                if (!RecipeRunnerHelper.matchRecipeOutput(machine, selected)) {
                    continue;
                }
            }

            if (charge != null) {
                if (!charge.check(selected)) {
                    continue;
                }
                if (!charge.commit()) {
                    charge.rollback();
                    continue;
                }
            }
            startsThisTick++;
            cursor.next = index;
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
