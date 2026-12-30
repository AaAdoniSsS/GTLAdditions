package com.gtladd.gtladditions.api.machine.logic

import org.gtlcore.gtlcore.api.machine.trait.ILockRecipe
import org.gtlcore.gtlcore.api.machine.trait.IRecipeStatus
import org.gtlcore.gtlcore.api.recipe.IGTRecipe
import org.gtlcore.gtlcore.api.recipe.RecipeResult
import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper.matchRecipe
import org.gtlcore.gtlcore.integration.monitor.IMonitorRecipeInputs
import org.gtlcore.gtlcore.integration.monitor.MachineMonitorEntries

import com.gregtechceu.gtceu.api.capability.recipe.IO
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic
import com.gregtechceu.gtceu.api.recipe.GTRecipe

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag

import com.gtladd.gtladditions.api.machine.MultipleRecipeTypesMachine
import com.gtladd.gtladditions.api.machine.feature.ICoilMachine
import com.gtladd.gtladditions.api.machine.feature.IEnergyMachine
import com.gtladd.gtladditions.api.machine.feature.IRecipeSearchProvider
import com.gtladd.gtladditions.api.recipe.MultiGTRecipeType
import com.gtladd.gtladditions.api.recipe.OptimizedRecipeSearch
import com.gtladd.gtladditions.utils.GTRecipeUtils.getEU
import com.gtladd.gtladditions.utils.GTRecipeUtils.handleEUt
import com.gtladd.gtladditions.utils.GTRecipeUtils.matchEUt
import com.gtladd.gtladditions.utils.GTRecipeUtils.withSearchContext
import com.gtladd.gtladditions.utils.MachineUtil.finishRecipeAndContinue
import com.gtladd.gtladditions.utils.MathUtil.maxToInt

class MultiRecipeTypesLogic(private val multiTypeMachine: MultipleRecipeTypesMachine) :
    RecipeLogic(multiTypeMachine), ILockRecipe, IRecipeStatus, IMonitorRecipeInputs {
    private var eut = 0L

    override fun monitorInputs(): ListTag {
        val recipe = lastRecipe ?: return ListTag()
        if (recipe.data.contains(MachineMonitorEntries.BATCH_INPUTS)) {
            return recipe.data.getList(MachineMonitorEntries.BATCH_INPUTS, CompoundTag.TAG_COMPOUND.toInt()).copy()
        }
        return MachineMonitorEntries.inputs(recipe)
    }

    override fun getMachine(): MultipleRecipeTypesMachine {
        return super.getMachine() as MultipleRecipeTypesMachine
    }

    override fun findAndHandleRecipe() {
        lastRecipe = null
        lastOriginRecipe = null
        recipeStatus = null
        if (this.isLock && lockRecipe != null) {
            multiTypeMachine.withSearchContext { ctx ->
                this.lastOriginRecipe = lockRecipe
                ctx?.setOriginRecipe(lockRecipe)
                multiTypeMachine.modifyRecipe(lockRecipe)?.let { if (checkRecipe(it)) setupRecipe(it) }
            }
        } else {
            multiTypeMachine.withSearchContext { ctx ->
                if (ctx != null) {
                    handleSearchingRecipes(OptimizedRecipeSearch.find(multiTypeMachine, multiTypeMachine.multiRecipeType.lookup.lookup, ::checkConditionsOnly))
                }
            }
        }
    }

    override fun setupRecipe(recipe: GTRecipe) {
        if (!this.machine.beforeWorking(recipe)) {
            this.status = Status.IDLE
            this.progress = 0
            this.duration = 0
            return
        }
        val ctx = (multiTypeMachine as? IRecipeSearchProvider)?.getActiveSearchContext()
        ctx?.beginOwnMutation()
        val consumed = try {
            this.handleRecipeIO(recipe, IO.IN)
        } finally {
            ctx?.endOwnMutation()
        }
        if (consumed) {
            if (this.lastRecipe != null && recipe != this.lastRecipe) {
                this.chanceCaches.clear()
            }
            this.eut = recipe.getEU
            this.lastRecipe = recipe
            this.status = Status.WORKING
            this.progress = 0
            this.duration = recipe.duration
            ctx?.deductRecipe(recipe)
        }
    }

    override fun handleRecipeWorking() {
        checkNotNull(this.lastRecipe)

        if (eut.matchEUt(multiTypeMachine as IEnergyMachine)) {
            this.status = Status.WORKING
            eut.handleEUt(multiTypeMachine)
            if (!this.machine.onWorking()) {
                this.interruptRecipe()
                return
            }
            ++this.progress
            ++this.totalContinuousRunningTime
        } else {
            this.setWaiting(null)
        }

        if (this.status == Status.WAITING) this.doDamping()
    }

    private fun handleSearchingRecipes(recipe: GTRecipe?): Boolean {
        recipe?.let {
            multiTypeMachine.modifyRecipe(it)?.let { modify ->
                if (checkRecipe(modify)) {
                    if (isLock) lockRecipe = it
                    lastOriginRecipe = it
                    multiTypeMachine.getActiveSearchContext()?.setOriginRecipe(it)
                    setupRecipe(modify)
                    return true
                }
            }
        }
        return false
    }

    override fun onRecipeFinish() {
        if (finishRecipeAndContinue {
                multiTypeMachine.withSearchContext {
                    lastOriginRecipe?.let { handleSearchingRecipes(it) } ?: false
                }
            }
        ) {
            return
        }
        progress = 0
        duration = 0
    }

    override fun saveCustomPersistedData(tag: CompoundTag, forDrop: Boolean) {
        super.saveCustomPersistedData(tag, forDrop)
        tag.putLong("eut", eut)
    }

    override fun loadCustomPersistedData(tag: CompoundTag) {
        super.loadCustomPersistedData(tag)
        eut = tag.getLong("eut")
    }

    private fun checkConditionsOnly(recipe: GTRecipe): Boolean = (if (multiTypeMachine.multiRecipeType is MultiGTRecipeType) (multiTypeMachine.multiRecipeType as MultiGTRecipeType).getRecipeTypes().any { it == recipe.recipeType } else recipe.recipeType == multiTypeMachine.multiRecipeType) &&
        IGTRecipe.of(recipe).euTier <= multiTypeMachine.tier && recipe.checkConditions(this).isSuccess && (machine as? ICoilMachine)?.let { coilOk(it, recipe) } ?: true

    private fun coilOk(coil: ICoilMachine, recipe: GTRecipe): Boolean {
        val temp = coil.coilType.coilTemperature + 100L * (0 maxToInt (getMachine().getTier() - 2))
        if (temp < recipe.data.getInt("ebf_temp")) {
            RecipeResult.of(machine, RecipeResult.FAIL_NO_ENOUGH_TEMPERATURE)
            return false
        }
        return true
    }

    private fun checkRecipe(recipe: GTRecipe): Boolean = (if (multiTypeMachine.multiRecipeType is MultiGTRecipeType) (multiTypeMachine.multiRecipeType as MultiGTRecipeType).getRecipeTypes().any { it == recipe.recipeType } else recipe.recipeType == multiTypeMachine.multiRecipeType) &&
        matchRecipe(this.machine, recipe) && recipe.matchTickRecipe(machine).isSuccess && recipe.checkConditions(this).isSuccess && (machine as? ICoilMachine)?.let { coilOk(it, recipe) } ?: true
}
