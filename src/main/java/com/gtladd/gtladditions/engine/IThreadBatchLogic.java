package com.gtladd.gtladditions.engine;

import org.gtlcore.gtlcore.api.machine.trait.ILockRecipe;

import com.gregtechceu.gtceu.api.capability.recipe.RecipeCapability;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.GTRecipeType;

import net.minecraft.resources.ResourceLocation;

import com.gtladd.gtladditions.engine.ConcurrentRecipeEngine.Thread;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * 调度组件与逻辑壳之间的唯一契约：找配方要问的输入、开批要回调的动作、Jade 要读的只读数，
 * 全部在这里。{@link BatchFinder} / {@link ConcurrentRecipeEngine} 只认本接口。
 */
public interface IThreadBatchLogic extends ILockRecipe {

    // ================= 引擎 ↔ 逻辑的动作 =================

    /** 逻辑壳自身（{@link GTRecipe#checkConditions(RecipeLogic)} 要的就是它）。 */
    RecipeLogic asRecipeLogic();

    /** 宿主机器（供实现方取配方类型／能力仓；引擎本体不使用）。 */
    IRecipeLogicMachine machine();

    /** 同时能跑几条；1 就等于关掉并发。 */
    int slots();

    /** 开一条新线程：找配方 + 资源预留 + 扣料一次完成；返回 null ⇒ 本 tick 不再补槽。 */
    @Nullable
    Thread openThread();

    /** 每 tick 的输入（只有 EU），不够的线程原地等；返回每条是否扣到。 */
    boolean[] tickInputs(List<Thread> group);

    /** 线程收尾：afterWorking / postWorking / 出料。 */
    void finishOutputs(Thread thread);

    // ================= 找配方要问的输入 =================

    /** 每 tick 输入的 chance cache（{@link RecipeLogic#getChanceCaches()} 的转出）。 */
    Map<RecipeCapability<?>, Object2IntMap<?>> chanceCaches();

    /** ME 样板仓里已解码的候选；返回空表 ⇒ 回落到整张配方表分片扫描。 */
    default List<GTRecipe> meCachedCandidates(GTRecipeType type) {
        return List.of();
    }

    /** 按料池 domain 反查出的候选（含活跃样板槽）；返回空表 ⇒ 回落到 ME 缓存与整表扫描。 */
    default List<GTRecipe> domainCandidates(GTRecipeType type) {
        return List.of();
    }

    /** 料池账本预判：true = 这条候选在当前料池里连 1 份都做不了。判不准一律 false（放行）。 */
    default boolean poolCannotProduce(GTRecipe recipe) {
        return false;
    }

    default boolean acceptsType(GTRecipe recipe, GTRecipeType type) {
        return recipe != null && recipe.getType() == type;
    }

    /** 机器里是否真的有物品/流体输入（不是「挂了 ME 仓」）。false 时整表上一段冷却。 */
    boolean hasRealItemOrFluidInput();

    /** ME 样板仓里是否还有待跑的样板（「ME 缓存为空时要不要扫整表」的判据）。 */
    default boolean hasWaitingMePattern() {
        return false;
    }

    /** 走机器自己的配方修改器（超频/降档/EBF 等）。 */
    default GTRecipe modifyRecipe(GTRecipe raw) {
        return raw;
    }

    /** 候选的额外准入判定（层级/条件/温度）；false ⇒ 跳过这条候选。 */
    default boolean acceptsCandidate(GTRecipe raw) {
        return true;
    }

    /** 多配方表的机器是否跨表轮转扫描（单表机器恒 false 也无所谓）。 */
    default boolean crossTableScan() {
        return true;
    }

    /** 虚拟线程预取的候选；默认 null = 不走预取。 */
    @Nullable
    default GTRecipe prefetchedCandidate() {
        return null;
    }

    /** true = 通用引擎折算链；false = 由 {@link #prepareBatch(GTRecipe)} 自备折算。 */
    default boolean usesStandardParallel() {
        return true;
    }

    /** 自备折算：原始配方 → 一条线程的批次；返回 null ⇒ 这条候选开不了。 */
    default GTRecipe prepareBatch(GTRecipe raw) {
        return null;
    }

    /** 每条线程的并行额度（机器自身并行数）。 */
    default int parallelBudget() {
        return 1;
    }

    /** 在跑线程占用的配方 id（按原始配方身份）。 */
    ObjectSet<ResourceLocation> runningRecipeIds();

    /** 记住这条线程开的配方（去重/诊断用），并刷新并行读数。 */
    default void noteThreadOpened(@Nullable GTRecipe raw, @Nullable GTRecipe selected) {}

    // ================= Jade 的只读读数 =================

    /** 当前在跑的批次数。 */
    int runningBatches();

    /** 每条在跑批次的只读快照（服务端求值；客户端拿不到，读到的通常是空表）。 */
    List<MultiModeRecipeLogic.BatchView> snapshotBatches();

    /** 上一 tick 实际付出去的 EU/t 总和（只统计真正推进了的线程）。 */
    default long deliveredEUt() {
        return 0L;
    }

    /** 同上，但保留超过 long 的精度（并发总和可能溢出 long）。 */
    default double deliveredEUtDouble() {
        return (double) deliveredEUt();
    }

    /** 引擎是否已接管配方执行；极限/均分仍由原逻辑代跑，Jade 读数保持原样。 */
    default boolean usesThreadEngine() {
        return false;
    }
}
