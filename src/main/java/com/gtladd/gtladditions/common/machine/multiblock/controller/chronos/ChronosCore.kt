package com.gtladd.gtladditions.common.machine.multiblock.controller.chronos

import org.gtlcore.gtlcore.common.data.GTLMaterials
import org.gtlcore.gtlcore.common.machine.multiblock.part.HugeFluidHatchPartMachine

import com.gregtechceu.gtceu.api.GTValues
import com.gregtechceu.gtceu.api.capability.recipe.IO
import com.gregtechceu.gtceu.api.machine.TickableSubscription

import com.lowdragmc.lowdraglib.side.fluid.FluidStack

import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel

import com.gtladd.gtladditions.common.machine.multiblock.controller.TimeSpaceDistorterNew

import java.util.Collections
import java.util.Random
import java.util.WeakHashMap

object Balance {

    const val GAIN = 20
    const val MAX = 1000
}

object Chord {

    fun complete(r: Resonance): Int {
        var mask = 0
        for (i in 0 until 3) {
            if (r.score(i) == 100) mask = mask or (1 shl i)
        }
        return mask
    }

    fun tier(mask: Int): Int = 1 + Integer.bitCount(mask and 6)

    fun guaranteed(mask: Int): Boolean = (mask and 1) != 0

    fun ready(amount: Long, target: Int): Boolean = Resonance.valid(target.toLong()) && amount == target.toLong()

    fun nameKey(i: Int): String = when (i) {
        0 -> "gui.gtladditions.chronos.chord.infinity"
        1 -> "gui.gtladditions.chronos.chord.hypogen"
        else -> "gui.gtladditions.chronos.chord.spacetime"
    }
}

/** Pure single-dose interlock. Only an actually empty sample path requests liquid. */
class DoseGate {

    private var source: Any? = null
    private var stable = 0
    private var blocked = false
    var amount = 0L
    var error = 0
    var signal = 0

    fun reset() {
        source = null
        stable = 0
        signal = 0
        error = 0
        amount = 0L
        blocked = false
    }

    fun check(request: Int, key: Any?, actual: Long, issue: Int, me: Boolean): Boolean {
        signal = 0
        amount = actual
        if (key == null) {
            stable = 0
            source = null
            if (issue == 9) {
                reset()
                signal = request
            } else {
                error = issue
            }
            return false
        }
        if (!me && blocked) {
            error = 4
            return false
        }
        if (actual != Resonance.decode(request).toLong()) {
            if (!me) blocked = true
            source = null
            stable = 0
            error = 4
            return false
        }
        if (key !== source) {
            source = key
            stable = 0
        }
        error = 0
        stable++
        return stable >= 6
    }
}

/** Feedback pulses. Reserve zero for off and keep a low gap between requests. */
class Meter {

    private var high = 0
    private var gap = 0
    private var level = 0
    private var baseline = 0L

    companion object {
        fun encode(quantity: Int): Int = when (quantity) {
            10 -> 1
            100 -> 15
            200 -> 4
            400 -> 7
            600 -> 10
            800 -> 13
            else -> 0
        }

        fun dose(stock: Long, target: Int, mode: Int): Int {
            if (stock < 0L || stock % 10L != 0L || stock >= target.toLong() || !Resonance.valid(target.toLong())) return 0
            if (mode != 1 && target.toLong() - stock >= 100L) return 100
            return if (mode == 2) 0 else 10
        }
    }

    fun clear() {
        high = 0
        gap = 0
        level = 0
    }

    fun tick(request: Int, stock: Long): Int {
        if (level != 0) {
            var expire = request != level || stock != baseline
            if (!expire) {
                high++
                expire = high >= 20
            }
            if (expire) {
                level = 0
                gap = 6
            }
        } else if (gap > 0) {
            gap--
        } else if (request != 0) {
            baseline = stock
            level = request
            high = 0
        }
        return level
    }
}

class Pulse {

    private var high = true

    fun clear() {
        high = true
    }

    fun rising(value: Boolean): Boolean {
        val edge = value && !high
        high = value
        return edge
    }

    companion object {
        fun next(channel: Int, solved: Int): Int {
            for (n in 1..3) {
                val i = (channel + n) % 3
                if ((solved and (1 shl i)) == 0) return i
            }
            return -1
        }

        fun encode(signal: Int, channel: Int): Int = if (signal == 0) 0 else (signal - 1) / 3 * 3 + 1 + channel
    }
}

class Resonance {

    var target = IntArray(3)
    var last = IntArray(3)
    var stage = IntArray(3)
    private val codes = Array(3) { IntArray(4) }

