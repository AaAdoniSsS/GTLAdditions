package com.gtladd.gtladditions.mixin.gtlcore.machine.part;

import org.gtlcore.gtlcore.common.machine.multiblock.part.ae.MERecipePatternBufferPartMachine;

import com.gregtechceu.gtceu.api.recipe.GTRecipe;

import com.gtladd.gtladditions.api.recipe.ledger.MERecipePatternRecipeCacheView;
import it.unimi.dsi.fastutil.ints.Int2ReferenceMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = MERecipePatternBufferPartMachine.class, remap = false)
public abstract class MERecipePatternBufferPartMachineMixin implements MERecipePatternRecipeCacheView {

    @Shadow
    @Final
    private Int2ReferenceMap<GTRecipe> recipeCache;

    @Override
    public Int2ReferenceMap<GTRecipe> getPatternRecipeCache() {
        return recipeCache;
    }
}
