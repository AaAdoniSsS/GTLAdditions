package com.gtladd.gtladditions.common.machine.hatch

import com.gregtechceu.gtceu.api.gui.GuiTextures
import com.gregtechceu.gtceu.api.gui.widget.ToggleButtonWidget
import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity
import com.gregtechceu.gtceu.api.machine.TickableSubscription
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiController
import com.gregtechceu.gtceu.api.machine.multiblock.part.MultiblockPartMachine
import com.gregtechceu.gtceu.data.lang.LangHandler
import com.gregtechceu.gtceu.utils.RedstoneUtil

import com.lowdragmc.lowdraglib.gui.widget.TextBoxWidget
import com.lowdragmc.lowdraglib.gui.widget.TextFieldWidget
import com.lowdragmc.lowdraglib.gui.widget.Widget
import com.lowdragmc.lowdraglib.gui.widget.WidgetGroup
import com.lowdragmc.lowdraglib.side.fluid.IFluidTransfer
import com.lowdragmc.lowdraglib.syncdata.annotation.DescSynced
import com.lowdragmc.lowdraglib.syncdata.annotation.Persisted
import com.lowdragmc.lowdraglib.syncdata.field.ManagedFieldHolder
import com.lowdragmc.lowdraglib.utils.LocalizationUtils
import com.lowdragmc.lowdraglib.utils.Position
import com.lowdragmc.lowdraglib.utils.Size

import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.util.Mth

import com.gtladd.gtladditions.common.machine.multiblock.controller.chronos.NodeRole
import com.gtladd.gtladditions.common.machine.multiblock.controller.chronos.NodeState

class VientianeTranscriptionNode(holder: IMachineBlockEntity) : MultiblockPartMachine(holder), NodeRole {

    @Persisted
    @DescSynced
    private var min = 48000

    @Persisted
    @DescSynced
    private var max = 105000

    @Persisted
    private var redStoneSignal = 0

    @Persisted
    private var isInverted = false

    @DescSynced
    var controlMachine: Boolean = false

    private var chronosNode: NodeState? = null
    private var chronosTicks: TickableSubscription? = null

    private fun nodeState(): NodeState = chronosNode ?: NodeState(this).also { chronosNode = it }

    override fun stateNode(): NodeState = nodeState()

    override fun onLoad() {
        super.onLoad()
        if (!isRemote && chronosTicks == null) chronosTicks = subscribeServerTick { nodeState().poll() }
    }

    override fun onUnload() {
        chronosTicks?.unsubscribe()
        chronosTicks = null
        nodeState().reset()
        super.onUnload()
    }

    override fun removedFromController(controller: IMultiController) {
        nodeState().reset()
        super.removedFromController(controller)
    }

    override fun saveCustomPersistedData(tag: CompoundTag, forDrop: Boolean) {
        super.saveCustomPersistedData(tag, forDrop)
        if (!forDrop) nodeState().save(tag)
    }

    override fun loadCustomPersistedData(tag: CompoundTag) {
        super.loadCustomPersistedData(tag)
        nodeState().load(tag)
    }

    override fun createUIWidget(): Widget {
        if (nodeState().host() != null) return nodeState().ui()
        if (!controlMachine) return super.createUIWidget()
        val group = WidgetGroup(Position.ORIGIN, Size(176, 112))
        group.addWidget(TextBoxWidget(8, 40, 85, listOf(LocalizationUtils.format("gui.gtladditions.min_temperature"))))
        group.addWidget(TextBoxWidget(8, 85, 85, listOf(LocalizationUtils.format("gui.gtladditions.max_temperature"))))
        group.addWidget(
            TextFieldWidget(
                110,
                35,
                45,
                18,
                { min.toString() },
                { min = Mth.clamp(it.toInt(), 48000, 105000) }
            ).setNumbersOnly(48000, 105000)
        )
        group.addWidget(
            TextFieldWidget(
                110,
                80,
                45,
                18,
                { max.toString() },
                { max = Mth.clamp(it.toInt(), 48000, 105000) }
            ).setNumbersOnly(48000, 105000)
        )
        group.addWidget(object : ToggleButtonWidget(
            8,
            8,
            20,
            20,
            GuiTextures.INVERT_REDSTONE_BUTTON,
            { this.isInverted },
            { isInverted = it }
        ) {
            override fun updateScreen() {
                super.updateScreen()
                setHoverTooltips(LangHandler.getMultiLang("gui.gtceu.vientiane_transcription_node.invert." + (if (isPressed) "enabled" else "disabled")).map { it.`kjs$self`() })
            }
        })
        return group
    }

    fun update(signal: Int) {
        val output = RedstoneUtil.computeRedstoneBetweenValues(signal.toLong(), max.toFloat(), min.toFloat(), isInverted)
        if (redStoneSignal != output) setRedStoneSignal(output)
    }

    fun setRedStoneSignal(signal: Int) {
        this.redStoneSignal = signal
        updateSignal()
    }

    override fun getOutputSignal(side: Direction?): Int {
        if (nodeState().host() != null) return if (side == frontFacing.opposite) nodeState().output else 0
        return if (side == frontFacing.opposite) redStoneSignal else 0
    }

    override fun canConnectRedstone(side: Direction): Boolean = if (nodeState().host() != null) side == frontFacing.opposite else false

    override fun getFluidTransferCap(side: Direction?, cover: Boolean): IFluidTransfer? {
        if (side == frontFacing && nodeState().host() != null) return nodeState().outlet
        return super.getFluidTransferCap(side, cover)
    }

    override fun getFieldHolder() = MANAGED_FIELD_HOLDER

    companion object {
        val MANAGED_FIELD_HOLDER = ManagedFieldHolder(VientianeTranscriptionNode::class.java, MultiblockPartMachine.MANAGED_FIELD_HOLDER)
    }
}