    companion object {
        fun valid(x: Long): Boolean = x in 10L..1000L && x % 10L == 0L

        fun decode(signal: Int): Int {
            if (signal < 1 || signal > 15) return 0
            return when ((signal - 1) / 3) {
                0 -> 100
                1 -> 200
                2 -> 400
                3 -> 600
                else -> 800
            }
        }
    }

    fun score(i: Int): Int = stage[i] * 25

    fun part(i: Int, k: Int): Int {
        val t = target[i]
        val base = Math.max(10, 100 * Math.round(t / 160f))
        val second = Math.max(10, 50 * Math.round((t - base) / 60f))
        var third = 10 * (2 + (t / 10 * 6) % 7)
        if (t - base - second == third) third += 10
        return when (k) {
            0 -> base
            1 -> second
            2 -> third
            else -> t - base - second - third
        }
    }

    fun setup(epoch: Int) {
        val random = java.util.Random(1000000L * target[0] + 1000L * target[1] + target[2] + 10000000000L * epoch)
        for (i in 0 until 3) {
            val bands = intArrayOf(0, 1, 2, 3, 4)
            for (j in 0 until 4) {
                val pick = j + random.nextInt(5 - j)
                codes[i][j] = 1 + bands[pick] * 3 + random.nextInt(3)
                bands[pick] = bands[j]
            }
        }
    }

    fun request(i: Int): Int = if (stage[i] >= 4) 0 else codes[i][stage[i]]

    fun dose(i: Int): Int = decode(request(i))

    fun feed(i: Int, x: Int): Int {
        if (!valid(x.toLong()) || x != dose(i)) return 0
        stage[i]++
        return if (stage[i] == 4) {
            last[i] = target[i]
            15
        } else {
            stage[i] * 4
        }
    }
}

class Spectrum {

    val r = Resonance()
    var epoch = 0
    var due = 0L

    init {
        val rand = Random()
        for (i in 0 until 3) r.target[i] = 10 * (1 + rand.nextInt(100))
        r.setup(epoch)
    }

    fun configure(now: Long) {
        due = if (Chord.complete(r) == 7) now + 1200L * CYCLE_MINUTES else 0L
    }

    fun expired(now: Long): Boolean = due > 0L && now >= due && Chord.complete(r) == 7

    fun checkCycle(now: Long): Boolean {
        if (Chord.complete(r) != 7) return false
        if (due == 0L) {
            configure(now)
            return false
        }
        if (now < due) return false
        reroll()
        return true
    }

    fun reroll() {
        val rand = Random()
        for (i in 0 until 3) {
            val old = r.target[i]
            do {
                r.target[i] = (1 + rand.nextInt(100)) * 10
            } while (old == r.target[i])
            r.last[i] = 0
            r.stage[i] = 0
        }
        epoch++
        due = 0L
        r.setup(epoch)
    }

    fun save(n: CompoundTag): CompoundTag {
        n.putInt("CycleMinutes", CYCLE_MINUTES)
        n.putLong("CycleDue", due)
        n.putInt("Epoch", epoch)
        for (i in 0 until 3) {
            n.putInt("T$i", r.target[i])
            n.putInt("Harmonic$i", r.stage[i])
            n.putInt("V$i", r.last[i])
        }
        return n
    }

    fun load(n: CompoundTag) {
        due = if (n.getInt("CycleMinutes") == CYCLE_MINUTES) n.getLong("CycleDue") else 0L
        val a = r
        epoch = n.getInt("Epoch")
        for (i in 0 until 3) {
            a.last[i] = 0
            a.stage[i] = 0
            val t = n.getInt("T$i")
            val v = n.getInt("V$i")
            if (!Resonance.valid(t.toLong())) continue
            a.target[i] = t
            val step = n.getInt("Harmonic$i")
            if (v == t) {
                a.last[i] = t
                a.stage[i] = 4
            } else if (step in 1..3) {
                a.stage[i] = step
            }
        }
        a.setup(epoch)
    }

    companion object {
        const val CYCLE_MINUTES = 2
    }
}

class Survey {

    var mode = 1
    var signal = 0
    var error = 0
    var channel = 0
    var mask = 0
    var epoch = 0
    var remaining = 0
    var usesMask = 0
    var rerollPaused = false
    val spectrum = Spectrum()

    private var emptySince = -1L
    private var lastPoll = -1L
    private var sub: TickableSubscription? = null
    private var gap = 0
    private var observed = 0
    val gate = DoseGate()

