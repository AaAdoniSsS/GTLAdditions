package com.gtladd.gtladditions.api.machine.logic

import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper
import org.gtlcore.gtlcore.utils.GTLUtil

import com.gregtechceu.gtceu.api.recipe.GTRecipe
import com.gregtechceu.gtceu.api.recipe.lookup.GTRecipeLookup

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag

import com.gtladd.gtladditions.api.machine.MultipleRecipesMachine
import com.gtladd.gtladditions.api.machine.feature.IEnergyMachine
import com.gtladd.gtladditions.api.machine.feature.IRecipeSearchProvider
import com.gtladd.gtladditions.api.recipe.FastRecipeModify
import com.gtladd.gtladditions.api.recipe.OptimizedRecipeSearch
import com.gtladd.gtladditions.api.recipe.ledger.RecipeSearchContext
import com.gtladd.gtladditions.config.GTLAddMachineMode
import com.gtladd.gtladditions.utils.GTRecipeUtils.getEU
import com.gtladd.gtladditions.utils.MachineUtil.finishRecipeAndContinue
import com.gtladd.gtladditions.utils.MachineUtil.maintenance
import it.unimi.dsi.fastutil.ints.IntArrayList

open class BatchMultipleRecipesLogic(private val addMachine: MultipleRecipesMachine) : MultipleRecipesLogic(addMachine) {

    data class Batch(val id: Int, val recipe: GTRecipe, val eut: Long, var progress: Int = 0)

    data class BatchView(val recipe: GTRecipe, val progress: Int, val duration: Int, val parallels: Int, val id: Int)

    private var slots: Array<Batch?> = emptyArray()
    private val freeIds = IntArrayList()
    var batchEngineActive = false
    private var candidateCursor = 0
    private var candidateLookup: GTRecipeLookup? = null
    private var domainCtx: RecipeSearchContext? = null
    var lastTickEUt = 0.0
    private var totalProgress = 0L
    private var totalDuration = 0L
    private var primaryId = -1

    init {
        ensureCapacity(desiredSlots())
        rebuildFreeIds()
    }

    private fun desiredSlots(): Int = maxOf(1, addMachine.getThread() / 2)

    private fun ensureCapacity(required: Int) {
        if (required <= slots.size) return
        slots = slots.copyOf(required)
        rebuildFreeIds()
    }

    private fun rebuildFreeIds() {
        freeIds.clear()
        for (i in slots.indices.reversed()) if (slots[i] == null) freeIds.add(i)
    }

    private fun clearSlots() {
        slots = arrayOfNulls(desiredSlots())
        rebuildFreeIds()
        totalProgress = 0
        totalDuration = 0
        primaryId = -1
    }

    private fun rebuildDisplayCache() {
        totalProgress = 0
        totalDuration = 0
        primaryId = -1
        for (i in slots.indices) {
            val batch = slots[i] ?: continue
            totalProgress += batch.progress
            totalDuration += maxOf(1, batch.recipe.duration)
            if (primaryId < 0) primaryId = i
        }
    }

    private fun beginDomainCycle() {
        val provider = addMachine as? IRecipeSearchProvider ?: return
        domainCtx = provider.beginSearchCycle(addMachine).also { it.beginCycle() }
    }

    private fun endDomainCycle() {
        (addMachine as? IRecipeSearchProvider)?.endSearchCycle()
        domainCtx = null
    }

    override fun serverTick() {
        if (isSuspend) return
        if (addMachine.addMode == GTLAddMachineMode.CONCURRENT_MODE) {
            if (!batchEngineActive) {
                if (isActive) {
                    super.serverTick()
                    return
                }
                batchEngineActive = true
            }
            tickSlots(true)
            return
        }
        if (batchEngineActive) {
            if (runningBatches() > 0) {
                tickSlots(false)
                return
            }
            batchEngineActive = false
            endDomainCycle()
            progress = 0
            duration = 0
            if (!isIdle) status = Status.IDLE
            return
        }
        super.serverTick()
    }

    override fun onRecipeFinish() {
        if (addMachine.addMode == GTLAddMachineMode.CONCURRENT_MODE) {
            finishRecipeAndContinue { false }
            progress = 0
            duration = 0
            if (!isIdle) status = Status.IDLE
            return
        }
        super.onRecipeFinish()
    }

    private fun tickSlots(allowStarts: Boolean) {
        ensureCapacity(desiredSlots())
        if (runningBatches() > 0 && !addMachine.onWorking()) {
            setWaiting(null)
            return
        }
        beginDomainCycle()
        val container = (addMachine as IEnergyMachine).energyContainerList
        var spent = 0.0
        var paidParallels = 0L
        val finished = ArrayList<Batch>()
        for (i in slots.indices) {
            val batch = slots[i] ?: continue
            if (primaryId < 0) primaryId = i
            val eut = batch.eut
            if (container.energyStored < eut) continue
            container.changeEnergy(-eut)
            spent += eut
            paidParallels += maxOf(1, batch.recipe.parallels).toLong()
            batch.progress++
            totalProgress++
            val duration = maxOf(1, batch.recipe.duration)
            if (batch.progress >= duration) {
                totalProgress -= batch.progress
                totalDuration -= duration
                if (primaryId == i) primaryId = -1
                finished.add(batch)
            }
        }
        lastTickEUt = spent
        for (batch in finished) {
            slots[batch.id] = null
            RecipeRunnerHelper.handleRecipeOutput(addMachine, batch.recipe)
            freeIds.add(batch.id)
        }
        if (allowStarts) fillSlots()
        writeDisplay(paidParallels)
    }

