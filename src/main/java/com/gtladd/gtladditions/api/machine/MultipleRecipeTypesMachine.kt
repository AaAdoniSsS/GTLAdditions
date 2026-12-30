package com.gtladd.gtladditions.api.machine

import org.gtlcore.gtlcore.api.machine.trait.IRecipeStatus

import com.gregtechceu.gtceu.api.gui.fancy.TabsWidget
import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity
import com.gregtechceu.gtceu.api.machine.fancyconfigurator.CombinedDirectionalFancyConfigurator
import com.gregtechceu.gtceu.api.machine.multiblock.WorkableElectricMultiblockMachine
import com.gregtechceu.gtceu.api.recipe.GTRecipe
import com.gregtechceu.gtceu.api.recipe.GTRecipeType

import net.minecraft.network.chat.Component

import com.gtladd.gtladditions.api.machine.feature.IMultipleRecipeTypeMachine
import com.gtladd.gtladditions.api.machine.feature.IRecipeSearchProvider
import com.gtladd.gtladditions.api.machine.gui.GTLAddMachineModeFancyConfigurator
import com.gtladd.gtladditions.api.machine.gui.MultiblockDisplayText
import com.gtladd.gtladditions.api.machine.logic.MultiRecipeTypesLogic
import com.gtladd.gtladditions.api.recipe.ledger.RecipeSearchContext

open class MultipleRecipeTypesMachine(holder: IMachineBlockEntity) :
    WorkableElectricMultiblockMachine(holder), IMultipleRecipeTypeMachine, IRecipeSearchProvider {

    private var searchCtx: RecipeSearchContext? = null

    override fun getSearchContext(): RecipeSearchContext? = searchCtx

    override fun setSearchContext(ctx: RecipeSearchContext?) {
        searchCtx = ctx
    }

    override fun getRecipeLogic() = super.getRecipeLogic() as MultiRecipeTypesLogic

    override fun createRecipeLogic(vararg args: Any) = MultiRecipeTypesLogic(this)

    open fun modifyRecipe(recipe: GTRecipe): GTRecipe? = recipe

    override fun attachSideTabs(sideTabs: TabsWidget) {
        sideTabs.setMainTab(this)
        if (multiRecipeTypes.size > 1) sideTabs.attachSubTab(GTLAddMachineModeFancyConfigurator(this))
        CombinedDirectionalFancyConfigurator.of(self(), self())?.let { sideTabs.attachSubTab(it) }
    }

    override val multiRecipeTypes: Array<GTRecipeType> = arrayOf()

    open fun parallel(): Int = 1

    override fun addDisplayText(textList: MutableList<Component>) {
        MultiblockDisplayText.builder(textList, isFormed())
            .setWorkingStatus(recipeLogic.isWorkingEnabled, recipeLogic.isActive)
            .addEnergyUsageLine(energyContainer)
            .addEnergyTierLine(tier)
            .addMachineModeLine(multiRecipeType)
            .addParallelsLine(parallel())
            .addWorkingStatusLine()
            .addProgressLine(recipeLogic.progressPercent)
            .addRecipeStatus(recipeLogic as IRecipeStatus)
    }
}
