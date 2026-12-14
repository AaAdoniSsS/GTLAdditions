package com.gtladd.gtladditions.api.machine.logic

import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic
import com.gregtechceu.gtceu.api.recipe.GTRecipe
import com.gregtechceu.gtceu.api.recipe.GTRecipeType

import com.gtladd.gtladditions.api.machine.MultipleRecipesMachine
import com.gtladd.gtladditions.api.recipe.FastRecipeModify
import com.gtladd.gtladditions.api.recipe.MultiGTRecipeType
import com.gtladd.gtladditions.engine.BatchScheduler
import com.gtladd.gtladditions.engine.MultiModeRecipeLogic

open class ThreadedMultipleRecipesLogic(
    private val gtlAddMachine: MultipleRecipesMachine,
    private val fallback: (() -> MultipleRecipesLogic)? = null
) : MultiModeRecipeLogic(gtlAddMachine) {

    private var fallbackLogic: MultipleRecipesLogic? = null
    private var reduceEUt = 1.0
    private var reduceDuration = 1.0

    fun createFallback(): RecipeLogic {
        val logic = fallback?.invoke() ?: object : MultipleRecipesLogic(gtlAddMachine) {
            override fun updateTickSubscription() {}
        }
        logic.setReduction(reduceEUt, reduceDuration)
        fallbackLogic = logic
        return logic
    }

    override fun setReduction(reduceEUt: Double, reduceDuration: Double) {
        this.reduceEUt = reduceEUt
        this.reduceDuration = reduceDuration
        super.setReduction(reduceEUt, reduceDuration)
        fallbackLogic?.setReduction(reduceEUt, reduceDuration)
    }

    override fun usesStandardParallel(): Boolean = false

    override fun prepareBatch(raw: GTRecipe): GTRecipe? = modifyRecipe(raw)

    override fun acceptsType(recipe: GTRecipe?, type: GTRecipeType?): Boolean {
        if (recipe == null || type == null) return false
        if (recipe.getType() === type) return true
        return type is MultiGTRecipeType && type.getTypeList().any { it === recipe.getType() }
    }

    override fun modifyRecipe(raw: GTRecipe): GTRecipe? {
        var pre: GTRecipe = raw
        for (part in gtlAddMachine.parts) {
            pre = part.modifyRecipe(pre) ?: return null
        }
        return FastRecipeModify.modify(
            gtlAddMachine,
            pre,
            parallelBudget().toLong(),
            ocResult = gtlAddMachine.getOverClock(),
            reResult = gtlAddMachine::modifyRecipe,
            lossySubTick = true
        )
    }

    override fun openThread(): BatchScheduler.Thread? {
        // 并发引擎不经过 getMultipleRecipe/getOverclockRecipe，机器的准入判定（电路、额外消耗）要在这里补一次
        if (!gtlAddMachine.testBefore(parallelBudget().toLong())) return null
        return super.openThread()
    }
}
