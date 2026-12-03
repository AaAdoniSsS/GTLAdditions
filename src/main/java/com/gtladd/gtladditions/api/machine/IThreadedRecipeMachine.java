package com.gtladd.gtladditions.api.machine;

public interface IThreadedRecipeMachine {

    // 引擎实际并发条数 = baseThreads() / SLOT_DIVISOR，小于 1 按 1 算
    int SLOT_DIVISOR = 2;

    int baseThreads();

    // 并行倍率，普通多方块 1，巨构按线圈温度 2^n
    int parallelMultiplier();

    default boolean engineEngaged() {
        return false;
    }

    // null = 交回 gtlcore 的 MultipleRecipesLogic
    default com.gregtechceu.gtceu.api.machine.trait.RecipeLogic createEngineFallbackLogic() {
        return null;
    }
}
