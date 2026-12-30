package com.gtladd.gtladditions.common.machine.multiblock.controller

import org.gtlcore.gtlcore.api.machine.ISuspendableMachine
import org.gtlcore.gtlcore.api.machine.multiblock.ParallelMachine
import org.gtlcore.gtlcore.api.machine.trait.IRecipeCapabilityMachine
import org.gtlcore.gtlcore.api.machine.trait.IRecipeStatus
import org.gtlcore.gtlcore.api.recipe.IGTRecipe
import org.gtlcore.gtlcore.api.recipe.RecipeMultiplierTracker
import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper
import org.gtlcore.gtlcore.common.data.GTLMaterials.*
import org.gtlcore.gtlcore.common.data.GTLRecipeModifiers
import org.gtlcore.gtlcore.common.data.GTLRecipeTypes.DISTORT_RECIPES
import org.gtlcore.gtlcore.integration.monitor.IMonitorRecipeInputs

import com.gregtechceu.gtceu.api.capability.recipe.IO
import com.gregtechceu.gtceu.api.gui.GuiTextures
import com.gregtechceu.gtceu.api.gui.fancy.ConfiguratorPanel
import com.gregtechceu.gtceu.api.gui.fancy.IFancyConfiguratorButton
import com.gregtechceu.gtceu.api.gui.fancy.TabsWidget
import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity
import com.gregtechceu.gtceu.api.machine.TickableSubscription
import com.gregtechceu.gtceu.api.machine.fancyconfigurator.CombinedDirectionalFancyConfigurator
import com.gregtechceu.gtceu.api.machine.multiblock.WorkableElectricMultiblockMachine
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic
import com.gregtechceu.gtceu.api.recipe.GTRecipe
import com.gregtechceu.gtceu.api.recipe.GTRecipeType
import com.gregtechceu.gtceu.api.recipe.content.ContentModifier
import com.gregtechceu.gtceu.api.recipe.lookup.GTRecipeLookup

import com.lowdragmc.lowdraglib.syncdata.field.ManagedFieldHolder

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel

import com.gtladd.gtladditions.api.machine.feature.IEnergyMachine
import com.gtladd.gtladditions.api.machine.feature.IMultipleRecipeTypeMachine
import com.gtladd.gtladditions.api.machine.feature.IRecipeSearchProvider
import com.gtladd.gtladditions.api.machine.gui.MultiblockDisplayText
import com.gtladd.gtladditions.api.recipe.FastRecipeModify
import com.gtladd.gtladditions.api.recipe.OptimizedRecipeSearch
import com.gtladd.gtladditions.api.recipe.ledger.RecipeSearchContext
import com.gtladd.gtladditions.common.machine.multiblock.controller.chronos.Balance
import com.gtladd.gtladditions.common.machine.multiblock.controller.chronos.Chord
import com.gtladd.gtladditions.common.machine.multiblock.controller.chronos.ChronosRenderTracker
import com.gtladd.gtladditions.common.machine.multiblock.controller.chronos.NodeSignals
import com.gtladd.gtladditions.common.machine.multiblock.controller.chronos.SpectrumPage
import com.gtladd.gtladditions.common.machine.multiblock.controller.chronos.Survey
import com.gtladd.gtladditions.common.machine.multiblock.controller.chronos.SurveyHost
import com.gtladd.gtladditions.common.recipe.GTLAddRecipesTypes
import com.gtladd.gtladditions.common.recipe.GTLAddRecipesTypes.TimeSpaceDistorterType
import com.gtladd.gtladditions.utils.ComponentUtil.toComponent
import com.gtladd.gtladditions.utils.GTRecipeUtils.copy
import com.gtladd.gtladditions.utils.GTRecipeUtils.euTier
import com.gtladd.gtladditions.utils.GTRecipeUtils.getEU
import com.gtladd.gtladditions.utils.GTRecipeUtils.getOverclockRecipe
import com.gtladd.gtladditions.utils.GTRecipeUtils.handleEUt
import com.gtladd.gtladditions.utils.GTRecipeUtils.matchEUt
import com.gtladd.gtladditions.utils.GTRecipeUtils.modify
import com.gtladd.gtladditions.utils.GTRecipeUtils.monitorInputsOf
import com.gtladd.gtladditions.utils.GTRecipeUtils.withSearchContext
import com.gtladd.gtladditions.utils.MachineUtil.finishRecipeAndContinue
import com.gtladd.gtladditions.utils.MachineUtil.maintenance
import com.gtladd.gtladditions.utils.MathUtil.maxToLong
import com.gtladd.gtladditions.utils.MathUtil.pow
import it.unimi.dsi.fastutil.ints.IntArrayList

