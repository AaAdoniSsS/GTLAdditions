package com.gtladd.gtladditions.engine;

import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.GTRecipeSerializer;
import com.gregtechceu.gtceu.api.recipe.RecipeHelper;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一台机器同时跑多条配方，每条是一个 {@link Thread}，各有自己的 progress／duration／use。
 * 调度器只做三件事：推进、摘掉跑完的、有空位就开新线程。
 *
 * <p>
 * 开线程由 {@link IThreadBatchLogic#openThread()} 一步完成（走 {@link BatchFinder#lookupRecipe}），
 * 「看到的库存」和「扣掉的库存」是同一次调用。tick 顺序：先推进（输入不够原地等），
 * 再摘表并出料，最后开新线程（返回 null 就停）。
 *
 * @see Thread
 * @see IThreadBatchLogic
 * @see BatchFinder.RecipeCharge
 */
public final class ConcurrentRecipeEngine {

    /**
     * 一条批次：{@code recipe} 是套过修改器/并行、由 {@link BatchFinder.RecipeCharge} 提交过的最终配方，
     * {@code duration} 开线程时钉死，{@code use} 是实际吃到的并行额度（Jade 的 R 读数只读它）。
     * 各线程互不共享 recipe 对象，由 {@link ConcurrentRecipeEngine} 统一推进。
     */
    public static final class Thread {

        public final GTRecipe recipe;
        public final int duration;
        public int progress;
        public final long use;
        /** 开线程时算一次的 EU/t，避免每 tick 逐条重算。 */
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

        /** 读档恢复：id 重新分配，进度按存档恢复。 */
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

    /** 存档键（追加键，老存档没有就回落为空线程表）。 */
    public static final String TAG_BATCHES = "gtlmodular_print_threads";

    private static final String TAG_PROGRESS = "progress";
    private static final String TAG_ID = "id";
    private static final String TAG_RECIPE = "recipe";

    /** 线程表（下标 = 位置，不是稳定 ID；稳定编号见 {@link Thread#getID()}）。 */
    private final List<Thread> threads = new ArrayList<>();

    private final List<Thread> finishedScratch = new ArrayList<>();

    /** 线程编号池：回收后从最小空位复用，编号始终落在 1..活跃批次。 */
    private final BitSet usedIds = new BitSet();

    /**
     * 料只够开 3 条时，开满 3 条后第 4 次 openThread 会返回 null（断档）。
     * 若不冷却，每 tick 都会重试 8 次空扫。这里在断档后暂停开批若干 tick，
     * 直到 {@link #pokeOpen()}（玩家放料 / AE 推样板）或冷却到期才重试。
     * ⇒ 实际线程数 = 真正有料能跑的条数，不空转、不预开；slots 只是天花板。
     */
    private long openCooldownUntil = Long.MIN_VALUE;

    /** 断档冷却 tick 数（短，避免断档后新料晚一个窗口才被看到）。 */
    private static final int OPEN_COOLDOWN_TICKS = 5;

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

    /** 停机、拆机、切模式时清干净；已扣的料不退回（与 GTCEu 基类一致）。 */
    public void clear() {
        threads.clear();
        usedIds.clear();
    }

    /** 交回原逻辑时的清空（语义同 {@link #clear()}）。 */
    public void resetRecipeLogic() {
        threads.clear();
        usedIds.clear();
    }

    /** 每个 server tick：推进 → 摘掉涨满的 → 有空位就开新线程。 */
    public void tick(IThreadBatchLogic host) {
        if (host == null) {
            return;
        }

        // 分配与 hasNext/next 虚调用。finishedScratch 复用，无新分配；正序收集完成线程、
        // 正序 finishOutputs，与原 Iterator 版的调用顺序逐字一致。
        finishedScratch.clear();
        Map<GTRecipe, List<Thread>> pending = new IdentityHashMap<>();
        for (int i = 0; i < threads.size(); i++) {
            Thread thread = threads.get(i);
            pending.computeIfAbsent(thread.recipe, key -> new ArrayList<>()).add(thread);
        }
        for (List<Thread> group : pending.values()) {
            boolean[] paid = host.tickInputs(group);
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
            host.finishOutputs(scratch);
            freeId(scratch.id);
        }

        int slots = Math.max(1, host.slots());
        long now;
        try {
            var self = host.machine() == null ? null : host.machine().self();
            now = self == null ? 0L : self.getOffsetTimer();
        } catch (Throwable ignored) {
            // 取不到时钟就当作一直在冷却外（退回旧的每 tick 尝试，功能不丢）
            now = Long.MAX_VALUE;
        }
        if (threads.size() < slots && now >= openCooldownUntil) {
            boolean openedAny = false;
            while (threads.size() < slots) {
                Thread thread = host.openThread();
                if (thread == null) {
                    break;
                }
                threads.add(thread);
                openedAny = true;
            }
            // 没开出来且有空位 ⇒ 断档：冷却一小段，等放料/ME 推样板（pokeOpen）叫醒。
            if (!openedAny && threads.size() < slots && now != Long.MAX_VALUE) {
                openCooldownUntil = now + OPEN_COOLDOWN_TICKS;
            }
        }
    }

    /**
     * 由 {@link MultiModeRecipeLogic#pokeScan()} 转发。
     */
    public void pokeOpen() {
        openCooldownUntil = Long.MIN_VALUE;
    }

    /** 存每条线程的配方本体、单独存的配方 id、进度。 */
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

    /** 读档：先清空再恢复；单条坏档只跳过那一条，绝不外抛。 */
    public void load(CompoundTag parent) {
        threads.clear();
        usedIds.clear();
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
}
