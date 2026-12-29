package com.gtladd.gtladditions.mixin.gtceu.integration.jade;

import org.gtlcore.gtlcore.integration.monitor.MachineMonitorEntries;

import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.integration.jade.provider.CapabilityBlockProvider;
import com.gregtechceu.gtceu.integration.jade.provider.RecipeOutputProvider;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;

import com.gtladd.gtladditions.api.machine.logic.BatchMultipleRecipesLogic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;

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
        List<GTRecipe> recipes = new ArrayList<>();
        if (recipeLogic instanceof BatchMultipleRecipesLogic batch) {
            for (var view : batch.snapshotBatches()) recipes.add(view.getRecipe());
        }
        if (!recipes.isEmpty()) {
            MachineMonitorEntries.writeJadeOutputs(data, recipes);
        } else {
            var r = recipeLogic.getLastRecipe();
            if (r != null) {
                MachineMonitorEntries.writeJadeOutputs(data, r);
            }
        }
    }

    @Inject(method = "addTooltip", at = @At("TAIL"), remap = false)
    private void gtladditions$addFoldedOutputs(CompoundTag data, ITooltip tooltip, Player player,
                                               BlockAccessor block, BlockEntity blockEntity,
                                               IPluginConfig config, CallbackInfo ci) {
        int folded = data.getInt("gtladditions_output_folded");
        if (folded > 0) {
            tooltip.add(Component.translatable("gtladditions.jade.outputs_folded", folded).withStyle(ChatFormatting.GRAY));
        }
    }
}