open class TimeSpaceDistorterNew(holder: IMachineBlockEntity) :
    WorkableElectricMultiblockMachine(holder),
    IMultipleRecipeTypeMachine,
    ParallelMachine,
    IRecipeSearchProvider,
    SurveyHost {

    private var searchCtx: RecipeSearchContext? = null
    private val chronosSurvey = Survey()
    private var chronosTickSub: TickableSubscription? = null

    override fun surveyState(): Survey = chronosSurvey

    override fun getSearchContext(): RecipeSearchContext? = searchCtx

    override fun setSearchContext(ctx: RecipeSearchContext?) {
        searchCtx = ctx
    }

    override fun createRecipeLogic(vararg args: Any): TimeSpaceDistorterRecipeLogic = TimeSpaceDistorterRecipeLogic(this)

    override fun getRecipeLogic(): TimeSpaceDistorterRecipeLogic = super.getRecipeLogic() as TimeSpaceDistorterRecipeLogic

    override fun getFieldHolder(): ManagedFieldHolder = MANAGED_FIELD_HOLDER

    override fun onStructureInvalid() {
        super.onStructureInvalid()
        searchCtx = null
    }

    override fun onLoad() {
        super.onLoad()
        if (level?.isClientSide == true) ChronosRenderTracker.track(this, true)
        if (!isRemote && chronosTickSub == null) chronosTickSub = subscribeServerTick { chronosTick() }
    }

    override fun onUnload() {
        ChronosRenderTracker.track(this, false)
        chronosSurvey.stop()
        chronosTickSub?.unsubscribe()
        chronosTickSub = null
        super.onUnload()
    }

    private fun chronosTick() {
        val w = level as? ServerLevel ?: return
        if (!isFormed) return
        val survey = Survey.current(this)
        if (NodeSignals.wired(this) && survey.spectrum.expired(w.gameTime)) {
            Survey.recall(this)
            holdForReroll(survey)
            return
        }
        if (isWorkingEnabled) survey.charge(this)
    }

    private fun holdForReroll(survey: Survey) {
        val logic = recipeLogic
        if (!survey.rerollPaused) {
            if (logic.isSuspend()) return
            survey.rerollPaused = true
            markDirty()
        }
        if (logic.isSuspend()) return
        if (logic.isWorking() || logic.isWaiting()) {
            val suspendable = this as ISuspendableMachine
            if (!suspendable.`gtlcore$isSuspendAfterFinish`()) {
                suspendable.`gtlcore$setSuspendAfterFinish`(true)
            }
        } else {
            logic.setWorkingEnabled(false)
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
    }

    override fun addDisplayText(textList: MutableList<Component>) {
        val builder = MultiblockDisplayText.builder(textList, isFormed())
            .setWorkingStatus(recipeLogic.isWorkingEnabled, recipeLogic.isActive)
            .addEnergyUsageLine(energyContainer)
            .addEnergyTierLine(tier)
            .addMachineModeLine(multiRecipeType)
            .addParallelsLine(maxParallel)
            .addWorkingStatusLine()
            .addProgressLine(recipeLogic.progressPercent)
            .addRecipeStatus(recipeLogic as IRecipeStatus)

        val w = level as? ServerLevel
        if (isFormed && w != null) {
            val v = Survey.current(this)
            val r = v.spectrum.r
            val solved = Chord.complete(r)
            val want = if (v.scanning()) 0 else v.mask and solved
            val supply = Survey.inspect(this, want)
            val lines = arrayOfNulls<Component>(5)
            val due = v.spectrum.due
            val seconds = ((due - w.gameTime + 19L) / 20L).coerceAtLeast(0L)
            var status = when {
                v.scanning() -> Component.translatable("gui.gtladditions.chronos.dashboard.scanning")
                due > 0L -> Component.translatable("gui.gtladditions.chronos.dashboard.production_remaining", seconds)
                else -> Component.translatable("gui.gtladditions.chronos.dashboard.production")
            }
            val credit = want != 0 && v.remaining > 0 && v.usesMask == v.mask
            if (NodeSignals.wired(this) && v.spectrum.expired(w.gameTime)) {
                status = Component.translatable("gui.gtladditions.chronos.dashboard.exchanging")
            }
            lines[0] = status
            lines[1] = Component.translatable("gui.gtladditions.chronos.dashboard.credit", v.remaining, Balance.MAX)
            for (i in 0 until 3) {
                val bit = 1 shl i
                val amount = if ((solved and bit) == 0) "" else "${r.last[i]} mB "
                val state = when {
                    (solved and bit) == 0 -> Component.translatable("gui.gtladditions.chronos.state.unmeasured")
                    (want and bit) == 0 -> Component.translatable("gui.gtladditions.chronos.state.not_merged")
                    credit -> Component.empty()
                    supply.ready(i, r.last[i]) -> Component.translatable("gui.gtladditions.chronos.state.ready")
                    else -> Component.translatable("gui.gtladditions.chronos.state.not_ready")
                }
                val color = if (i == 0) {
                    "§b"
                } else if (i == 1) {
                    "§6"
                } else {
                    "§d"
                }
                lines[i + 2] = Component.translatable(
                    "gui.gtladditions.chronos.dashboard.chord",
                    color,
                    Component.translatable(Chord.nameKey(i)),
                    amount,
                    state
                )
            }
            builder.addComponent(*lines.requireNoNulls())
        }
    }

    override fun attachSideTabs(sideTabs: TabsWidget) {
        sideTabs.setMainTab(this)
        CombinedDirectionalFancyConfigurator.of(self(), self())?.let { sideTabs.attachSubTab(it) }
        sideTabs.attachSubTab(SpectrumPage(this))
    }

    override val multiRecipeTypes: Array<GTRecipeType> = arrayOf(TimeSpaceDistorterType)

    override fun getMaxParallel(): Int = GTLRecipeModifiers.getHatchParallel(this)

    fun isExtremeModeActive(): Boolean {
        val survey = Survey.current(this)
        return survey.mask == 7 && survey.canGrantBonus(this)
    }

    fun getThreads(): Int = if (isExtremeModeActive()) 16 else 0

    override fun getTheoreticalParallel(): Long = getMaxParallel().toLong() * getThreads().coerceAtLeast(1)

    class TimeSpaceDistorterRecipeLogic(val tsdMachine: TimeSpaceDistorterNew) :
        RecipeLogic(tsdMachine),
        IRecipeStatus,
        IMonitorRecipeInputs {
        override fun monitorInputs(): ListTag = monitorInputsOf()

        private var eut = 0L
        private var pendingSurveyBonus = false
        val recipeList = IntArrayList()

        private fun exchanging(): Boolean {
            val world = tsdMachine.getLevel() as? ServerLevel ?: return false
            val survey = Survey.current(tsdMachine)
            return NodeSignals.wired(tsdMachine) && survey.spectrum.expired(world.getGameTime())
        }

        override fun findAndHandleRecipe() {
            if (Survey.current(tsdMachine).scanning() || exchanging()) return
            pendingSurveyBonus = false
            this.lastRecipe = null
            this.lastOriginRecipe = null
            this.recipeStatus = null
            this.recipeList.clear()
            tsdMachine.withSearchContext { ctx ->
                if (tsdMachine.isExtremeModeActive()) {
                    tsdMachine.getOverclockRecipe(::findAndModifyRecipe, maxThread = 16, minDuration = 1, ctx = ctx)?.let {
                        if (RecipeRunnerHelper.matchRecipeOutput(tsdMachine, it)) setupRecipe(it)
                    }
                } else {
                    findAndSetupSingle(ctx, reuseLast = false)
                }
            }
        }

        private fun checkConditionsOnly(recipe: GTRecipe): Boolean = !this.recipeList.contains(recipe.id.hashCode()) &&
            IGTRecipe.of(recipe).euTier <= tsdMachine.tier && recipe.checkConditions(this).isSuccess

        private fun findAndSetupSingle(ctx: RecipeSearchContext?, reuseLast: Boolean): Boolean {
            pendingSurveyBonus = false
            var recipe = (
                if (reuseLast) {
                    lastOriginRecipe
                } else if (ctx != null) {
                    findBoundRecipe()
                } else {
                    null
                }
                ) ?: return false
            var p = tsdMachine.maxParallel.toLong()
            if (ctx != null) {
                p = ctx.getMaxParallel(recipe, p)
                if (p < 1 && reuseLast) {
                    recipe = findBoundRecipe() ?: return false
                    p = ctx.getMaxParallel(recipe, tsdMachine.maxParallel.toLong())
                }
                if (p < 1) return false
            }
            val modified = this.modifyRecipe(recipe, p) ?: return false
            if (!matchChanceAware(modified)) {
                pendingSurveyBonus = false
                return false
            }
            lastOriginRecipe = recipe
            setupRecipe(modified)
            return true
        }

        private fun matchChanceAware(recipe: GTRecipe): Boolean {
            val check = recipe.copy
            check.inputs.values.forEach { contents ->
                contents.removeIf { content ->
                    content.chance > 0 && content.chance < content.maxChance &&
                        recipe.recipeType.chanceFunction.getBoostedChance(
                            content,
                            recipe.euTier,
                            tsdMachine.chanceTier
                        ) < content.maxChance
                }
            }
            val emptyCaps = check.inputs.entries.filter { it.value.isEmpty() }.map { it.key }
            emptyCaps.forEach { check.inputs.remove(it) }
            return RecipeRunnerHelper.matchRecipeInput(tsdMachine, check) &&
                RecipeRunnerHelper.matchRecipeOutput(tsdMachine, recipe)
        }

        private fun findBoundRecipe(): GTRecipe? = OptimizedRecipeSearch.find(tsdMachine, lookup.lookup, ::checkConditionsOnly)

        private fun findAndModifyRecipe(parallel: Long): GTRecipe? {
            val ctx = tsdMachine.getActiveSearchContext()
            val found = if (ctx != null) {
                OptimizedRecipeSearch.find(tsdMachine, lookup.lookup, ::checkConditionsOnly)
            } else {
                null
            }
            found?.let { recipe ->
                this.modifyRecipe(recipe, parallel)?.let {
                    this.recipeList.add(recipe.id.hashCode())
                    return it
                }
            }
            return null
        }

        override fun setupRecipe(recipe: GTRecipe) {
            val grantSurveyBonus = pendingSurveyBonus
            pendingSurveyBonus = false
            val ctx = tsdMachine.getActiveSearchContext()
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
                if (grantSurveyBonus) tsdMachine.surveyState().commitBonus(tsdMachine)
                ctx?.deductRecipe(recipe)
            }
        }

        override fun handleRecipeWorking() {
            if (!tsdMachine.isWorkingEnabled) {
                this.status = Status.IDLE
                return
            }
            checkNotNull(lastRecipe)
            if (eut.matchEUt(tsdMachine as IEnergyMachine)) {
                this.status = Status.WORKING
                eut.handleEUt(tsdMachine)
                ++this.progress
            } else {
                this.setWaiting(null)
            }
            if (this.status == Status.WAITING) this.doDamping()
        }

        override fun onRecipeFinish() {
            if (finishRecipeAndContinue(afterOutput = { recipeList.clear() }) {
                    pendingSurveyBonus = false
                    if (exchanging()) return@finishRecipeAndContinue false
                    var continued = false
                    tsdMachine.withSearchContext { ctx ->
                        if (tsdMachine.isExtremeModeActive()) {
                            tsdMachine.getOverclockRecipe(::findAndModifyRecipe, maxThread = 16, minDuration = 1, ctx = ctx)?.let {
                                if (RecipeRunnerHelper.matchRecipeOutput(tsdMachine, it)) {
                                    setupRecipe(it)
                                    continued = true
                                }
                            }
                        } else {
                            continued = findAndSetupSingle(ctx, reuseLast = lastOriginRecipe != null)
                        }
                    }
                    continued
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
            val survey = Survey.get(tsdMachine)
            tag.putInt("ChronosUses", survey.remaining)
            tag.putInt("ChronosUsesMask", survey.usesMask)
            tag.putInt("ChronosEpoch", survey.epoch)
            tag.putInt("ChronosChordMask", survey.mask)
            tag.putInt("ChronosChannel", survey.channel)
            tag.putBoolean("ChronosRerollPaused", survey.rerollPaused)
            tag.put("ChronosSpectrum", survey.spectrum.save(CompoundTag()))
        }

        override fun loadCustomPersistedData(tag: CompoundTag) {
            super.loadCustomPersistedData(tag)
            this.eut = tag.getLong("eut")
            val survey = Survey.get(tsdMachine)
            val hasHostSpectrum = tag.contains("ChronosSpectrum")
            if (hasHostSpectrum) survey.spectrum.load(tag.getCompound("ChronosSpectrum"))
            survey.epoch = tag.getInt("ChronosEpoch")
            val loadedMask = tag.getInt("ChronosChordMask") and 7
            survey.remaining = tag.getInt("ChronosUses").coerceIn(0, Balance.MAX)
            survey.usesMask = if (tag.contains("ChronosUsesMask")) {
                tag.getInt("ChronosUsesMask") and 7
            } else {
                loadedMask
            }
            if (hasHostSpectrum) {
                survey.mask = loadedMask
                survey.mode = if (loadedMask == 0) 1 else 2
                survey.channel = tag.getInt("ChronosChannel").coerceIn(0, 2)
            } else {
                survey.mask = 0
                survey.mode = 1
                survey.channel = 0
                survey.epoch = survey.spectrum.epoch
            }
            survey.rerollPaused = tag.getBoolean("ChronosRerollPaused")
        }

        private fun modifyRecipe(recipe: GTRecipe, parallel: Long): GTRecipe? {
            if (!RecipeRunnerHelper.matchRecipeInput(tsdMachine, recipe)) return null
            val parallels = when (recipe.recipeType) {
                DISTORT_RECIPES -> parallel / (recipe.data.getInt("ebf_temp") maxToLong 1L).pow(0.8)
                else -> parallel
            }
            val reduction = FastRecipeModify.ReduceResult(.1, tsdMachine.maintenance())
            RecipeMultiplierTracker.captureReduction(
                tsdMachine,
                recipe,
                reduction.reduceEUt,
                1.0
            )
            val surveyBonus = tsdMachine.surveyState().canGrantBonus(tsdMachine)
            val ocResult = if (surveyBonus && tsdMachine.surveyState().mask == 7) {
                FastRecipeModify.getPerfectOverclock()
            } else {
                FastRecipeModify.OverClockFactor(.5, 6.0)
            }
            FastRecipeModify.modify(
                tsdMachine,
                recipe,
                parallels,
                ocResult = ocResult
            ) { reduction }?.let { recipe ->
                val multiplier = when {
                    !surveyBonus -> 1.0
                    else -> when (Chord.tier(tsdMachine.surveyState().mask)) {
                        1 -> 1.0
                        2 -> 1.5
                        3 -> 3.0
                        else -> 0.0
                    }
                }
                if (multiplier > 1.0) {
                    val mdf = ContentModifier.multiplier(multiplier)
                    recipe.outputs?.forEach { (c, list) -> list?.forEach { content -> content?.modify(c, mdf) } }
                }
                pendingSurveyBonus = surveyBonus
                if (surveyBonus) return applySurveyBonus(recipe)
                return recipe
            }
            return null
        }

        private fun applySurveyBonus(recipe: GTRecipe): GTRecipe {
            if (!Chord.guaranteed(tsdMachine.surveyState().mask)) return recipe
            // 奇迹结晶在 RecipesModify 中已保留原始概率，增幅也不能把它拉满。
            if (recipe.id.path == "make_miracle_crystal") return recipe
            val adjusted = recipe.copy
            val source = recipe as IGTRecipe
            val target = adjusted as IGTRecipe
            target.setRealParallels(source.getRealParallels())
            target.setTheoreticalParallels(source.getTheoreticalParallels())
            target.setBatchSize(source.getBatchSize())
            target.setBatchProcessed(source.isBatchProcessed())
            target.setSubTickParallelized(source.isSubTickParallelized())
            adjusted.outputs?.values?.forEach { list ->
                list?.forEach { entry ->
                    if (entry != null && entry.maxChance > 0 && entry.chance > 0 && entry.chance < entry.maxChance) {
                        entry.chance = entry.maxChance
                        entry.tierChanceBoost = 0
                    }
                }
            }
            return adjusted
        }
    }

    companion object {
        protected val MANAGED_FIELD_HOLDER: ManagedFieldHolder = ManagedFieldHolder(
            TimeSpaceDistorterNew::class.java,
            WorkableElectricMultiblockMachine.MANAGED_FIELD_HOLDER
        )
        private val lookup: GTRecipeLookup by lazy { GTLAddRecipesTypes.TIME_SPACE_DISTORTER.lookup }
    }
}
