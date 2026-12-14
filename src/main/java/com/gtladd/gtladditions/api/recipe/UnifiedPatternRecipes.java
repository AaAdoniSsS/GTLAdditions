package com.gtladd.gtladditions.api.recipe;

import org.gtlcore.gtlcore.common.machine.multiblock.part.ae.MEPatternBufferPartMachineBase;
import org.gtlcore.gtlcore.common.machine.multiblock.part.ae.MERecipePatternBufferPartMachine;
import org.gtlcore.gtlcore.integration.ae2.handler.MERecipePatternHelper;

import com.gregtechceu.gtceu.api.recipe.GTRecipe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** 统合样板总成当前发布的派生配方，供并发引擎与极限/均分基线共用。 */
public final class UnifiedPatternRecipes {

    private static final Map<MERecipePatternBufferPartMachine, CacheEntry> CACHE = Collections.synchronizedMap(
            new WeakHashMap<MERecipePatternBufferPartMachine, CacheEntry>());

    private UnifiedPatternRecipes() {}

    public static List<GTRecipe> publishedRecipes(MEPatternBufferPartMachineBase machine) {
        if (!(machine instanceof MERecipePatternBufferPartMachine recipeBuffer) || recipeBuffer.isRemote()) {
            return List.of();
        }
        long revision = recipeBuffer.getConfigurationRevision();
        long reloadGeneration = MERecipePatternHelper.getReloadGeneration();
        CacheEntry cached = CACHE.get(recipeBuffer);
        if (cached != null && cached.revision() == revision && cached.reloadGeneration() == reloadGeneration) {
            return cached.recipes();
        }
        List<GTRecipe> recipes = new ArrayList<>();
        for (var pattern : recipeBuffer.searchRecipes("", Set.of())) {
            if (recipeBuffer.getRecipeStatus(pattern.id()) == 0) {
                recipes.add(pattern.recipe());
            }
        }
        if (recipes.isEmpty()) {
            // 尚未完成首次 refreshPatterns 时为空，不能把空列表钉在缓存里。
            return List.of();
        }
        List<GTRecipe> result = List.copyOf(recipes);
        CACHE.put(recipeBuffer, new CacheEntry(revision, reloadGeneration, result));
        return result;
    }

    /** 同一 id 可出现在多个配方类型下，去重键必须带上配方类型。 */
    public static String key(GTRecipe recipe) {
        return recipe.recipeType.registryName + "/" + recipe.id;
    }

    private record CacheEntry(long revision, long reloadGeneration, List<GTRecipe> recipes) {}
}
