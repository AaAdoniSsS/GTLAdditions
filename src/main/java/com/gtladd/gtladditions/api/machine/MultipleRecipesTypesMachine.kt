package com.gtladd.gtladditions.api.machine

import org.gtlcore.gtlcore.api.machine.trait.IRecipeStatus

import com.gregtechceu.gtceu.api.gui.fancy.TabsWidget
import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity
import com.gregtechceu.gtceu.api.machine.fancyconfigurator.CombinedDirectionalFancyConfigurator
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic
import com.gregtechceu.gtceu.api.recipe.GTRecipe
import com.gregtechceu.gtceu.api.recipe.GTRecipeType
import com.gregtechceu.gtceu.api.recipe.lookup.GTRecipeLookup

import net.minecraft.network.chat.Component

import com.gtladd.gtladditions.api.machine.feature.IMultipleRecipeTypeMachine
import com.gtladd.gtladditions.api.machine.gui.GTLAddMachineModeFancyConfigurator
import com.gtladd.gtladditions.api.machine.gui.MultiblockDisplayText
import com.gtladd.gtladditions.api.machine.logic.BatchMultipleRecipesLogic
import com.gtladd.gtladditions.api.recipe.MultiGTRecipeType

open class MultipleRecipesTypesMachine(holder: IMachineBlockEntity) : MultipleRecipesMachine(holder), IMultipleRecipeTypeMachine {

    override fun createRecipeLogic(vararg args: Any): RecipeLogic = MultiRecipesTypesLogic(this)

    override fun getRecipeType(): GTRecipeType = multiRecipeType

    override fun attachSideTabs(sideTabs: TabsWidget) {
        sideTabs.setMainTab(this)
        if (multiRecipeTypes.size > 1) sideTabs.attachSubTab(GTLAddMachineModeFancyConfigurator(this))
        CombinedDirectionalFancyConfigurator.of(self(), self())?.let { sideTabs.attachSubTab(it) }
    }

    override val multiRecipeTypes: Array<GTRecipeType> = arrayOf()

    override fun addDisplayText(textList: MutableList<Component>) {
        MultiblockDisplayText.builder(textList, isFormed())
            .setWorkingStatus(recipeLogic.isWorkingEnabled, recipeLogic.isActive)
            .addEnergyUsageLine(energyContainer)
            .addEnergyTierLine(tier)
            .addMachineModeLine(multiRecipeType)
            .addParallelsLine(maxParallel)
            .addWorkingStatusLine()
            .addProgressLine(recipeLogic.progressPercent)
            .addRecipeStatus(recipeLogic as IRecipeStatus)
        this.definition.additionalDisplay.accept(this, textList)
    }

    open class MultiRecipesTypesLogic(private val typesMachine: MultipleRecipesTypesMachine) :
        BatchMultipleRecipesLogic(typesMachine) {

        override fun getLookup(): GTRecipeLookup = typesMachine.multiRecipeType.lookup

        override fun checkRecipeType(recipe: GTRecipe) = (typesMachine.multiRecipeType as? MultiGTRecipeType)?.getRecipeTypes()?.any { it == recipe.type } ?: super.checkRecipeType(recipe)
    }
}
