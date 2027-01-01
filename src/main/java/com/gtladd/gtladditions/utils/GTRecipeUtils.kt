package com.gtladd.gtladditions.utils

import org.gtlcore.gtlcore.api.machine.multiblock.ParallelMachine
import org.gtlcore.gtlcore.api.machine.trait.IRecipeCapabilityMachine
import org.gtlcore.gtlcore.api.recipe.IAdvancedContentModifier
import org.gtlcore.gtlcore.api.recipe.IGTRecipe
import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper.handleRecipeInput
import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper.matchRecipeInput
import org.gtlcore.gtlcore.api.recipe.chance.LongChanceLogic
import org.gtlcore.gtlcore.api.recipe.ingredient.LongIngredient
import org.gtlcore.gtlcore.integration.monitor.MachineMonitorEntries
import org.gtlcore.gtlcore.integration.monitor.MachineMonitorRuntime

import com.gregtechceu.gtceu.api.capability.recipe.EURecipeCapability
import com.gregtechceu.gtceu.api.capability.recipe.FluidRecipeCapability
import com.gregtechceu.gtceu.api.capability.recipe.ItemRecipeCapability
import com.gregtechceu.gtceu.api.capability.recipe.RecipeCapability
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine
import com.gregtechceu.gtceu.api.machine.multiblock.WorkableElectricMultiblockMachine
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic
import com.gregtechceu.gtceu.api.recipe.GTRecipe
import com.gregtechceu.gtceu.api.recipe.content.Content
import com.gregtechceu.gtceu.api.recipe.content.ContentModifier
import com.gregtechceu.gtceu.api.recipe.content.ContentModifier.multiplier
import com.gregtechceu.gtceu.api.recipe.ingredient.FluidIngredient
import com.gregtechceu.gtceu.api.recipe.ingredient.SizedIngredient
import com.gregtechceu.gtceu.data.recipe.builder.GTRecipeBuilder

import com.lowdragmc.lowdraglib.side.fluid.FluidStack

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.TagKey
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.Ingredient
import net.minecraft.world.level.material.Fluid

import com.gtladd.gtladditions.api.machine.feature.IEnergyMachine
import com.gtladd.gtladditions.api.machine.feature.IRecipeSearchProvider
import com.gtladd.gtladditions.api.recipe.FastRecipeModify
import com.gtladd.gtladditions.api.recipe.ParallelCalculate
import com.gtladd.gtladditions.api.recipe.content.ContentList
import com.gtladd.gtladditions.api.recipe.ledger.RecipeSearchContext
import com.gtladd.gtladditions.mixin.gtceu.api.FluidValueAccessor
import com.gtladd.gtladditions.utils.MachineUtil.maintenance
import com.gtladd.gtladditions.utils.MathUtil.maxToInt
import com.gtladd.gtladditions.utils.MathUtil.minToLong
import com.gtladd.gtladditions.utils.MathUtil.safeMultiply
import com.gtladd.gtladditions.utils.MathUtil.safePlus
import it.unimi.dsi.fastutil.objects.Object2IntMap
import it.unimi.dsi.fastutil.objects.ObjectArrayFIFOQueue
import it.unimi.dsi.fastutil.objects.ObjectArrayList
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap

import java.util.function.Predicate

@Suppress("UNCHECKED_CAST", "CAST_NEVER_SUCCEEDS")
object GTRecipeUtils {

    fun <T> WorkableElectricMultiblockMachine.withSearchContext(block: (RecipeSearchContext?) -> T): T {
        val provider = this as? IRecipeSearchProvider
        if (provider == null || this !is IRecipeCapabilityMachine) return block(null)
        provider.getActiveSearchContext()?.let { return block(it) }
        val ctx = provider.beginSearchCycle(this)
        return try {
            block(ctx)
        } finally {
            provider.endSearchCycle()
        }
    }

    private fun WorkableElectricMultiblockMachine.isMonitored(): Boolean {
        val machine = self()
        val level = machine.level
        return level is ServerLevel && MachineMonitorRuntime.isTargeted(level, machine.pos)
    }

