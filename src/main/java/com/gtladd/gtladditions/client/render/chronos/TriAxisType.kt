package com.gtladd.gtladditions.client.render.chronos

import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.RenderType
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.api.distmarker.OnlyIn

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.VertexFormat

// Oculus/Iris replace mod core shaders while the shader pack renders the level; position_color is their vanilla equivalent.
@OnlyIn(Dist.CLIENT)
class TriAxisType private constructor() : RenderType(
    "gtladditions_tri_axis",
    DefaultVertexFormat.POSITION_COLOR,
    VertexFormat.Mode.QUADS,
    262144,
    false,
    false,
    Runnable {
        RenderSystem.setShader { GameRenderer.getPositionColorShader() }
        RenderSystem.enableDepthTest()
        RenderSystem.depthFunc(515)
        RenderSystem.depthMask(false)
        RenderSystem.disableCull()
        RenderSystem.enableBlend()
        RenderSystem.blendFunc(770, 1)
    },
    Runnable {
        RenderSystem.depthMask(true)
        RenderSystem.enableCull()
        RenderSystem.defaultBlendFunc()
        RenderSystem.disableBlend()
    }
) {
    companion object {
        val INSTANCE = TriAxisType()
    }
}
