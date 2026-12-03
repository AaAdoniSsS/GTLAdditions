package com.gtladd.gtladditions.api.machine;

/**
 * 跨配方机器的属性：并发条数、每线程并行额度。
 * 引擎只认本接口给出的数字与开关，不依赖任何机器类。
 */
public interface IThreadedRecipeMachine {

    /** 引擎实际并发条数只取 {@link #baseThreads()} 的 {@code 1/SLOT_DIVISOR}，其余线程留白。 */
    int SLOT_DIVISOR = 2;

    /** 机器线程数；引擎实际并发条数是它的 {@code 1/SLOT_DIVISOR}，小于 1 时按 1 处理。 */
    int baseThreads();

    /** 并行倍率（普通多方块 1，巨构按线圈温度 2^n）；小于 1 时引擎按 1 处理。 */
    int parallelMultiplier();

    /** 引擎是否接管（由机器自己决定）。 */
    default boolean engineEngaged() {
        return false;
    }

    /** 原逻辑实例；返回 null ⇒ 交回 gtlcore 的 {@code MultipleRecipesLogic}。 */
    default com.gregtechceu.gtceu.api.machine.trait.RecipeLogic createEngineFallbackLogic() {
        return null;
    }
}
