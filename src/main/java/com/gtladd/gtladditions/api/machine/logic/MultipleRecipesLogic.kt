package com.gtladd.gtladditions.api.machine.logic

import org.gtlcore.gtlcore.api.machine.trait.IRecipeStatus
import org.gtlcore.gtlcore.api.recipe.RecipeResult
import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper.*
import org.gtlcore.gtlcore.common.machine.trait.MultipleRecipesLogic

import com.gregtechceu.gtceu.api.recipe.GTRecipe
import com.gregtechceu.gtceu.api.recipe.lookup.GTRecipeLookup

import com.gtladd.gtladditions.api.machine.ICoilMachine
import com.gtladd.gtladditions.api.machine.MultipleRecipesMachine
import com.gtladd.gtladditions.api.recipe.FastRecipeModify
import com.gtladd.gtladditions.api.recipe.OptimizedRecipeSearch
import com.gtladd.gtladditions.api.recipe.ledger.RecipeSearchContext
import com.gtladd.gtladditions.utils.GTRecipeUtils.euTier
import com.gtladd.gtladditions.utils.GTRecipeUtils.getMultipleRecipe
import com.gtladd.gtladditions.utils.GTRecipeUtils.getOverclockRecipe
import com.gtladd.gtladditions.utils.GTRecipeUtils.withSearchContext
import com.gtladd.gtladditions.utils.MathUtil.maxToInt
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet

open class MultipleRecipesLogic(private val gtlAddMachine: MultipleRecipesMachine) :
    MultipleRecipesLogic(gtlAddMachine), IRecipeStatus {

    private var drivenByOwner = false

    internal fun markDrivenByOwner() {
        drivenByOwner = true
    }

    // 作为 MultiModeRecipeLogic 的内层 fallback 时，tick 只能由外层驱动；独立使用时仍由 RecipeLogic 自行订阅。
    override fun updateTickSubscription() {
        if (!drivenByOwner) super.updateTickSubscription()
    }

    override fun findAndHandleRecipe() {
        lastRecipe = null
        recipeStatus = null
        gtlAddMachine.withSearchContext { ctx ->
            (if (gtlAddMachine.isMultipleMode) getMultipleRecipe(ctx) else getOverclockRecipe(ctx))?.let { recipe ->
                if (matchRecipeOutput(machine, recipe)) setupRecipe(recipe)
            }
        }
    }

    protected fun getMultipleRecipe(ctx: RecipeSearchContext?): GTRecipe? = gtlAddMachine.getMultipleRecipe(lookupRecipeIterator(ctx), gtlAddMachine::testBefore, gtlAddMachine::modifyRecipe, gtlAddMachine.getThread(), gtlAddMachine.limitedDuration, ctx)

    private fun getOverclockRecipe(ctx: RecipeSearchContext?): GTRecipe? = gtlAddMachine.getOverclockRecipe(::findAndModifyRecipe, gtlAddMachine::testBefore, gtlAddMachine.getThread(), gtlAddMachine.limitedDuration, ctx)

    private fun lookupRecipeIterator(ctx: RecipeSearchContext?): MutableSet<GTRecipe> {
        if (this.isLock) {
            val lock = lockRecipe
            if (lock == null) {
                val recipe = OptimizedRecipeSearch.find(gtlAddMachine, getLookup().lookup, ::checkConditionsOnly)
                    ?: return mutableSetOf()
                return mutableSetOf(recipe)
            }
            if (!checkRecipe(lock)) return mutableSetOf()
            if (ctx == null) return mutableSetOf(lock)
            val find = ctx.tryPlan(lock, 1)
            return if (find != null) mutableSetOf(lock) else mutableSetOf()
        } else {
            val recipeSet = ObjectOpenHashSet<GTRecipe>()
            if (ctx != null) {
                recipeSet.addAll(OptimizedRecipeSearch.collectCandidates(gtlAddMachine, getLookup().lookup, ::checkConditionsOnly))
            }
            recipeSet.remove(null)
            return recipeSet
        }
    }

    private fun findAndModifyRecipe(parallel: Long): GTRecipe? {
        val ctx = gtlAddMachine.getActiveSearchContext()
        if (this.isLock) {
            val recipe = when {
                lockRecipe == null -> OptimizedRecipeSearch.find(gtlAddMachine, getLookup().lookup, ::checkConditionsOnly)
                checkRecipe(lockRecipe) -> lockRecipe
                else -> return null
            } ?: return null
            return FastRecipeModify.modify(
                gtlAddMachine,
                recipe,
                parallel,
                ocResult = gtlAddMachine.getOverClock(),
                reResult = gtlAddMachine::modifyRecipe
            )?.let { if (checkRecipe(it)) it else null }
        }
        val recipe = if (ctx != null) {
            OptimizedRecipeSearch.find(gtlAddMachine, getLookup().lookup, ::checkConditionsOnly)
        } else {
            null
        } ?: return null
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
            if (np < 1 || ++attempts >= 4) return null
            p = np
        }
    }

    open fun getLookup(): GTRecipeLookup = machine.recipeType.lookup

    override fun onRecipeFinish() {
        if (finishRecipeAndContinue {
                gtlAddMachine.withSearchContext { ctx ->
                    (if (gtlAddMachine.isMultipleMode) getMultipleRecipe(ctx) else getOverclockRecipe(ctx))?.let { recipe ->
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

    open fun checkConditionsOnly(recipe: GTRecipe): Boolean = recipe.euTier <= getMachine().getTier() && recipe.checkConditions(machine.recipeLogic).isSuccess &&
        (machine as? ICoilMachine)?.let { coilOk(it, recipe) } ?: true

    private fun coilOk(coil: ICoilMachine, recipe: GTRecipe): Boolean {
        val temp = coil.coilType.coilTemperature + 100L * (0 maxToInt (getMachine().getTier() - 2))
        if (temp < recipe.data.getInt("ebf_temp")) {
            RecipeResult.of(machine, RecipeResult.FAIL_NO_ENOUGH_TEMPERATURE)
            return false
        }
        return true
    }

    protected fun checkRecipe(recipe: GTRecipe) = matchRecipe(machine, recipe) && checkConditionsOnly(recipe)
}
