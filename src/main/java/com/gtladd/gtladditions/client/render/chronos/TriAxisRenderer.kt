package com.gtladd.gtladditions.client.render.chronos

import net.minecraft.client.renderer.MultiBufferSource
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.api.distmarker.OnlyIn

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import org.joml.Quaternionf

import java.util.Random

@OnlyIn(Dist.CLIENT)
object TriAxisRenderer {

    const val layerCount = 9
    const val minSize = 3.5f
    const val maxSize = 15f
    const val totalHeight = 19f
    const val beamWidth = .106f
    const val speed = .39f
    const val phaseOffset = .30f
    const val precession = false
    const val viewDistance = 384
    const val particles = 64
    const val coreRadius = .72f

    private val HALF_PI = (Math.PI / 2).toFloat()
    private val Q = Quaternionf()
    private val sizes = FloatArray(layerCount)
    private val colors = IntArray(layerCount)
    private val seeds = FloatArray(particles * 5)
    private val winding = intArrayOf(0, 1, 2, 3)
    private val ico = FloatArray(36)
    private val faces = intArrayOf(
        0, 11, 5, 0, 5, 1, 0, 1, 7, 0, 7, 10, 0, 10, 11, 1, 5, 9, 5, 11, 4,
        11, 10, 2, 10, 7, 6, 7, 1, 8, 3, 9, 4, 3, 4, 2, 3, 2, 6, 3, 6, 8,
        3, 8, 9, 4, 9, 5, 2, 4, 11, 6, 2, 10, 8, 6, 7, 9, 8, 1
    )

    private const val STEPS = 160
    private val X = FloatArray(STEPS + 1)
    private val Z = FloatArray(STEPS + 1)
    private val radius = floatArrayOf(11.4f, 13f, 14.6f)
    private val tilt = floatArrayOf(.34f, -.57f, .68f)
    private val tint = intArrayOf(0x23eaff, 0xffb32f, 0x8665ff)

    init {
        if (layerCount < 1 || minSize <= beamWidth * 4 || maxSize < minSize || beamWidth <= 0f) {
            throw IllegalArgumentException()
        }
        for (i in 0 until layerCount) {
            val f = Math.abs(2f * i / (layerCount - 1) - 1f)
            sizes[i] = minSize + (maxSize - minSize) * f
            colors[i] = if (f < .5f) mix(0x80f5ff, 0x60a5fa, f * 2) else mix(0x60a5fa, 0x9333ea, f * 2 - 1f)
        }
        val g = ((1 + Math.sqrt(5.0)) / 2).toFloat()
        val xyz = floatArrayOf(
            -1f, g, 0f, 1f, g, 0f, -1f, -g, 0f, 1f, -g, 0f,
            0f, -1f, g, 0f, 1f, g, 0f, -1f, -g, 0f, 1f, -g,
            g, 0f, -1f, g, 0f, 1f, -g, 0f, -1f, -g, 0f, 1f
        )
        for (i in 0 until 36) ico[i] = xyz[i] / Math.sqrt((1 + g * g).toDouble()).toFloat()
        val rng = Random(7213)
        for (i in seeds.indices) seeds[i] = rng.nextFloat()
        for (i in 0..STEPS) {
            X[i] = Math.cos(i * 2 * Math.PI / STEPS).toFloat()
            Z[i] = Math.sin(i * 2 * Math.PI / STEPS).toFloat()
        }
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        var n = 0
        for (k in 0 until 24 step 8) {
            n = n or (Math.round(((a shr k) and 255) * (1 - t) + ((b shr k) and 255) * t) shl k)
        }
        return n
    }

    fun render(ps: PoseStack, buffers: MultiBufferSource, worldTime: Long, partialTick: Float) {
        val out = buffers.getBuffer(TriAxisType.INSTANCE)
        draw(ps, out, (worldTime.toDouble() + partialTick.toDouble()) * 0.05 * speed.toDouble())
    }

    private fun draw(ps: PoseStack, out: VertexConsumer, t: Double) {
        ps.pushPose()
        try {
            if (precession) ps.mulPose(Q.rotationXYZ(rad(.031 * t), rad(.043 * t), rad(.019 * t)))
            for (i in 0 until layerCount) {
                val u = i.toDouble() / (layerCount - 1) - .5
                ps.pushPose()
                try {
                    ps.translate(0.0, u * totalHeight.toDouble(), 0.0)
                    ps.mulPose(
                        Q.rotationY(
                            rad(
                                t - (i - 4) * (phaseOffset.toDouble() + 0.07 * Math.sin(t * 0.9))
                            )
                        )
                    )
                    ps.mulPose(Q.rotationX(HALF_PI))
                    frame(ps.last(), out, sizes[i], colors[i])
                } finally {
                    ps.popPose()
                }
            }
            ps.pushPose()
            ps.mulPose(Q.rotationXYZ(rad(t), rad(-1.2 * t), rad(0.6 * t)))
            for (j in -1..1 step 2) {
                ps.pushPose()
                ps.translate(0.0, 0.0, j * 1.14)
                frame(ps.last(), out, 2.28f, 0x93dfff)
                ps.popPose()
            }
            for (j in 0 until 4) {
                ps.mulPose(Q.rotationZ(HALF_PI))
                for (k in winding) {
                    vertex(
                        ps.last(),
                        out,
                        1.14f + (if (k < 2) .043f else -.043f),
                        1.14f,
                        if (k == 0 || k == 3) -1.14f else 1.14f,
                        0x93dfff,
                        173
                    )
                }
            }
            ps.popPose()
            core(ps.last(), out, t * 2)
            dust(ps.last(), out, t * 3)
            halos(ps, out, t)
        } finally {
            ps.popPose()
        }
    }