    fun RecipeLogic.monitorInputsOf(): ListTag {
        val recipe = getLastRecipe() ?: return ListTag()
        if (recipe.data.contains(MachineMonitorEntries.BATCH_INPUTS)) {
            return recipe.data.getList(MachineMonitorEntries.BATCH_INPUTS, CompoundTag.TAG_COMPOUND.toInt()).copy()
        }
        return MachineMonitorEntries.inputs(recipe)
    }

    fun WorkableElectricMultiblockMachine.getOverclockRecipe(getRecipe: (Long) -> GTRecipe?, testBefore: (Any) -> Boolean = { true }, maxThread: Int, minDuration: Int, ctx: RecipeSearchContext? = null): GTRecipe? {
        if (!this.hasProxies()) return null
        val maxEUt = this.overclockVoltage
        if (maxEUt <= 0) return null
        val il = ContentList()
        val fl = ContentList()
        val captureMonitor = isMonitored()
        val monitorInputs = ListTag()
        val p = (this as ParallelMachine).maxParallel.toLong()
        var totalEu = 0.0
        var hasSubTickParallelized = false
        var batchSize = 1
        var actualParallels = 0L
        for (index in 1..maxThread) {
            val recipe = getRecipe.invoke(p) ?: break
            if (testBefore.invoke(recipe as Any)) {
                ctx?.beginOwnMutation()
                val consumed = try {
                    handleRecipeInput(this, recipe)
                } finally {
                    ctx?.endOwnMutation()
                }
                if (consumed) {
                    ctx?.deductRecipe(recipe)
                    if (captureMonitor) MachineMonitorEntries.appendInputs(monitorInputs, recipe)
                    hasSubTickParallelized = hasSubTickParallelized ||
                        IGTRecipe.of(recipe).isSubTickParallelized
                    actualParallels += IGTRecipe.of(recipe).realParallels
                    totalEu += recipe.duration * recipe.getEU.toDouble()
                    recipe.getOutputContents(ItemRecipeCapability.CAP)?.let { il.addAll(it) }
                    recipe.getOutputContents(FluidRecipeCapability.CAP)?.let { fl.addAll(it) }
                    batchSize = batchSize.coerceAtLeast(IGTRecipe.of(recipe).batchSize)
                } else {
                    ctx?.markStale()
                    break
                }
            } else {
                break
            }
            if (totalEu > maxEUt) break
        }
        if (il.isEmpty && fl.isEmpty) return null
        val d = totalEu / maxEUt
        val o = GTRecipeBuilder.ofRaw().duration(minDuration maxToInt d)
        o.tickInput[EURecipeCapability.CAP] = ContentList.getEUtList(if (d > minDuration) maxEUt else (maxEUt * d / minDuration))
        if (!il.isEmpty) o.output[ItemRecipeCapability.CAP] = il
        if (!fl.isEmpty) o.output[FluidRecipeCapability.CAP] = fl
        val result = o.buildRawRecipe().markInternallyAggregated()
        IGTRecipe.of(result).isSubTickParallelized = hasSubTickParallelized
        if (batchSize > 1) IGTRecipe.of(result).batchSize = batchSize
        if (captureMonitor) result.data.put(MachineMonitorEntries.BATCH_INPUTS, MachineMonitorEntries.merge(monitorInputs))
        result.markActualParallel(actualParallels)
        return result
    }

