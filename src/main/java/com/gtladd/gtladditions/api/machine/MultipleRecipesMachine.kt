package com.gtladd.gtladditions.api.machine

import org.gtlcore.gtlcore.api.machine.trait.IBatchMachine
import org.gtlcore.gtlcore.api.machine.trait.IRecipeStatus
import org.gtlcore.gtlcore.common.machine.multiblock.electric.WorkableElectricMultipleRecipesMachine

import com.gregtechceu.gtceu.api.gui.fancy.ConfiguratorPanel
import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic
import com.gregtechceu.gtceu.api.recipe.GTRecipe

import com.lowdragmc.lowdraglib.syncdata.annotation.DescSynced
import com.lowdragmc.lowdraglib.syncdata.annotation.Persisted
import com.lowdragmc.lowdraglib.syncdata.field.ManagedFieldHolder

import net.minecraft.network.chat.Component

import com.gtladd.gtladditions.api.machine.gui.GTLAddMultiRecipeMachineConfigurator
import com.gtladd.gtladditions.api.machine.gui.MultiblockDisplayText
import com.gtladd.gtladditions.api.machine.logic.MultipleRecipesLogic
import com.gtladd.gtladditions.api.machine.logic.ThreadedMultipleRecipesLogic
import com.gtladd.gtladditions.api.recipe.FastRecipeModify
import com.gtladd.gtladditions.api.recipe.ledger.RecipeSearchContext
import com.gtladd.gtladditions.config.ConfigHolder
import com.gtladd.gtladditions.config.GTLAddMachineMode

open class MultipleRecipesMachine(holder: IMachineBlockEntity) :
    WorkableElectricMultipleRecipesMachine(holder), IGTLAddMachine, IBatchMachine, IRecipeSearchProvider, IThreadMachine, IThreadedRecipeMachine {

    private var searchCtx: RecipeSearchContext? = null

    override fun getSearchContext(): RecipeSearchContext? = searchCtx

    override fun setSearchContext(ctx: RecipeSearchContext?) {
        searchCtx = ctx
    }

    @Persisted
    @DescSynced
    private var limitDuration = ConfigHolder.INSTANCE.limitDuration

    @Persisted
    private var machineMode = ConfigHolder.INSTANCE.isMultiple.isMultiple

    @Persisted
    private var concurrentMode = ConfigHolder.INSTANCE.isMultiple.isConcurrent

    companion object {
        val MANAGED_FIELD_HOLDER = ManagedFieldHolder(
            MultipleRecipesMachine::class.java,
            WorkableElectricMultipleRecipesMachine.MANAGED_FIELD_HOLDER
        )
    }

    open fun getThread(): Int = 128

    override fun getThreads(): Int = if (addMode.isConcurrent) getThread() / IThreadedRecipeMachine.SLOT_DIVISOR else getThread()

    override fun baseThreads(): Int = getThread()

    override fun parallelMultiplier(): Int = maxParallel

    override fun engineEngaged(): Boolean = addMode.isConcurrent

    override fun createEngineFallbackLogic(): RecipeLogic {
        val logic = recipeLogic
        if (logic is ThreadedMultipleRecipesLogic) {
            return logic.createFallback()
        }
        return object : MultipleRecipesLogic(this@MultipleRecipesMachine) {
            override fun updateTickSubscription() {}
        }
    }

    open fun testBefore(obj: Any) = true

    open fun modifyRecipe(recipe: GTRecipe): FastRecipeModify.ReduceResult = FastRecipeModify.getDefaultReduce()

    open fun getOverClock(): FastRecipeModify.OverClockFactor = FastRecipeModify.getPerfectOverclock()

    override fun isBatchEnabled(): Boolean = false

    override fun setBatchEnabled(p0: Boolean) {}

    override fun supportsBatchProcessing(): Boolean = false

    override fun canConfigureBatchProcessing(): Boolean = false

    public override fun createRecipeLogic(vararg args: Any): RecipeLogic = ThreadedMultipleRecipesLogic(this)

    fun setReduction(reduceEUt: Double, reduceDuration: Double) {
        when (val logic = recipeLogic) {
            is ThreadedMultipleRecipesLogic -> logic.setReduction(reduceEUt, reduceDuration)
            is MultipleRecipesLogic -> logic.setReduction(reduceEUt, reduceDuration)
        }
    }

    override fun onStructureInvalid() {
        super.onStructureInvalid()
        searchCtx = null
    }

    override fun addDisplayText(textList: MutableList<Component>) {
        MultiblockDisplayText.builder(textList, isFormed())
            .setWorkingStatus(recipeLogic.isWorkingEnabled, recipeLogic.isActive)
            .addEnergyUsageLine(energyContainer)
            .addEnergyTierLine(tier)
            .addMachineModeLine(recipeType)
            .addParallelsLine(maxParallel)
            .addWorkingStatusLine()
            .addProgressLine(recipeLogic.progressPercent)
            .addRecipeStatus(recipeLogic as IRecipeStatus)
        this.definition.additionalDisplay.accept(this, textList)
    }

    override fun getFieldHolder() = MANAGED_FIELD_HOLDER

    override fun attachConfigurators(configuratorPanel: ConfiguratorPanel) {
        super.attachConfigurators(configuratorPanel)
        configuratorPanel.attachConfigurators(GTLAddMultiRecipeMachineConfigurator(this))
    }

    override var limitedDuration: Int
        get() = this.limitDuration
        set(value) {
            this.limitDuration = value
        }

    override var addMode: GTLAddMachineMode
        get() = when {
            concurrentMode -> GTLAddMachineMode.CONCURRENT_MODE
            machineMode -> GTLAddMachineMode.EQUALLY_DIVIDED_MODE
            else -> GTLAddMachineMode.EXTREME_MODE
        }
        set(mode) {
            this.concurrentMode = mode.isConcurrent
            this.machineMode = mode.isMultiple
        }
}
