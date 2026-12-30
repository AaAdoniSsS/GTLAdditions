package com.gtladd.gtladditions.common.machine.multiblock.controller.chronos

import com.gregtechceu.gtceu.api.gui.GuiTextures
import com.gregtechceu.gtceu.api.gui.fancy.FancyMachineUIWidget
import com.gregtechceu.gtceu.api.gui.fancy.IFancyUIProvider

import com.lowdragmc.lowdraglib.gui.texture.GuiTextureGroup
import com.lowdragmc.lowdraglib.gui.texture.IGuiTexture
import com.lowdragmc.lowdraglib.gui.texture.ItemStackTexture
import com.lowdragmc.lowdraglib.gui.texture.ResourceTexture
import com.lowdragmc.lowdraglib.gui.texture.TextTexture
import com.lowdragmc.lowdraglib.gui.widget.ButtonWidget
import com.lowdragmc.lowdraglib.gui.widget.Widget
import com.lowdragmc.lowdraglib.gui.widget.WidgetGroup

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.api.distmarker.OnlyIn

import com.gtladd.gtladditions.common.machine.GTLAddMachines
import com.gtladd.gtladditions.common.machine.multiblock.controller.TimeSpaceDistorterNew

private fun tr(key: String, vararg args: Any): String = Component.translatable(key, *args).getString()

class SpectrumPage(private val m: TimeSpaceDistorterNew) : IFancyUIProvider {

    override fun getTitle(): Component = Component.translatable("gui.gtladditions.chronos.page.title")

    override fun getTabIcon(): IGuiTexture = ItemStackTexture(GTLAddMachines.VIENTIANE_TRANSCEIPTION_NODE.asStack())

    override fun hasPlayerInventory(): Boolean = false

    override fun createMainPage(ui: FancyMachineUIWidget): Widget {
        val group = WidgetGroup(0, 0, 198, 172)
        group.addWidget(Plot(m))
        for (i in 0 until 6) {
            val action = i
            group.addWidget(
                ButtonWidget(
                    3 + 65 * (i % 3),
                    if (i < 3) 14 else 151,
                    62,
                    16,
                    GuiTextureGroup(
                        GuiTextures.BUTTON,
                        TextTexture(tr("gui.gtladditions.chronos.button.$i"), 0xff202027.toInt())
                            .setDropShadow(false)
                    )
                ) { click ->
                    if (!click.isRemote) Survey.current(m).switchTo(m, action)
                }
            )
        }
        return group
    }

    class Plot(private val m: TimeSpaceDistorterNew) : Widget(0, 0, 198, 172) {

        private var state = IntArray(SurveyFrame.SIZE)
        private var sent = false
        private var ready = false

        private fun refresh() {
            val v = Survey.current(m)
            val r = v.spectrum.r
            for (i in 0 until 3) {
                state[i] = r.last[i]
                state[3 + i] = r.score(i)
                state[6 + i] = r.dose(i)
                for (k in 0 until 4) state[19 + i * 4 + k] = if (k < r.stage[i]) r.part(i, k) else 0
            }
            state[10] = minOf(Int.MAX_VALUE.toLong(), v.gate.amount).toInt()
            state[11] = if (NodeSignals.shift(m)) 1 else 0
            state[12] = if (v.active()) 3 else v.mode
            state[13] = if (m.isExtremeModeActive()) 1 else 0
            state[14] = v.error
            state[15] = v.signal
            state[9] = if (NodeSignals.handles(m, v.channel)) 2 else 0
            if (state[9] == 2 && v.signal > 0) state[15] = Meter.encode(Resonance.decode(v.signal))
            state[16] = Integer.bitCount(Chord.complete(r))
            state[17] = v.mask
            state[18] = v.channel
        }

        override fun writeInitialData(b: FriendlyByteBuf) {
            super.writeInitialData(b)
            sent = false
        }

        override fun detectAndSendChanges() {
            super.detectAndSendChanges()
            val old = state.clone()
            refresh()
            if (!sent || !state.contentEquals(old)) {
                val snapshot = state.clone()
                writeUpdateInfo(48) { b ->
                    b.writeInt(SurveyFrame.TAG)
                    for (x in snapshot) b.writeInt(x)
                }
                sent = true
            }
        }