    fun WorkableElectricMultiblockMachine.getFastMultipleRecipe(getRecipe: (Long) -> GTRecipe?, maxThread: Int, minDuration: Int, ctx: RecipeSearchContext? = null): GTRecipe? {
        if (!this.hasProxies()) return null
        val maxEUt = this.overclockVoltage
        if (maxEUt <= 0) return null
        val il = ContentList()
        val fl = ContentList()
        val captureMonitor = isMonitored()
        val monitorInputs = ListTag()
        var rp = (this as ParallelMachine).maxParallel.toLong() * maxThread
        var totalEu = 0.0
        var actualParallels = 0L
        while (rp > 0) {
            val recipe = getRecipe.invoke(rp) ?: break
            ctx?.beginOwnMutation()
            val consumed = try {
                handleRecipeInput(this, recipe)
            } finally {
                ctx?.endOwnMutation()
            }
            if (consumed) {
                ctx?.deductRecipe(recipe)
                if (captureMonitor) MachineMonitorEntries.appendInputs(monitorInputs, recipe)
                actualParallels += recipe.longParallel
                rp -= recipe.longParallel
                totalEu += recipe.duration * recipe.getEU.toDouble()
                il.addAll(recipe.getOutputContents(ItemRecipeCapability.CAP))
                fl.addAll(recipe.getOutputContents(FluidRecipeCapability.CAP))
            } else {
                ctx?.markStale()
                break
            }
            if (totalEu > maxEUt.toDouble() * 20 * 500) break
        }
        if (il.isEmpty && fl.isEmpty) return null
        val d = totalEu / maxEUt
        val o = GTRecipeBuilder.ofRaw().duration(minDuration maxToInt d)
        o.tickInput[EURecipeCapability.CAP] = ContentList.getEUtList(if (d > minDuration) maxEUt else (maxEUt * d / minDuration))
        if (!il.isEmpty) o.output[ItemRecipeCapability.CAP] = il
        if (!fl.isEmpty) o.output[FluidRecipeCapability.CAP] = fl
        val result = o.buildRawRecipe().markInternallyAggregated()
        if (captureMonitor) result.data.put(MachineMonitorEntries.BATCH_INPUTS, MachineMonitorEntries.merge(monitorInputs))
        result.markActualParallel(actualParallels)
        return result
    }

    fun WorkableElectricMultiblockMachine.getMultipleRecipe(getRecipeSet: Collection<GTRecipe>, testBefore: (Any) -> Boolean, modifyRecipe: (GTRecipe) -> FastRecipeModify.ReduceResult, maxThread: Int, minDuration: Int, ctx: RecipeSearchContext? = null): GTRecipe? {
        if (!this.hasProxies()) return null
        val maxEUt = this.overclockVoltage
        if (maxEUt <= 0) return null
        val length = getRecipeSet.size
        if (length == 0) return null
        val mp = (this as ParallelMachine).maxParallel.toLong()
        val pa = LongArray(length)
        var i = 0
        var rp = mp * maxThread
        val q = ObjectArrayFIFOQueue<RecipeData>(length)
        val recipeList = ObjectArrayList<GTRecipe>(length)
        for (r in getRecipeSet) {
            val p = ctx?.getPoolParallel(r, mp * maxThread) ?: ParallelCalculate.getMaxParallel(this, r, mp * maxThread)
            if (p <= 0) continue
            recipeList.add(r)
            pa[i] = p minToLong (mp * maxThread / length)
            if (p > pa[i]) q.enqueue(RecipeData(i, p - pa[i]))
            rp -= pa[i++]
        }
        if (recipeList.isEmpty) return null
        while (rp > 0 && !q.isEmpty) {
            val d = q.dequeue()
            val g = rp / (q.size() + 1)
            if (g > 0) {
                val give = d.remainingWant minToLong g
                pa[d.index] += give
                rp -= give
                val nr = d.remainingWant - give
                if (nr > 0) q.enqueue(RecipeData(d.index, nr))
            } else {
                break
            }
        }
        i = 0
        if (!testBefore.invoke((mp * maxThread - rp) as Any)) return null
        val il = ContentList()
        val fl = ContentList()
        val captureMonitor = isMonitored()
        val monitorInputs = ListTag()
        var totalEu = .0
        var actualParallels = 0L
        for (recipe in recipeList) {
            val par = if (pa[i] > 1) pa[i] else 1
            var ok = false
            var c: GTRecipe? = null
            if (ctx != null) {
                val plan = ctx.allocate(recipe, par)
                if (plan != null) {
                    c = recipe.copy(this, plan.parallel, recipe.duration)
                    ctx.beginOwnMutation()
                    ok = try {
                        handleRecipeInput(this, c)
                    } finally {
                        ctx.endOwnMutation()
                    }
                    if (ok) ctx.deduct(recipe, c, plan) else ctx.markStale()
                }
            } else {
                c = recipe.copy(this, par, recipe.duration)
                ok = matchRecipeInput(this, c) && handleRecipeInput(this, c)
            }
            i++
            if (ok && c != null) {
                if (captureMonitor) MachineMonitorEntries.appendInputs(monitorInputs, c)
                actualParallels += IGTRecipe.of(c).realParallels
                val red = modifyRecipe.invoke(c)
                totalEu += c.getEU.toDouble() * c.duration * this.maintenance() * red.reduceEUt * red.reduceDuration
                il.addAll(c.getOutputContents(ItemRecipeCapability.CAP))
                fl.addAll(c.getOutputContents(FluidRecipeCapability.CAP))
            }
            if (totalEu / maxEUt > 20 * 500) break
        }
        if (il.isEmpty && fl.isEmpty) return null
        val d = totalEu / maxEUt
        val o = GTRecipeBuilder.ofRaw().duration(minDuration maxToInt d)
        o.tickInput[EURecipeCapability.CAP] = ContentList.getEUtList(if (d > minDuration) maxEUt else (maxEUt * d / minDuration))
        if (!il.isEmpty) o.output[ItemRecipeCapability.CAP] = il
        if (!fl.isEmpty) o.output[FluidRecipeCapability.CAP] = fl
        val result = o.buildRawRecipe().markInternallyAggregated()
        if (captureMonitor) result.data.put(MachineMonitorEntries.BATCH_INPUTS, MachineMonitorEntries.merge(monitorInputs))
        result.markActualParallel(actualParallels)
        return result
    }

