package com.gtladd.gtladditions.api.machine.gui

import org.gtlcore.gtlcore.api.gui.ExtendLabelWidget

import com.gregtechceu.gtceu.api.gui.fancy.IFancyConfigurator
import com.gregtechceu.gtceu.api.gui.widget.IntInputWidget
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine

import com.lowdragmc.lowdraglib.gui.texture.GuiTextureGroup
import com.lowdragmc.lowdraglib.gui.texture.IGuiTexture
import com.lowdragmc.lowdraglib.gui.texture.ResourceTexture
import com.lowdragmc.lowdraglib.gui.widget.ButtonWidget
import com.lowdragmc.lowdraglib.gui.widget.Widget
import com.lowdragmc.lowdraglib.gui.widget.WidgetGroup

import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.chat.Component

import com.gtladd.gtladditions.api.machine.IGTLAddMachine
import com.gtladd.gtladditions.config.GTLAddMachineMode
import com.gtladd.gtladditions.utils.ComponentUtil.toComponent
import com.hepdd.gtmthings.GTMThings

class GTLAddMultiRecipeMachineConfigurator(private val machine: IGTLAddMachine) : IFancyConfigurator {
    override fun getTitle() = "gtceu.machine.multi_recipe.mode.configurator".toComponent

    override fun getIcon() = ResourceTexture(GTMThings.id("textures/item/opv_4a_wireless_energy_receive_cover.png"))

    override fun createConfigurator(): Widget {
        if (!machine.useModes()) {
            return WidgetGroup(0, 0, 100, 20)
                .addWidget(
                    IntInputWidget(
                        { machine.limitedDuration },
                        { machine.limitedDuration = it }
                    ).setMin(5).setMax(200)
                )
        }
        return ModeConfigurator(0, 0, 100, 60)
    }

    private fun modeTexture(mode: GTLAddMachineMode): IGuiTexture = GuiTextureGroup(
        when (mode) {
            GTLAddMachineMode.EQUALLY_DIVIDED_MODE -> DividedMode
            GTLAddMachineMode.EXTREME_MODE -> ExtremeMode
            GTLAddMachineMode.CONCURRENT_MODE -> ConcurrentMode
        }
    )

    private fun modeName(mode: GTLAddMachineMode): Component {
        val index = when (mode) {
            GTLAddMachineMode.EQUALLY_DIVIDED_MODE -> 0
            GTLAddMachineMode.EXTREME_MODE -> 1
            GTLAddMachineMode.CONCURRENT_MODE -> 3
        }
        return Component.translatable("gtceu.machine.multiple_recipe.gui.$index")
    }

    private fun nextMode(mode: GTLAddMachineMode): GTLAddMachineMode {
        val modes = GTLAddMachineMode.entries
        return modes[(mode.ordinal + 1) % modes.size]
    }

    inner class ModeConfigurator(x: Int, y: Int, width: Int, height: Int) : WidgetGroup(x, y, width, height) {
        private val label = ExtendLabelWidget(28, 40, modeName(machine.addMode))
        private val button = ButtonWidget(4, 35, 20, 20, modeTexture(machine.addMode)) {
            machine.addMode = nextMode(machine.addMode)
            (machine as? IRecipeLogicMachine)?.recipeLogic?.updateTickSubscription()
            refresh()
        }

        init {
            addWidget(ExtendLabelWidget(4, 0, "gtceu.machine.limit_duration_configurator".toComponent))
            addWidget(
                IntInputWidget(
                    4,
                    12,
                    90,
                    20,
                    { machine.limitedDuration },
                    { machine.limitedDuration = it }
                ).setMin(5).setMax(200)
            )
            addWidget(button)
            addWidget(label)
        }

        private fun refresh() {
            button.setButtonTexture(modeTexture(machine.addMode))
            label.setComponent(modeName(machine.addMode))
        }

        override fun writeInitialData(buffer: FriendlyByteBuf) {
            buffer.writeVarInt(machine.addMode.ordinal)
        }

        override fun readInitialData(buffer: FriendlyByteBuf) {
            GTLAddMachineMode.entries.getOrNull(buffer.readVarInt())?.let {
                machine.addMode = it
                refresh()
            }
        }

        override fun detectAndSendChanges() {
            this.writeUpdateInfo(0) { it.writeVarInt(machine.addMode.ordinal) }
        }

        override fun readUpdateInfo(id: Int, buffer: FriendlyByteBuf) {
            if (id == 0) {
                GTLAddMachineMode.entries.getOrNull(buffer.readVarInt())?.let {
                    machine.addMode = it
                    refresh()
                }
            }
        }
    }

    companion object {
        val DividedMode = ResourceTexture("gtladditions:textures/gui/equally_divided.png")
        val ExtremeMode = ResourceTexture("gtladditions:textures/gui/extreme.png")
        val ConcurrentMode = ResourceTexture("gtladditions:textures/gui/concurrent.png")
    }
}