        override fun readUpdateInfo(id: Int, b: FriendlyByteBuf) {
            if (id != 48) {
                super.readUpdateInfo(id, b)
                return
            }
            if (b.readableBytes() < SurveyFrame.BYTES || b.getInt(b.readerIndex()) != SurveyFrame.TAG) return
            b.readInt()
            val next = IntArray(SurveyFrame.SIZE) { b.readInt() }
            if (SurveyFrame.valid(next)) {
                state = next
                ready = true
            }
        }

        @OnlyIn(Dist.CLIENT)
        override fun drawInBackground(g: GuiGraphics, mx: Int, my: Int, partial: Float) {
            val x = getPositionX()
            val y = getPositionY()
            GuiTextures.BACKGROUND.draw(g, mx, my, x.toFloat(), y.toFloat(), 198, 172)
            GuiTextures.DISPLAY.draw(g, mx, my, (x + 2).toFloat(), (y + 30).toFloat(), 194, 120)
            if (ready) {
                Draw.chart(g, x, y, state)
            } else {
                Draw.text(g, x + 99, y + 70, tr("gui.gtladditions.chronos.page.syncing"), 0xff94edff.toInt())
            }
        }
    }
}

@OnlyIn(Dist.CLIENT)
private object Draw {

    val lamp = ResourceTexture("gtladditions:textures/gui/green_lamp.png")
    val colors = intArrayOf(0xff68eaff.toInt(), 0xffffc360.toInt(), 0xffcb98ff.toInt())

    fun text(g: GuiGraphics, x: Int, y: Int, s: String, c: Int) {
        val f = Minecraft.getInstance().font
        g.drawString(f, s, x - f.width(s) / 2, y, c, false)
    }