    fun GTRecipe.matchEUt(machine: IEnergyMachine) = this.getEU <= machine.energyContainerList.energyStored

    fun Long.matchEUt(machine: IEnergyMachine) = this > 0 && this <= machine.energyContainerList.energyStored

    fun Long.handleEUt(machine: IEnergyMachine) {
        machine.energyContainerList.removeEnergy(this)
    }

    val GTRecipe.copy: GTRecipe get() = GTRecipe(
        this.recipeType, this.id,
        copyMapContents(this.inputs, null), copyMapContents(this.outputs, null),
        copyMapContents(this.tickInputs, null), copyMapContents(this.tickOutputs, null),
        this.inputChanceLogics, this.outputChanceLogics,
        this.tickInputChanceLogics, this.tickOutputChanceLogics,
        this.conditions, this.ingredientActions, this.data, this.duration, this.isFuel
    )

    fun GTRecipe.modify(holder: IRecipeLogicMachine, parallel: Long): GTRecipe {
        (this as IGTRecipe).realParallels = parallel
        this.inputs.contentModify(parallel)
        this.tickInputs.contentModify(parallel)
        this.tickOutputs.contentModify(parallel)
        val o = copyContentChances(holder, this, parallel)
        // o 中缺失的输出能力表示本批全未掷中；写回 null 会让下游按 List 读取时 NPE。
        this.outputs.clear()
        this.outputs.putAll(o)
        return this
    }

    fun GTRecipe.modifyNotTick(holder: IRecipeLogicMachine, parallel: Long): GTRecipe {
        this.inputs.contentModify(parallel)
        val o = copyContentChances(holder, this, parallel)
        this.outputs.clear()
        this.outputs.putAll(o)
        return this
    }

    fun GTRecipe.copy(holder: IRecipeLogicMachine, parallel: Long, reductionDuration: Double, reductionEUt: Double): GTRecipe {
        val modifier = IAdvancedContentModifier.preciseMultiplier(parallel)
        val modifierTick = multiplier(parallel.toDouble() * reductionEUt)
        val copy = GTRecipe(
            this.recipeType, this.id,
            copyMapContents(this.inputs, modifier), copyContentChances(holder, this, parallel),
            copyMapContents(this.tickInputs, modifierTick),
            copyMapContents(this.tickOutputs, modifierTick),
            this.inputChanceLogics, this.outputChanceLogics,
            this.tickInputChanceLogics, this.tickOutputChanceLogics,
            this.conditions, this.ingredientActions,
            this.data, 1.coerceAtLeast((this.duration * reductionDuration).toInt()), this.isFuel
        )
        (copy as IGTRecipe).realParallels = parallel
        return copy
    }

