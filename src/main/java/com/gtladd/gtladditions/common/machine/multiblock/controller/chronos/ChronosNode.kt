package com.gtladd.gtladditions.common.machine.multiblock.controller.chronos

import com.gregtechceu.gtceu.api.gui.GuiTextures
import com.gregtechceu.gtceu.api.machine.multiblock.part.MultiblockPartMachine

import com.lowdragmc.lowdraglib.gui.texture.GuiTextureGroup
import com.lowdragmc.lowdraglib.gui.texture.ResourceTexture
import com.lowdragmc.lowdraglib.gui.texture.TextTexture
import com.lowdragmc.lowdraglib.gui.widget.ButtonWidget
import com.lowdragmc.lowdraglib.gui.widget.ImageWidget
import com.lowdragmc.lowdraglib.gui.widget.LabelWidget
import com.lowdragmc.lowdraglib.gui.widget.SwitchWidget
import com.lowdragmc.lowdraglib.gui.widget.Widget
import com.lowdragmc.lowdraglib.gui.widget.WidgetGroup
import com.lowdragmc.lowdraglib.side.fluid.FluidStack
import com.lowdragmc.lowdraglib.side.fluid.IFluidTransfer

import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel

import com.gtladd.gtladditions.common.machine.multiblock.controller.TimeSpaceDistorterNew

interface NodeRole {

    fun stateNode(): NodeState

    companion object {
        fun matches(p: Any?, role: Int): Boolean = p is NodeRole && p.stateNode().role == role
    }
}

object NodeSignals {

    fun shift(m: TimeSpaceDistorterNew): Boolean {
        if (m.isFormed()) {
            for (p in m.getParts()) if (NodeRole.matches(p, 2)) return true
        }
        return false
    }

    fun handles(m: TimeSpaceDistorterNew, ch: Int): Boolean {
        if (m.isFormed()) {
            for (p in m.getParts()) if (NodeRole.matches(p, 3 + ch)) return true
        }
        return false
    }

    fun wired(m: TimeSpaceDistorterNew): Boolean = shift(m) && handles(m, 0) && handles(m, 1) && handles(m, 2)

    fun publish(m: TimeSpaceDistorterNew) {
        val world = m.getLevel()
        if (m.isFormed() && wired(m) && world is ServerLevel) {
            val v = Survey.get(m)
            val spec = v.spectrum
            if (spec.due == 0L && Chord.complete(spec.r) == 7) {
                spec.configure(world.getGameTime())
                m.markDirty()
            }
            // drained() 的连续空仓计时需要每 tick 轮询，脉冲边沿本身不够。
            if (spec.expired(world.getGameTime())) v.drained(m, world.getGameTime())
        }
    }
}

class NodeState(private val part: MultiblockPartMachine) {

    private val edge = Pulse()
    private val meter = Meter()
    var role = 0
    var mode = 0
    var output = 0
    private var hintKey = ""

    private fun text(key: String, vararg args: Any): String = Component.translatable(key, *args).getString()

    fun host(): TimeSpaceDistorterNew? {
        if (part.getLevel() != null && part.isFormed()) {
            for (c in part.getControllers()) if (c is TimeSpaceDistorterNew) return c
        }
        return null
    }

    fun save(n: CompoundTag) {
        n.putInt("ChronosRole", role)
        n.putInt("ChronosDose", mode)
    }

    fun load(n: CompoundTag) {
        role = n.getInt("ChronosRole").coerceIn(0, 5)
        if (role == 1) role = 0
        mode = n.getInt("ChronosDose").coerceIn(0, 2)
    }

    fun reset() {
        edge.clear()
        meter.clear()
        send(0)
    }

    fun send(value: Int) {
        if (output != value) {
            output = value
            val level = part.getLevel()
            if (level != null && !level.isClientSide) part.updateSignal()
        }
    }

    private fun taken(m: TimeSpaceDistorterNew, requested: Int): Boolean = when (requested) {
        2 -> NodeSignals.shift(m)
        3, 4, 5 -> NodeSignals.handles(m, requested - 3)
        else -> false
    }

    private fun choose(id: Int) {
        val m = host()
        if (m == null || !m.isFormed()) return
        hintKey = ""
        if (id == 1) return
        if (id == role) return
        if (id == 6 && role < 3) {
            hintKey = "gui.gtladditions.chronos.node.hint.dose_needs_meter"
            return
        }
        if (taken(m, id)) {
            hintKey = "gui.gtladditions.chronos.node.hint.taken"
            return
        }
        if (m.getRecipeLogic().isActive() || Survey.get(m).active()) {
            hintKey = "gui.gtladditions.chronos.node.hint.busy"
            return
        }
        reset()
        if (id == 6) mode = (mode + 1) % 3 else role = id
        part.markDirty()
        part.updateSignal()
        NodeSignals.publish(m)
    }