    private fun collectCandidates(): List<GTRecipe> {
        val type = getLookup()
        if (type !== candidateLookup) {
            candidateLookup = type
            candidateCursor = 0
        }
        return OptimizedRecipeSearch.collectCandidates(addMachine, type.lookup) { checkConditionsOnly(it) }
    }

    private fun fillSlots() {
        val desired = desiredSlots()
        if (runningBatches() >= desired || freeIds.isEmpty) return
        val candidates = collectCandidates()
        val size = candidates.size
        if (size == 0) return
        val maxStarts = minOf(MAX_STARTS_PER_TICK, desired - runningBatches(), freeIds.size)
        var starts = 0
        var misses = 0
        while (starts < maxStarts && misses < size) {
            val index = candidateCursor % size
            candidateCursor = (index + 1) % size
            if (startBatch(candidates[index])) {
                starts++
                misses = 0
            } else {
                misses++
            }
        }
    }

    private fun startBatch(raw: GTRecipe): Boolean {
        val recipe = prepareRecipe(raw) ?: return false
        if (!RecipeRunnerHelper.matchRecipeOutput(addMachine, recipe)) return false
        val id = freeIds.getInt(freeIds.size - 1)
        if (!consumeInputs(recipe)) return false
        domainCtx?.deductRecipe(recipe)
        freeIds.popInt()
        slots[id] = Batch(id, recipe, recipe.getEU)
        totalDuration += maxOf(1, recipe.duration)
        if (primaryId !in 0..id) primaryId = id
        return true
    }

    private fun prepareRecipe(raw: GTRecipe): GTRecipe? {
        val redR = addMachine.modifyRecipe(raw)
        return FastRecipeModify.modify(
            addMachine,
            raw,
            addMachine.maxParallel.toLong(),
            ocResult = addMachine.getOverClock(),
            lossySubTick = true,
            reResult = { FastRecipeModify.ReduceResult(redR.reduceEUt, redR.reduceDuration * addMachine.maintenance()) }
        )
    }

    private fun consumeInputs(recipe: GTRecipe): Boolean {
        if (!addMachine.testBefore(recipe)) return false
        domainCtx?.beginOwnMutation()
        val consumed = try {
            RecipeRunnerHelper.handleRecipeInput(addMachine, recipe)
        } finally {
            domainCtx?.endOwnMutation()
        }
        return consumed
    }

    private fun writeDisplay(paidParallels: Long) {
        val primary = if (primaryId >= 0) slots[primaryId] else null
        if (primary == null) {
            progress = 0
            duration = 0
            if (!isIdle) status = Status.IDLE
            return
        }
        lastRecipe = primary.recipe
        duration = primary.recipe.duration
        primary.recipe.data.putLong(ACTUAL_PARALLELS_KEY, paidParallels)
        val ratio = totalProgress.toDouble() / maxOf(1L, totalDuration)
        progress = (ratio * duration).toInt().coerceIn(0, duration)
        if (!isWorking) status = Status.WORKING
    }

    fun runningBatches(): Int = slots.size - freeIds.size

    fun snapshotBatches(): List<BatchView> {
        val out = ArrayList<BatchView>(runningBatches())
        for (batch in slots) {
            if (batch == null) continue
            out.add(
                BatchView(
                    batch.recipe,
                    batch.progress,
                    maxOf(1, batch.recipe.duration),
                    maxOf(1, batch.recipe.parallels),
                    batch.id
                )
            )
        }
        return out
    }

    override fun resetRecipeLogic() {
        super.resetRecipeLogic()
        batchEngineActive = false
        candidateCursor = 0
        lastTickEUt = 0.0
        clearSlots()
        endDomainCycle()
    }

    override fun saveCustomPersistedData(tag: CompoundTag, forDrop: Boolean) {
        super.saveCustomPersistedData(tag, forDrop)
        val list = ListTag()
        for (batch in slots) {
            if (batch == null) continue
            val entry = CompoundTag()
            entry.putInt(TAG_ID, batch.id)
            entry.putInt(TAG_PROGRESS, batch.progress)
            entry.put(TAG_RECIPE, GTLUtil.serializeNBT(batch.recipe))
            list.add(entry)
        }
        if (list.isEmpty()) tag.remove(TAG_BATCHES) else tag.put(TAG_BATCHES, list)
    }

    override fun loadCustomPersistedData(tag: CompoundTag) {
        super.loadCustomPersistedData(tag)
        clearSlots()
        candidateCursor = 0
        lastTickEUt = 0.0
        val list = tag.getList(TAG_BATCHES, Tag.TAG_COMPOUND.toInt())
        var required = slots.size
        for (i in list.indices) required = maxOf(required, list.getCompound(i).getInt(TAG_ID) + 1)
        ensureCapacity(required)
        for (i in list.indices) {
            val entry = list.getCompound(i)
            val id = entry.getInt(TAG_ID)
            if (id < 0 || id >= slots.size || slots[id] != null) continue
            val encoded = entry.get(TAG_RECIPE) ?: continue
            val recipe = GTLUtil.deserializeNBT(encoded) ?: continue
            val progress = entry.getInt(TAG_PROGRESS).coerceIn(0, maxOf(0, recipe.duration - 1))
            slots[id] = Batch(id, recipe, recipe.getEU, progress)
        }
        rebuildFreeIds()
        rebuildDisplayCache()
        batchEngineActive = addMachine.addMode == GTLAddMachineMode.CONCURRENT_MODE || runningBatches() > 0
    }

    companion object {
        private const val MAX_STARTS_PER_TICK = 8
        private const val TAG_BATCHES = "gtladditions_batch_batches"
        private const val TAG_ID = "id"
        private const val TAG_PROGRESS = "progress"
        private const val TAG_RECIPE = "recipe"
    }
}