    fun sync(generation: Int) {
        if (epoch == generation) return
        emptySince = -1L
        lastPoll = -1L
        stop()
        epoch = generation
        mode = 1
        mask = 0
        error = 0
        channel = 0
        signal = 0
    }

    fun scanning(): Boolean = mode != 2

    fun drained(m: TimeSpaceDistorterNew, now: Long): Boolean {
        if (!allEmpty(m, 7)) {
            emptySince = -1L
            return false
        }
        if (emptySince < 0L || now < lastPoll || now - lastPoll > 1L) emptySince = now
        lastPoll = now
        return now - emptySince >= 12L
    }

    fun pulse(m: TimeSpaceDistorterNew, w: ServerLevel) {
        if (active()) return
        val data = spectrum
        val logic = m.getRecipeLogic()
        val now = w.getGameTime()
        val standby = rerollPaused && data.expired(now) && logic.isSuspend() && logic.getProgress() <= 0
        if (!logic.isWorkingEnabled() && !standby) return
        if (!standby && (logic.isActive() || logic.getProgress() > 0)) return
        if (data.expired(now)) {
            val empty = if (NodeSignals.wired(m)) drained(m, now) else allEmpty(m, 7)
            if (!empty) return
        }
        if (data.checkCycle(now)) {
            current(m)
            if (rerollPaused) {
                rerollPaused = false
                logic.setWorkingEnabled(true)
                m.markDirty()
            }
        }
        m.markDirty()
        if (!scanning() || logic.isActive() || logic.getProgress() > 0) return
        val next = Pulse.next(channel, Chord.complete(data.r))
        if (next < 0) {
            switchTo(m, 4)
            return
        }
        channel = next
        switchTo(m, 3)
    }

    fun switchTo(m: TimeSpaceDistorterNew, action: Int) {
        val w = m.getLevel() as? ServerLevel ?: return
        if (action == 3 && NodeSignals.wired(m) && spectrum.expired(w.getGameTime())) return
        if (action == 3 && active()) {
            stop()
            error = 0
            NodeSignals.publish(m)
            return
        }
        if (m.getRecipeLogic().isActive() || m.getRecipeLogic().getProgress() > 0) {
            error = 1
            return
        }
        if (!m.isFormed()) {
            error = 2
            return
        }
        stop()
        error = 0
        if (action == 5) {
            mode = 1
            mask = 0
        } else if (!scanning()) {
            error = 7
        } else if (action in 0..2) {
            channel = action
        } else if (action == 3) {
            val r = spectrum.r
            if (!m.getRecipeLogic().isWorkingEnabled()) {
                error = 2
            } else if (r.stage[channel] == 4) {
                error = 11
            } else {
                observed = r.stage[channel]
                sub = m.subscribeServerTick { tick(m) }
                poll(m, spectrum)
            }
        } else if (action == 4) {
            val done = Chord.complete(spectrum.r)
            if (done == 0) {
                error = 5
            } else {
                if (done != usesMask) remaining = 0
                usesMask = done
                mask = done
                mode = 2
            }
        }
        m.markDirty()
        NodeSignals.publish(m)
        m.getRecipeLogic().updateTickSubscription()
    }

    fun active(): Boolean = sub != null

    fun stop() {
        sub?.unsubscribe()
        sub = null
        gate.reset()
        gap = 0
        signal = 0
    }

    private fun advance(m: TimeSpaceDistorterNew, r: Resonance) {
        gate.reset()
        error = 0
        signal = 0
        observed = r.stage[channel]
        if (observed == 4) stop() else gap = 20
        NodeSignals.publish(m)
    }

    private fun tick(m: TimeSpaceDistorterNew) {
        if (m.getLevel() !is ServerLevel) return
        if (!active()) return
        val data = spectrum
        if (epoch != data.epoch || !scanning() || !m.isFormed() || !m.getRecipeLogic().isWorkingEnabled() ||
            m.getRecipeLogic().isActive()
        ) {
            stop()
            sync(data.epoch)
            NodeSignals.publish(m)
            return
        }
        val r = data.r
        if (observed != r.stage[channel]) {
            advance(m, r)
            return
        }
        if (gap > 0) {
            gap--
            if (gap > 0) return
        }
        poll(m, data)
    }