    fun ui(): Widget {
        val g = WidgetGroup(0, 0, 176, 144)
        g.setBackground(GuiTextures.BACKGROUND)
        g.addWidget(
            LabelWidget(9, 10, text("gui.gtladditions.chronos.node.title"))
                .setTextColor(0xff24242c.toInt()).setDropShadow(false)
        )
        g.addWidget(ImageWidget(55, 5, 114, 19, GuiTextures.DISPLAY))
        g.addWidget(
            LabelWidget(62, 10) { "§b" + text(ROLE_KEYS[role]) }.setDropShadow(false)
        )
        g.addWidget(
            LabelWidget(117, 10) { "§c" + text("gui.gtladditions.chronos.node.output", output) }
                .setDropShadow(false)
        )
        for (i in 0 until 5) {
            val id = intArrayOf(2, 3, 4, 5, 0)[i]
            val x = 7 + 82 * (i % 2)
            val y = 28 + 21 * (i / 2)
            g.addWidget(
                ButtonWidget(x + 14, y, 66, 19, key(text(ROLE_KEYS[id]))) { c ->
                    if (!c.isRemote) choose(id)
                }
            )
            g.addWidget(
                SwitchWidget(x, y + 3, 13, 13) { c, value ->
                    if (!c.isRemote) choose(id)
                }.setTexture(GuiTextures.SLOT, ResourceTexture("gtladditions:textures/gui/green_lamp.png"))
                    .setSupplier { role == id }
            )
        }
        g.addWidget(
            LabelWidget(9, 100, text("gui.gtladditions.chronos.node.dose"))
                .setTextColor(0xff24242c.toInt()).setDropShadow(false)
        )
        g.addWidget(
            ButtonWidget(55, 94, 114, 20, GuiTextures.BUTTON) { c ->
                if (!c.isRemote) choose(6)
            }
        )
        g.addWidget(
            LabelWidget(65, 100) {
                if (role < 3) text("gui.gtladditions.chronos.node.dose_needs_meter") else text(DOSE_KEYS[mode])
            }.setTextColor(0xff24242c.toInt()).setDropShadow(false)
        )
        g.addWidget(
            LabelWidget(13, 124) {
                if (hintKey.isNotEmpty()) {
                    "§4" + text(hintKey)
                } else if (role == 2) {
                    text("gui.gtladditions.chronos.node.hint.pulse")
                } else if (role >= 3) {
                    text("gui.gtladditions.chronos.node.hint.meter")
                } else {
                    text("gui.gtladditions.chronos.node.hint.unassigned")
                }
            }.setTextColor(0xff15151d.toInt()).setDropShadow(false)
        )
        return g
    }

    fun poll() {
        if (role == 0) return
        val m = host()
        val level = part.getLevel()
        if (m == null || !m.isFormed() || level !is ServerLevel) {
            reset()
            return
        }
        val w = level
        if (role == 2) {
            Survey.current(m)
            NodeSignals.publish(m)
            val d = part.getFrontFacing()
            if (edge.rising(w.hasSignal(part.getPos().relative(d), d))) Survey.current(m).pulse(m, w)
            return
        }
        val channel = role - 3
        if (m.getRecipeLogic().isWorkingEnabled()) {
            val v = Survey.current(m)
            val bit = 1 shl channel
            if (v.spectrum.expired(w.getGameTime()) && NodeSignals.wired(m)) {
                meter.clear()
                send(14)
                return
            }
            if (v.scanning()) {
                val q = if (v.active() && v.channel == channel) Resonance.decode(v.signal) else 0
                send(meter.tick(Meter.encode(q), -1L))
                return
            }
            val data = v.spectrum
            if ((v.mask and bit) != 0 && data.r.score(channel) == 100) {
                val stock = Survey.inspect(m, bit).amount(channel)
                var q = Meter.dose(stock, data.r.last[channel], mode)
                if (data.expired(w.getGameTime()) && Survey.allEmpty(m, v.mask)) q = 0
                send(meter.tick(Meter.encode(q), stock))
                return
            }
        }
        send(meter.tick(0, 0L))
    }

    private fun export(limit: Long, match: FluidStack?, simulate: Boolean): FluidStack {
        val m = host()
        val level = part.getLevel()
        if (role >= 3 && m != null && level is ServerLevel &&
            Survey.get(m).spectrum.expired(level.getGameTime()) && NodeSignals.wired(m)
        ) {
            val d = part.getFrontFacing()
            val at = part.getPos().relative(
                when (d) {
                    Direction.SOUTH -> Direction.EAST
                    Direction.EAST -> Direction.NORTH
                    Direction.NORTH -> Direction.WEST
                    else -> Direction.SOUTH
                }
            )
            return Survey.recover(m, role - 3, at, limit, match, simulate)
        }
        return FluidStack.empty()
    }

    val outlet: IFluidTransfer = object : IFluidTransfer {
        override fun getTanks(): Int = 1

        override fun getFluidInTank(i: Int): FluidStack = if (i == 0) export(1000L, null, true) else FluidStack.empty()

        override fun getTankCapacity(i: Int): Long = 1000L

        override fun isFluidValid(i: Int, f: FluidStack): Boolean = false

        override fun setFluidInTank(i: Int, f: FluidStack) {}

        override fun supportsFill(i: Int): Boolean = false

        override fun supportsDrain(i: Int): Boolean = i == 0

        override fun fill(i: Int, f: FluidStack, simulate: Boolean, notify: Boolean): Long = 0L

        override fun drain(i: Int, f: FluidStack, simulate: Boolean, notify: Boolean): FluidStack = if (i == 0 && !f.isEmpty()) export(minOf(1000L, f.getAmount()), f, simulate) else FluidStack.empty()

        override fun createSnapshot(): Any = getFluidInTank(0)

        override fun restoreFromSnapshot(o: Any?) {}
    }

    companion object {
        private val ROLE_KEYS = arrayOf(
            "gui.gtladditions.chronos.node.role.0",
            "gui.gtladditions.chronos.node.role.1",
            "gui.gtladditions.chronos.node.role.2",
            "gui.gtladditions.chronos.node.role.3",
            "gui.gtladditions.chronos.node.role.4",
            "gui.gtladditions.chronos.node.role.5"
        )
        private val DOSE_KEYS = arrayOf(
            "gui.gtladditions.chronos.node.dose.0",
            "gui.gtladditions.chronos.node.dose.1",
            "gui.gtladditions.chronos.node.dose.2"
        )

        private fun key(text: String): GuiTextureGroup = GuiTextureGroup(GuiTextures.BUTTON, TextTexture(text, 0xff202027.toInt()).setDropShadow(false))
    }
}
