package com.gtladd.gtladditions.api.machine.logic

import org.gtlcore.gtlcore.api.machine.ISuspendableMachine
import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper

import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic

/**
 * 完工统一收尾。返回 true 表示已经接续到下一配方，调用方不要清空 progress/duration。
 */
internal fun RecipeLogic.finishRecipeAndContinue(afterOutput: () -> Unit = {}, continueSearch: () -> Boolean): Boolean {
    val logicMachine = this.machine as IRecipeLogicMachine
    logicMachine.afterWorking()
    getLastRecipe()?.let { RecipeRunnerHelper.handleRecipeOutput(logicMachine, it) }
    afterOutput()
    if (logicMachine is ISuspendableMachine) {
        val ism = logicMachine as ISuspendableMachine
        if (ism.`gtlcore$isSuspendAfterFinish`()) {
            setStatus(RecipeLogic.Status.SUSPEND)
            ism.`gtlcore$setSuspendAfterFinish`(false)
        } else if (continueSearch()) {
            return true
        } else {
            setStatus(RecipeLogic.Status.IDLE)
        }
    }
    return false
}
