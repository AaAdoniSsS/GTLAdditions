package com.gtladd.gtladditions.api.machine.logic

import org.gtlcore.gtlcore.api.machine.trait.IRecipeStatus
import org.gtlcore.gtlcore.api.recipe.RecipeResult
import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper.*
import org.gtlcore.gtlcore.common.machine.trait.MultipleRecipesLogic

import com.gregtechceu.gtceu.api.recipe.GTRecipe
import com.gregtechceu.gtceu.api.recipe.lookup.GTRecipeLookup

import com.gtladd.gtladditions.api.machine.MultipleRecipesMachine
import com.gtladd.gtladditions.api.machine.feature.ICoilMachine
import com.gtladd.gtladditions.api.recipe.FastRecipeModify
import com.gtladd.gtladditions.api.recipe.MultiGTRecipeType
import com.gtladd.gtladditions.api.recipe.OptimizedRecipeSearch
import com.gtladd.gtladditions.api.recipe.ledger.RecipeSearchContext
import com.gtladd.gtladditions.config.GTLAddMachineMode
import com.gtladd.gtladditions.utils.GTRecipeUtils.euTier
import com.gtladd.gtladditions.utils.GTRecipeUtils.getMultipleRecipe
import com.gtladd.gtladditions.utils.GTRecipeUtils.getOverclockRecipe
import com.gtladd.gtladditions.utils.GTRecipeUtils.withSearchContext
import com.gtladd.gtladditions.utils.MachineUtil.finishRecipeAndContinue
import com.gtladd.gtladditions.utils.MathUtil.maxToInt

open class MultipleRecipesLogic(private val gtlAddMachine: MultipleRecipesMachine) :
    MultipleRecipesLogic(gtlAddMachine), IRecipeStatus {

    override fun findAndHandleRecipe() {
        lastRecipe = null
        recipeStatus = null
        gtlAddMachine.withSearchContext { ctx ->
            when (gtlAddMachine.addMode) {
                GTLAddMachineMode.EQUALLY_DIVIDED_MODE -> getMultipleRecipe(ctx)
                GTLAddMachineMode.EXTREME_MODE -> getOverclockRecipe(ctx)
                else -> null
            }?.let { recipe ->
                if (matchRecipeOutput(machine, recipe)) setupRecipe(recipe)
            }
        }
    }

    protected fun getMultipleRecipe(ctx: RecipeSearchContext?): GTRecipe? = gtlAddMachine.getMultipleRecipe(lookupRecipeIterator(ctx), gtlAddMachine::testBefore, gtlAddMachine::modifyRecipe, gtlAddMachine.getThread(), gtlAddMachine.limitedDuration, ctx)

    private fun getOverclockRecipe(ctx: RecipeSearchContext?): GTRecipe? {
        if (ctx == null) {
            return gtlAddMachine.getOverclockRecipe(::findAndModifyRecipe, gtlAddMachine::testBefore, gtlAddMachine.getThread(), gtlAddMachine.limitedDuration, null)
        }
        val meRecipes = OptimizedRecipeSearch.collectMeRecipes(gtlAddMachine, ctx)
        var cursor = 0
        fun nextMeRecipe(parallel: Long): GTRecipe? {
            while (cursor < meRecipes.size) {
                val ref = meRecipes[cursor]
                if (!checkConditionsOnly(ref.recipe()) || ctx.tryPlan(ref.recipe(), 1, ref.part(), ref.slot()) == null) {
                    cursor++
                    continue
                }
                ctx.setOriginRecipe(ref.recipe())
                return modifyRecipe(ref.recipe(), parallel, ctx)
            }
            return null
        }
        return gtlAddMachine.getOverclockRecipe(
            { parallel ->
                if (cursor >= meRecipes.size) {
                    findAndModifyRecipeFallback(parallel, ctx)
                } else {
                    val recipe = nextMeRecipe(parallel)
                    if (recipe != null || cursor < meRecipes.size) recipe else findAndModifyRecipeFallback(parallel, ctx)
                }
            },
            gtlAddMachine::testBefore,
            gtlAddMachine.getThread(),
            gtlAddMachine.limitedDuration,
            ctx
        )
    }

    private fun lookupRecipeIterator(ctx: RecipeSearchContext?): Collection<GTRecipe> {
        if (ctx != null) return OptimizedRecipeSearch.collectCandidates(gtlAddMachine, getLookup().lookup, ::checkConditionsOnly)
        return emptyList()
    }

    private fun findAndModifyRecipe(parallel: Long): GTRecipe? {
        val ctx = gtlAddMachine.getActiveSearchContext()
        val recipe = if (ctx != null) {
            OptimizedRecipeSearch.find(gtlAddMachine, getLookup().lookup, ::checkConditionsOnly)
        } else {
            null
        } ?: return null
        return modifyRecipe(recipe, parallel, ctx)
    }

    private fun findAndModifyRecipeFallback(parallel: Long, ctx: RecipeSearchContext): GTRecipe? {
        val recipe = OptimizedRecipeSearch.findFallback(gtlAddMachine, getLookup().lookup, ::checkConditionsOnly) ?: return null
        return modifyRecipe(recipe, parallel, ctx)
    }

    private fun modifyRecipe(recipe: GTRecipe, parallel: Long, ctx: RecipeSearchContext?): GTRecipe? {
        var p = parallel
        var attempts = 0
        while (true) {
            val modified = FastRecipeModify.modify(
                gtlAddMachine,
                recipe,
                p,
                ocResult = gtlAddMachine.getOverClock(),
                reResult = gtlAddMachine::modifyRecipe
            ) ?: return null
            if (ctx == null) return modified
            val shrink = ctx.preCheckRecipe(modified)
            if (shrink >= 1.0) return modified
            var np = (p * shrink).toLong()
            if (np >= p) np = p - 1
            if (np < 1 || ++attempts >= 3) return null
            p = np
        }
    }

    open fun getLookup(): GTRecipeLookup = machine.recipeType.lookup

    override fun onRecipeFinish() {
        if (finishRecipeAndContinue {
                gtlAddMachine.withSearchContext { ctx ->
                    when (gtlAddMachine.addMode) {
                        GTLAddMachineMode.EQUALLY_DIVIDED_MODE -> getMultipleRecipe(ctx)
                        GTLAddMachineMode.EXTREME_MODE -> getOverclockRecipe(ctx)
                        else -> null
                    }?.let { recipe ->
                        if (matchRecipeOutput(machine, recipe)) {
                            setupRecipe(recipe)
                            return@withSearchContext true
                        }
                    }
                    false
                }
            }
        ) {
            return
        }
        progress = 0
        duration = 0
    }

    open fun checkConditionsOnly(recipe: GTRecipe): Boolean = (if (machine.recipeType is MultiGTRecipeType) (machine.recipeType as MultiGTRecipeType).getRecipeTypes().any { it == recipe.recipeType } else recipe.recipeType == machine.recipeType) &&
        recipe.euTier <= getMachine().getTier() && recipe.checkConditions(machine.recipeLogic).isSuccess &&
        (machine as? ICoilMachine)?.let { coil ->
            val temp = coil.coilType.coilTemperature + 100L * (0 maxToInt (getMachine().getTier() - 2))
            if (temp < recipe.data.getInt("ebf_temp")) {
                RecipeResult.of(machine, RecipeResult.FAIL_NO_ENOUGH_TEMPERATURE)
                return false
            }
            return true
        } ?: true
}
