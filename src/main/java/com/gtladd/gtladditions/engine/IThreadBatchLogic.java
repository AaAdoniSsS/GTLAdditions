package com.gtladd.gtladditions.engine;

import org.gtlcore.gtlcore.api.machine.trait.ILockRecipe;

import com.gregtechceu.gtceu.api.capability.recipe.RecipeCapability;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.GTRecipeType;

import net.minecraft.resources.ResourceLocation;

import com.gtladd.gtladditions.engine.BatchScheduler.Thread;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;

public interface IThreadBatchLogic extends ILockRecipe {

    RecipeLogic asRecipeLogic();

    IRecipeLogicMachine machine();

    int slots();

    @Nullable
    Thread openThread();

    // 返回每条是否扣到 EU，false 的原地等
    boolean[] tickInputs(List<Thread> group);

    void finishOutputs(Thread thread);

    Map<RecipeCapability<?>, Object2IntMap<?>> chanceCaches();

    default List<GTRecipe> domainCandidates(GTRecipeType type) {
        return List.of();
    }

    default List<GTRecipe> meCachedCandidates(GTRecipeType type) {
        return List.of();
    }

    default boolean acceptsType(GTRecipe recipe, GTRecipeType type) {
        return recipe != null && recipe.getType() == type;
    }

    default GTRecipe modifyRecipe(GTRecipe raw) {
        return raw;
    }

    default boolean acceptsCandidate(GTRecipe raw) {
        return true;
    }

    default boolean usesStandardParallel() {
        return true;
    }

    default GTRecipe prepareBatch(GTRecipe raw) {
        return null;
    }

    default int parallelBudget() {
        return 1;
    }

    ObjectSet<ResourceLocation> runningRecipeIds();

    default boolean isRecipeRunning(ResourceLocation id) {
        return runningRecipeIds().contains(id);
    }

    int runningBatches();

    List<MultiModeRecipeLogic.BatchView> snapshotBatches();

    default long deliveredEUt() {
        return 0L;
    }

    default double deliveredEUtDouble() {
        return (double) deliveredEUt();
    }

    default boolean usesThreadEngine() {
        return false;
    }
}
