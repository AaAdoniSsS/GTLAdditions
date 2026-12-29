package com.gtladd.gtladditions.api.machine

import org.gtlcore.gtlcore.api.machine.trait.IBatchMachine
import org.gtlcore.gtlcore.api.machine.trait.IRecipeCapabilityMachine
import org.gtlcore.gtlcore.api.machine.trait.IRecipeStatus
import org.gtlcore.gtlcore.common.machine.multiblock.electric.WorkableElectricMultipleRecipesMachine

import com.gregtechceu.gtceu.api.gui.GuiTextures
import com.gregtechceu.gtceu.api.gui.fancy.ConfiguratorPanel
import com.gregtechceu.gtceu.api.gui.fancy.IFancyConfiguratorButton
import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity
import com.gregtechceu.gtceu.api.machine.multiblock.WorkableElectricMultiblockMachine
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic
import com.gregtechceu.gtceu.api.recipe.GTRecipe

import com.lowdragmc.lowdraglib.syncdata.annotation.DescSynced
import com.lowdragmc.lowdraglib.syncdata.annotation.Persisted
import com.lowdragmc.lowdraglib.syncdata.field.ManagedFieldHolder

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component

import com.gtladd.gtladditions.api.machine.feature.IGTLAddMachine
import com.gtladd.gtladditions.api.machine.gui.GTLAddMultiRecipeMachineConfigurator
import com.gtladd.gtladditions.api.machine.gui.MultiblockDisplayText
import com.gtladd.gtladditions.api.machine.logic.BatchMultipleRecipesLogic
import com.gtladd.gtladditions.api.machine.logic.MultipleRecipesLogic
import com.gtladd.gtladditions.api.recipe.FastRecipeModify
import com.gtladd.gtladditions.api.recipe.ledger.RecipeSearchContext
import com.gtladd.gtladditions.config.ConfigHolder
import com.gtladd.gtladditions.config.GTLAddMachineMode
import com.gtladd.gtladditions.utils.ComponentUtil.toComponent

open class MultipleRecipesMachine(holder: IMachineBlockEntity) : WorkableElectricMultipleRecipesMachine(holder), IGTLAddMachine, IBatchMachine {

    private var searchCtx: RecipeSearchContext? = null

    override fun getSearchContext(): RecipeSearchContext? = searchCtx

    override fun setSearchContext(ctx: RecipeSearchContext?) {
        searchCtx = ctx
    }

    @Persisted
    @DescSynced
    private var limitDuration = ConfigHolder.INSTANCE.limitDuration

    @Persisted
    private var machineMode = ConfigHolder.INSTANCE.machineMode

    companion object {
        val MANAGED_FIELD_HOLDER = ManagedFieldHolder(
            MultipleRecipesMachine::class.java,
            WorkableElectricMultipleRecipesMachine.MANAGED_FIELD_HOLDER
        )
    }

    open fun getThread(): Int = 128

    open fun testBefore(obj: Any) = true

    open fun modifyRecipe(recipe: GTRecipe): FastRecipeModify.ReduceResult = FastRecipeModify.getDefaultReduce()

    open fun getOverClock(): FastRecipeModify.OverClockFactor = FastRecipeModify.getPerfectOverclock()

    override fun isBatchEnabled(): Boolean = false

    override fun setBatchEnabled(p0: Boolean) {}

    override fun supportsBatchProcessing(): Boolean = false

    override fun canConfigureBatchProcessing(): Boolean = false

    public override fun createRecipeLogic(vararg args: Any): RecipeLogic = BatchMultipleRecipesLogic(this)

    fun setReduction(reduceEUt: Double, reduceDuration: Double) {
        (recipeLogic as MultipleRecipesLogic).setReduction(reduceEUt, reduceDuration)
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

    // Compatible legacy data
    override fun loadCustomPersistedData(tag: CompoundTag) {
        if (tag.contains("machineMode", Tag.TAG_BYTE.toInt())) {
            val legacyMultiple = tag.getBoolean("machineMode")
            val legacyConcurrent = tag.getBoolean("concurrentMode")
            machineMode = when {
                legacyConcurrent -> GTLAddMachineMode.CONCURRENT_MODE
                legacyMultiple -> GTLAddMachineMode.EQUALLY_DIVIDED_MODE
                else -> GTLAddMachineMode.EXTREME_MODE
            }
        }
    }

    override fun attachConfigurators(configuratorPanel: ConfiguratorPanel) {
        configuratorPanel.attachConfigurators(
            IFancyConfiguratorButton.Toggle(
                GuiTextures.BUTTON_POWER.getSubTexture(0.0, 0.0, 1.0, 0.5),
                GuiTextures.BUTTON_POWER.getSubTexture(0.0, 0.5, 1.0, 0.5),
                { this.isWorkingEnabled },
                { _, pressed -> this.isWorkingEnabled = pressed }
            )
                .setTooltipsSupplier { listOf(if (it) "behaviour.soft_hammer.enabled".toComponent else "behaviour.soft_hammer.disabled".toComponent) }
        )
        IRecipeCapabilityMachine.attachConfigurators(configuratorPanel, self() as WorkableElectricMultiblockMachine)
        configuratorPanel.attachConfigurators(GTLAddMultiRecipeMachineConfigurator(this))
    }

    override var limitedDuration: Int
        get() = this.limitDuration
        set(value) {
            this.limitDuration = value
        }

    override var addMode: GTLAddMachineMode
        get() = machineMode
        set(mode) {
            this.machineMode = mode
        }
}