    fun GTRecipe.copy(holder: IRecipeLogicMachine, parallel: Long, duration: Int): GTRecipe {
        val modifier = IAdvancedContentModifier.preciseMultiplier(parallel)
        val copy = GTRecipe(
            this.recipeType, this.id,
            copyMapContents(this.inputs, modifier), copyContentChances(holder, this, parallel),
            copyMapContents(this.tickInputs, modifier), copyMapContents(this.tickOutputs, modifier),
            this.inputChanceLogics, this.outputChanceLogics,
            this.tickInputChanceLogics, this.tickOutputChanceLogics,
            this.conditions, this.ingredientActions,
            this.data, duration, this.isFuel
        )
        (copy as IGTRecipe).realParallels = parallel
        return copy
    }

    private fun copyMapContents(contents: MutableMap<RecipeCapability<*>, MutableList<Content>>, modifier: ContentModifier?): MutableMap<RecipeCapability<*>, MutableList<Content>> {
        val map = Reference2ObjectOpenHashMap<RecipeCapability<*>, MutableList<Content>>(contents.size)
        contents.entries.forEach { (c, l) ->
            val cl = ContentList()
            l.forEach { cl.add(it.copy(c, modifier)) }
            if (!cl.isEmpty) map[c] = cl
        }
        return map
    }

    private fun GTRecipe.markInternallyAggregated(): GTRecipe = apply {
        (this as IGTRecipe).isBatchProcessed = true
    }

    fun GTRecipe.markActualParallel(actual: Long): GTRecipe = apply {
        this.data = this.data.copy()
        this.data.putLong(org.gtlcore.gtlcore.common.machine.trait.MultipleRecipesLogic.ACTUAL_PARALLELS_KEY, actual)
    }

    private fun copyContentChances(holder: IRecipeLogicMachine, recipe: GTRecipe, parallel: Long): MutableMap<RecipeCapability<*>, MutableList<Content>> {
        val mdf = IAdvancedContentModifier.preciseMultiplier(parallel)
        val rc = Reference2ObjectOpenHashMap<RecipeCapability<*>, MutableList<Content>>(recipe.outputs.size)
        for ((cap, list) in recipe.outputs) {
            val cl = rc.computeIfAbsent(cap) { ObjectArrayList() }
            for (cont in list) {
                if (cont.chance >= cont.maxChance) {
                    cl.add(cont.copy(cap, mdf))
                } else {
                    val chance = LongChanceLogic.getChance(cont, recipe.recipeType.chanceFunction, recipe.euTier, holder.chanceTier)
                    rollChange(holder.recipeLogic.getChanceCaches()[cap], cap, parallel, cont, cont.maxChance, chance)?.let { rolled ->
                        cl.add(ContentList.MaxChanceContent(rolled.content))
                    }
                }
            }
            if (cl.isEmpty()) rc.remove(cap)
        }
        return rc
    }

    private fun rollChange(cache: Object2IntMap<*>?, cap: RecipeCapability<*>, times: Long, content: Content, max: Int, chance: Int): Content? {
        val remainder = times % max
        var re = (times / max) * chance + (remainder * chance) / max

        var new = ((remainder * chance) % max).toInt()
        val cached = LongChanceLogic.getCachedChance(content, cache)
        val sum = new + cached
        if (sum >= max) {
            val bonus = sum / max
            re += bonus
            new -= bonus * max
        }
        LongChanceLogic.updateCachedChance(content.content, cache, new / 2 + cached)
        if (re <= 0) return null
        return content.copy(cap, IAdvancedContentModifier.preciseMultiplier(re))
    }

    private fun MutableMap<RecipeCapability<*>, MutableList<Content>>.contentModify(parallel: Long) {
        if (parallel == 1L) return
        this.entries.forEach { (cap, list) ->
            if (!list.isEmpty()) list.forEach { if (it.chance > 0) it.modify(cap, parallel) }
        }
    }

