package com.gtladd.gtladditions.mixin.gtceu.integration.jade;

import org.gtlcore.gtlcore.integration.monitor.MachineMonitorEntries;

import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.integration.jade.provider.CapabilityBlockProvider;
import com.gregtechceu.gtceu.integration.jade.provider.RecipeOutputProvider;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import com.gtladd.gtladditions.engine.MultiModeRecipeLogic;
import org.spongepowered.asm.mixin.Mixin;

import java.util.ArrayList;
import java.util.List;

@Mixin(value = RecipeOutputProvider.class, priority = 1100)
public abstract class RecipeOutputProviderMixin extends CapabilityBlockProvider<RecipeLogic> {

    protected RecipeOutputProviderMixin(ResourceLocation uid) {
        super(uid);
    }

    @Override
    protected void write(CompoundTag data, RecipeLogic recipeLogic) {
        if (!recipeLogic.isWorking()) {
            return;
        }
        data.putBoolean("Working", true);
        if (recipeLogic instanceof MultiModeRecipeLogic threaded) {
            var views = threaded.snapshotBatches();
            List<GTRecipe> recipes = new ArrayList<>(views.size());
            for (var view : views) {
                if (view.recipe() != null) {
                    recipes.add(view.recipe());
                }
            }
            if (!recipes.isEmpty()) {
                MachineMonitorEntries.writeJadeOutputs(data, recipes);
                return;
            }
        }
        var r = recipeLogic.getLastRecipe();
        if (r != null) {
            MachineMonitorEntries.writeJadeOutputs(data, r);
        }
    }
}