    private fun rad(a: Double): Float = (a % (2 * Math.PI)).toFloat()

    private fun vertex(p: PoseStack.Pose, v: VertexConsumer, x: Float, y: Float, z: Float, c: Int, a: Int) {
        v.vertex(p.pose(), x, y, z)
            .color((c ushr 16) and 255, (c ushr 8) and 255, c and 255, a)
            .endVertex()
    }

    // Mitered ends. Two crossed ribbons per beam give a finite edge-on silhouette.
    private fun frame(p: PoseStack.Pose, v: VertexConsumer, side: Float, rgb: Int) {
        val r = side * .5f
        for (pass in 0 until 2) {
            val h = beamWidth * (if (pass == 0) 1.55f else .5f)
            val alpha = if (pass == 0) 20 else 168
            for (k in winding) {
                val x = if (k == 0 || k == 3) -1f else 1f
                val y = if (k < 2) -1f else 1f
                val u = if (k < 2) 1f else -1f
                val w = if (k == 0 || k == 3) -1f else 1f
                vertex(p, v, x * (r + h), y * (r + h), 0f, rgb, alpha)
                vertex(p, v, u * (r + h), w * (r + h), 0f, rgb, alpha)
                vertex(p, v, u * (r - h), w * (r - h), 0f, rgb, alpha)
                vertex(p, v, x * (r - h), y * (r - h), 0f, rgb, alpha)
                vertex(p, v, x * r, y * r, -h, rgb, alpha)
                vertex(p, v, u * r, w * r, -h, rgb, alpha)
                vertex(p, v, u * r, w * r, h, rgb, alpha)
                vertex(p, v, x * r, y * r, h, rgb, alpha)
            }
        }
    }

    private fun ball(p: PoseStack.Pose, v: VertexConsumer, x: Float, y: Float, z: Float, r: Float, c: Int, alpha: Int) {
        for (j in faces.indices step 3) {
            for (k in winding) {
                val n = 3 * faces[j + minOf(k, 2)]
                vertex(p, v, x + ico[n] * r, y + ico[n + 1] * r, z + ico[n + 2] * r, c, alpha)
            }
        }
    }

    private fun core(p: PoseStack.Pose, v: VertexConsumer, t: Double) {
        val r = coreRadius * (1f + .065f * Math.sin(2.2 * t).toFloat())
        ball(p, v, 0f, 0f, 0f, r, 0xffffff, 154)
        for (i in 1..5) ball(p, v, 0f, 0f, 0f, r * (1f + i * .22f), 0x66edff, 22 / i)
    }

    private fun halos(ps: PoseStack, v: VertexConsumer, t: Double) {
        for (j in 0 until 3) {
            ps.pushPose()
            try {
                ps.mulPose(Q.rotationY(rad(j * 2.09 + t * (if (j == 1) -.47 else .33 + j * .06))))
                ps.mulPose(Q.rotationX(tilt[j]))
                ps.mulPose(Q.rotationY(rad(t * (if (j == 1) -1.85 else 2.5 - j * .49) + j)))
                val p = ps.last()
                val r = radius[j]
                val c = tint[j]
                for (i in 0 until STEPS) {
                    val f = Math.max(0f, 1f - i / 54f)
                    val baseAlpha = (85 + 155 * f * f).toInt()
                    for (pass in 0 until 3) {
                        val h = if (pass == 0) .16f else .048f + .038f * f
                        val alpha = if (pass == 0) baseAlpha / 6 else baseAlpha
                        val outer = if (pass == 2) r else r + h
                        val inner = if (pass == 2) r else r - h
                        val y = if (pass == 2) h else 0f
                        vertex(p, v, X[i] * outer, y, Z[i] * outer, c, alpha)
                        vertex(p, v, X[i + 1] * outer, y, Z[i + 1] * outer, c, alpha)
                        vertex(p, v, X[i + 1] * inner, -y, Z[i + 1] * inner, c, alpha)
                        vertex(p, v, X[i] * inner, -y, Z[i] * inner, c, alpha)
                    }
                }
                ball(p, v, r, 0f, 0f, .24f, c, 165)
                ball(p, v, r, 0f, 0f, .39f, c, 28)
            } finally {
                ps.popPose()
            }
        }
    }

    private fun dust(p: PoseStack.Pose, v: VertexConsumer, t: Double) {
        var i = 0
        while (i < seeds.size) {
            val a = seeds[i].toDouble() * Math.PI * 2 + t * (0.042 + 0.064 * seeds[i + 1].toDouble())
            val h = (seeds[i + 2].toDouble() * 2 - 1) * .92 + .06 * Math.sin(.39 * t + i)
            val r = maxSize.toDouble() * (0.32 + 0.44 * seeds[i + 3].toDouble())
            val q = r * Math.sqrt(1 - h * h)
            val x = (q * Math.cos(a)).toFloat()
            val y = (h * r).toFloat()
            val z = (q * Math.sin(a)).toFloat()
            val s = beamWidth * (.4f + .65f * seeds[i + 4])
            ball(
                p,
                v,
                x,
                y,
                z,
                s,
                if (i % 2 == 0) 0x78faff else 0xbc86ff,
                85 + (33 * Math.sin(.81 * t + i)).toInt()
            )
            i += 5
        }
    }
}