    private fun poll(m: TimeSpaceDistorterNew, data: Spectrum) {
        val r = data.r
        val s = inspect(m, 1 shl channel)
        val sample = s.slots[channel]
        val key: Any? = sample?.hatch
        var request = r.request(channel)
        if (NodeSignals.shift(m)) request = Pulse.encode(request, channel)
        val ready = gate.check(
            request,
            key,
            if (sample == null) 0L else sample.amount,
            s.issue[channel],
            false
        )
        error = gate.error
        if (signal != gate.signal) {
            signal = gate.signal
            NodeSignals.publish(m)
        }
        if (!ready || sample == null) return
        val phase = r.stage[channel]
        if (phase >= 4 || sample.amount != r.dose(channel).toLong()) return
        if (!sample.take(true) || !sample.take(false)) {
            error = 6
            gate.reset()
            return
        }
        r.feed(channel, sample.amount.toInt())
        m.markDirty()
        advance(m, r)
    }

    data class Sample(
        val hatch: HugeFluidHatchPartMachine,
        val fluid: FluidStack,
        val amount: Long
    ) {
        fun take(simulate: Boolean): Boolean {
            val drained: FluidStack? = hatch.tank.drainInternal(fluid.copy(), simulate)
            return drained != null && drained.getAmount() == amount && drained.isFluidEqual(fluid)
        }
    }

    class Supply {

        val slots = arrayOfNulls<Sample>(3)
        val issue = intArrayOf(9, 9, 9)

        fun amount(i: Int): Long {
            val slot = slots[i]
            return if (slot != null) {
                slot.amount
            } else if (issue[i] == 9) {
                0L
            } else {
                -1L
            }
        }

        fun ready(i: Int, target: Int): Boolean {
            val slot = slots[i] ?: return false
            return Chord.ready(slot.amount, target) && slot.take(true)
        }
    }

    companion object {
        fun current(m: TimeSpaceDistorterNew): Survey {
            val s = get(m)
            val w = m.getLevel() as? ServerLevel
            if (w != null) {
                val gen = s.spectrum.epoch
                if (gen != s.epoch) {
                    s.sync(gen)
                    if (m.isFormed()) NodeSignals.publish(m)
                }
            }
            return s
        }

        fun get(m: TimeSpaceDistorterNew): Survey = m.surveyState()

        // 三弦液的计测、清仓和增幅消耗只认 LV 巨型输入仓（单槽）。
        private fun chordInput(p: Any?): HugeFluidHatchPartMachine? {
            val h = p as? HugeFluidHatchPartMachine ?: return null
            if (h.getTier() != GTValues.LV || h.tank.handlerIO != IO.IN || !h.isWorkingEnabled()) return null
            return h
        }

        fun allEmpty(m: TimeSpaceDistorterNew, mask: Int): Boolean {
            val s = inspect(m, mask)
            for (i in 0 until 3) {
                if ((mask and (1 shl i)) != 0 && s.amount(i) != 0L) return false
            }
            return true
        }

        /** During the cycle exchange wait the host itself empties the three chord fluids from its LV Huge Input Hatches. */
        fun recall(m: TimeSpaceDistorterNew) {
            val fluids = arrayOf(
                GTLMaterials.Infinity.getFluid(1L),
                GTLMaterials.Hypogen.getFluid(1L),
                GTLMaterials.SpaceTime.getFluid(1L)
            )
            for (p in m.getParts()) {
                val h = chordInput(p) ?: continue
                for (j in 0 until h.tank.getTanks()) {
                    val f: FluidStack? = h.tank.getFluidInTank(j)
                    if (f == null || f.isEmpty()) continue
                    var chord = false
                    for (i in 0 until 3) {
                        if (f.isFluidEqual(fluids[i])) {
                            chord = true
                            break
                        }
                    }
                    if (!chord) continue
                    h.tank.drainInternal(f.copy(), false)
                }
            }
        }

        fun inspect(m: TimeSpaceDistorterNew, wanted: Int): Supply {
            val s = Supply()
            if (wanted == 0) return s
            val fluids = arrayOf(
                GTLMaterials.Infinity.getFluid(1L),
                GTLMaterials.Hypogen.getFluid(1L),
                GTLMaterials.SpaceTime.getFluid(1L)
            )
            for (p in m.getParts()) {
                val h = chordInput(p) ?: continue
                for (j in 0 until h.tank.getTanks()) {
                    val f: FluidStack? = h.tank.getFluidInTank(j)
                    if (f == null || f.isEmpty()) continue
                    for (i in 0 until 3) {
                        if ((wanted and (1 shl i)) == 0 || !f.isFluidEqual(fluids[i])) continue
                        if (s.issue[i] != 9 || s.slots[i] != null) {
                            s.issue[i] = 3
                            s.slots[i] = null
                            continue
                        }
                        s.slots[i] = Sample(h, f.copy(), f.getAmount())
                    }
                }
            }
            return s
        }

        fun recover(m: TimeSpaceDistorterNew, channel: Int, at: BlockPos, limit: Long, match: FluidStack?, simulate: Boolean): FluidStack {
            val sample = inspect(m, 1 shl channel).slots[channel]
            if (sample == null || !at.equals(sample.hatch.getPos()) || limit <= 0L ||
                (match != null && !sample.fluid.isFluidEqual(match))
            ) {
                return FluidStack.empty()
            }
            val wanted = sample.fluid.copy(minOf(limit, sample.amount))
            if (match == null) return wanted
            return sample.hatch.tank.drainInternal(wanted, simulate)
        }
    }