    fun GTRecipe.setEU(eu: Long) = this.tickInputs.put(EURecipeCapability.CAP, ContentList.getEUtList(eu))

    val GTRecipe.getEU: Long get() = (if (!tickInputs.isEmpty()) tickInputs[EURecipeCapability.CAP]!![0].content else tickOutputs[EURecipeCapability.CAP]!![0].content ?: 0) as Long

    val GTRecipe.euTier: Int get() = (this as IGTRecipe).euTier

    val GTRecipe.longParallel: Long get() = (this as IGTRecipe).realParallels

    fun Content.modify(cap: RecipeCapability<*>, modifier: ContentModifier) {
        when (cap) {
            ItemRecipeCapability.CAP -> (content as? LongIngredient)?.let { it.actualAmount = modifier.apply(it.actualAmount).toLong() }
            FluidRecipeCapability.CAP -> (content as FluidIngredient).let { it.amount = modifier.apply(it.amount).toLong() }
            EURecipeCapability.CAP -> (content as Long).let { content = modifier.apply(it).toLong() }
        }
    }

    fun Content.modify(cap: RecipeCapability<*>, modifier: Long) {
        when (cap) {
            ItemRecipeCapability.CAP -> (content as? LongIngredient)?.let { it.actualAmount = it.actualAmount safeMultiply modifier }
            FluidRecipeCapability.CAP -> (content as FluidIngredient).let { it.amount = it.amount safeMultiply modifier }
            EURecipeCapability.CAP -> (content as Long).let { content = it safeMultiply modifier }
        }
    }

    fun Content.plus(x: Number): Content {
        when (val o = content) {
            is LongIngredient -> o.actualAmount = o.actualAmount safePlus x.toLong()
            is FluidIngredient -> o.amount = o.amount safePlus x.toLong()
            is Long -> content = o safePlus x.toLong()
        }
        return this
    }

    fun Content.setAmount(x: Number): Content {
        return when (val o = content) {
            is LongIngredient -> {
                o.actualAmount = x.toLong()
                this
            }
            is FluidIngredient -> {
                o.amount = x.toLong()
                this
            }
            is Long -> {
                this.content = x.toLong()
                this
            }
            else -> this
        }
    }

    fun Content.amount(cap: RecipeCapability<*>): Long = when (cap) {
        ItemRecipeCapability.CAP -> (content as Ingredient).amount
        FluidRecipeCapability.CAP -> (content as FluidIngredient).amount
        EURecipeCapability.CAP -> (content as Long)
        else -> 1L
    }

    fun <K> Content.test(k: K): Boolean {
        return (content as? Predicate<K>)?.test(k) == true
    }

    val Ingredient.amount: Long get() =
        when (this) {
            is LongIngredient -> this.actualAmount
            is SizedIngredient -> this.amount.toLong()
            else -> 1L
        }

    val FluidIngredient.stack: FluidStack get() {
        getStacks().forEach { if (it != null && !it.isEmpty) return it }
        return FluidStack.empty()
    }

    fun FluidIngredient.test(fluid: Fluid): Boolean {
        this.values.forEach { (it as? FluidIngredient.FluidValue)?.let { value -> return (value as FluidValueAccessor).fluid == fluid } }
        return false
    }

    fun FluidIngredient.test(key: TagKey<Fluid>): Boolean {
        this.values.forEach { (it as? FluidIngredient.TagValue)?.let { value -> return value.tag == key } }
        return false
    }

    fun FluidStack.create() = FluidIngredient(SingleStream.createSingle(FluidIngredient.FluidValue(this.fluid)), this.amount, this.tag)

    fun ItemStack.create(amount: Long = this.count.toLong()): LongIngredient = LongIngredient.create(Ingredient.fromValues(SingleStream.createSingle(Ingredient.ItemValue(this))), amount)

    @JvmRecord
    private data class RecipeData(val index: Int, val remainingWant: Long)
}