    fun chart(g: GuiGraphics, x: Int, y: Int, a: IntArray) {
        val dim = 0xffa2bad3.toInt()
        val white = 0xffeef4ff.toInt()
        val mask = a[17]
        val sel = a[18]
        val prod = a[12] == 2
        val extreme = prod && a[13] == 1
        val step = a[sel + 3] / 25
        if (a[11] == 1) text(g, x + 23, y + 4, tr("gui.gtladditions.chronos.page.shift_node"), 0xff17575b.toInt())
        text(
            g,
            x + 99,
            y + 4,
            if (prod) {
                tr("gui.gtladditions.chronos.page.production_title", Integer.bitCount(mask))
            } else {
                tr("gui.gtladditions.chronos.page.scan_title", tr(Chord.nameKey(sel)), step)
            },
            0xff202027.toInt()
        )
        for (i in 0 until 3) {
            for (k in 0 until 4) {
                val xx = x + 16 + 65 * i + 10 * k
                GuiTextures.SLOT.draw(g, 0, 0, xx.toFloat(), (y + 31).toFloat(), 8, 8)
                if (k < a[3 + i] / 25) lamp.draw(g, 0, 0, (xx + 1).toFloat(), (y + 32).toFloat(), 6, 6)
            }
            if ((!prod && sel == i) || (prod && (mask and (1 shl i)) != 0)) {
                lamp.draw(g, 0, 0, (x + 7 + i * 65).toFloat(), (y + 18).toFloat(), 8, 8)
            }
        }
        for (h in 40..96 step 14) {
            g.fill(
                x + 6,
                y + h,
                x + 192,
                y + h + 1,
                if (h == 68) 0xff657678.toInt() else 0xff374446.toInt()
            )
        }
        for (j in 6..192 step 31) {
            g.fill(x + j, y + 40, x + j + 1, y + 97, 0xff374446.toInt())
        }
        val count = if (prod) maxOf(1, Integer.bitCount(mask)) else 1
        var slot = 0
        for (i in 0 until 3) {
            if (if (prod) (mask and (1 shl i)) == 0 else i != sel) continue
            val l = x + 6 + 186 * slot / count
            slot++
            val r = x + 6 + 186 * slot / count
            val offset = 19 + 4 * i
            if (a[3 + i] == 0) {
                text(g, (l + r) / 2, y + 55, tr("gui.gtladditions.chronos.page.waiting_base"), dim)
                continue
            }
            var prev = y + 68
            var ghost = prev
            for (j in 0..(r - l)) {
                val t = 2 * Math.PI * j / (r - l)
                var sum = 0.0
                var prior = 0.0
                for (k in 0 until a[3 + i] / 25) {
                    prior = sum
                    val v = a[offset + k]
                    sum += Math.signum(v.toDouble()) * Math.sqrt(Math.abs(v) / 10.0) * Math.sin((k + 1) * t)
                }
                val yy = y + 68 - Math.round(27 * Math.tanh(sum / 7.0)).toInt()
                val old = y + 68 - Math.round(27 * Math.tanh(prior / 7.0)).toInt()
                if (!prod && step > 1 && j % 4 < 2) {
                    g.fill(l + j, minOf(old, ghost), l + j + 1, maxOf(old, ghost) + 1, 0xff627294.toInt())
                }
                g.fill(l + j, minOf(yy, prev), l + j + 1, maxOf(yy, prev) + 1, colors[i])
                prev = yy
                ghost = old
            }
            if (prod) {
                text(g, (l + r) / 2, y + 103, tr(Chord.nameKey(i)), colors[i])
                text(g, (l + r) / 2, y + 117, a[i].toString() + " mB", white)
            }
        }
        if (!prod) {
            val labels = arrayOf(
                tr("gui.gtladditions.chronos.page.part.0"),
                tr("gui.gtladditions.chronos.page.part.1"),
                tr("gui.gtladditions.chronos.page.part.2"),
                tr("gui.gtladditions.chronos.page.part.3")
            )
            for (k in 0 until 4) {
                val cx = x + 25 + 49 * k
                val v = a[19 + 4 * sel + k]
                text(g, cx, y + 101, labels[k], if (k == step) white else dim)
                text(g, cx, y + 112, if (k >= step) "—" else (if (k > 0 && v > 0) "+" else "") + v, colors[sel])
            }
            text(
                g,
                x + 99,
                y + 125,
                if (step == 4) {
                    tr("gui.gtladditions.chronos.page.resonance", a[sel])
                } else if (a[12] == 3 && a[15] == 0) {
                    if (a[10] > 0) {
                        tr("gui.gtladditions.chronos.page.received_it", a[10], a[6 + sel])
                    } else {
                        tr("gui.gtladditions.chronos.page.signal_zero", tr(Chord.nameKey(sel)), a[6 + sel])
                    }
                } else {
                    tr("gui.gtladditions.chronos.page.signal", a[15], tr(Chord.nameKey(sel)), a[6 + sel])
                },
                white
            )
        }
        var msg: String = if (a[14] != 0) {
            tr("gui.gtladditions.chronos.error." + a[14])
        } else if (prod) {
            tr("gui.gtladditions.chronos.page.production_msg")
        } else if (step == 4) {
            tr("gui.gtladditions.chronos.page.parse_done")
        } else if (a[12] == 3 && a[15] == 0) {
            if (a[10] > 0) tr("gui.gtladditions.chronos.page.received") else tr("gui.gtladditions.chronos.page.waiting_next")
        } else if (a[12] == 3) {
            tr("gui.gtladditions.chronos.page.no_sender_supply")
        } else {
            tr("gui.gtladditions.chronos.page.no_sender_start")
        }
        if (a[11] == 1 && !prod && a[14] == 0 && a[12] != 3) {
            msg = if (a[16] == 3) {
                tr("gui.gtladditions.chronos.page.next_pulse_production")
            } else {
                tr("gui.gtladditions.chronos.page.next_pulse_scan")
            }
        }
        if (!prod && a[9] == 2 && step < 4 && a[14] == 0 && a[12] == 3) {
            msg = tr("gui.gtladditions.chronos.page.meter_scan")
        }
        if (extreme && a[14] == 0) {
            msg = tr("gui.gtladditions.chronos.page.extreme")
        }
        text(g, x + 99, y + 138, msg, if (extreme && a[14] == 0) 0xffffc360.toInt() else white)
    }
}