    /**
     * Burn one exact portion of every merged chord and bank GAIN amplified starts, up to MAX.
     * Runs independently of recipe starts so ready chord fluids are consumed while the machine is idle.
     */
    fun charge(m: TimeSpaceDistorterNew): Boolean {
        val w = m.getLevel() as? ServerLevel ?: return false
        if (scanning() || mask == 0 || mask != usesMask) return false
        if (NodeSignals.wired(m) && spectrum.expired(w.getGameTime())) return false
        val r = spectrum.r
        if ((mask and Chord.complete(r)) != mask) return false
        if (remaining > Balance.MAX - Balance.GAIN) return false
        val s = inspect(m, mask)
        for (i in 0 until 3) {
            if ((mask and (1 shl i)) != 0 && !s.ready(i, r.last[i])) return false
        }
        for (i in 0 until 3) {
            if ((mask and (1 shl i)) == 0) continue
            val slot = s.slots[i] ?: return false
            if (!slot.take(false)) return false
        }
        remaining = minOf(Balance.MAX, remaining + Balance.GAIN)
        m.markDirty()
        return true
    }

    /**
     * Non-mutating check used when a recipe starts. A missing portion only removes the survey bonus;
     * it must not block the base recipe.
     */
    fun canGrantBonus(m: TimeSpaceDistorterNew): Boolean {
        current(m)
        val w = m.getLevel() as? ServerLevel
        if (scanning() || mask == 0 || w == null) return false
        val r = spectrum.r
        if ((mask and Chord.complete(r)) != mask) return false
        if (remaining > 0 && usesMask == mask) return true
        if (NodeSignals.wired(m) && spectrum.expired(w.getGameTime())) return false
        val s = inspect(m, mask)
        for (i in 0 until 3) {
            if ((mask and (1 shl i)) != 0 && !s.ready(i, r.last[i])) return false
        }
        return true
    }

    /**
     * Charge a bonus after setupRecipe succeeded. remaining > 0 means a prepaid use; otherwise take one
     * portion of every merged chord and keep GAIN - 1 prepaid starts.
     */
    fun commitBonus(m: TimeSpaceDistorterNew) {
        current(m)
        if (remaining > 0 && usesMask == mask) {
            remaining--
            m.markDirty()
            return
        }
        val s = inspect(m, mask)
        var ok = true
        for (i in 0 until 3) {
            if ((mask and (1 shl i)) == 0) continue
            val slot = s.slots[i]
            if (slot == null || !slot.take(false)) {
                ok = false
                break
            }
        }
        remaining = if (ok) Balance.GAIN - 1 else 0
        usesMask = mask
        m.markDirty()
    }
}

object SurveyFrame {

    const val SIZE = 19 + 3 * 4
    const val BYTES = (SIZE + 1) * 4
    const val TAG = 0x43535704

    fun valid(a: IntArray): Boolean {
        if (a.size != SIZE) return false
        for (i in 0 until 3) {
            val t = a[i]
            if (t != 0 && !Resonance.valid(t.toLong())) return false
            if (a[i + 3] < 0 || a[i + 3] > 100 || a[i + 3] % 25 != 0) return false
            val dose = a[i + 6]
            if (dose != 0 && !Resonance.valid(dose.toLong())) return false
        }
        return a[12] in 0..3 && a[13] in 0..20 && a[14] in 0..12 &&
            a[15] in 0..15 && a[16] in 0..3 && a[17] in 0..7 && a[18] in 0..2
    }
}

interface SurveyHost {

    fun surveyState(): Survey
}

/** Client-side render targets. Kept free of client only types so either side can update it safely. */
object ChronosRenderTracker {

    private val machines: MutableSet<TimeSpaceDistorterNew> =
        Collections.newSetFromMap(WeakHashMap<TimeSpaceDistorterNew, Boolean>())

    @Synchronized
    fun track(machine: TimeSpaceDistorterNew, load: Boolean) {
        if (load) machines.add(machine) else machines.remove(machine)
    }

    @Synchronized
    fun snapshot(): List<TimeSpaceDistorterNew> = machines.toList()
}
