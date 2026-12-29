package com.gtladd.gtladditions.api.recipe.ledger;

import com.gregtechceu.gtceu.api.recipe.GTRecipe;

import it.unimi.dsi.fastutil.ints.Int2ReferenceMap;

public interface MERecipePatternRecipeCacheView {

    Int2ReferenceMap<GTRecipe> getPatternRecipeCache();
}
