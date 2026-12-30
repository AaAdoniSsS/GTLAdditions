package com.gtladd.gtladditions.client.render.chronos

import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.world.phys.AABB
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.api.distmarker.OnlyIn
import net.minecraftforge.client.event.RenderLevelStageEvent
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.ModList
import net.minecraftforge.fml.common.Mod

import com.gtladd.gtladditions.GTLAdditions
import com.gtladd.gtladditions.common.machine.multiblock.controller.chronos.ChronosRenderTracker
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferBuilder
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.PoseStack
import org.joml.Matrix4f
import org.lwjgl.opengl.GL11C.GL_DEPTH_FUNC
import org.lwjgl.opengl.GL11C.GL_DEPTH_TEST
import org.lwjgl.opengl.GL11C.GL_DEPTH_WRITEMASK
import org.lwjgl.opengl.GL11C.glGetBoolean
import org.lwjgl.opengl.GL11C.glGetInteger
import org.lwjgl.opengl.GL11C.glIsEnabled
import org.lwjgl.opengl.GL30C.GL_DRAW_FRAMEBUFFER
import org.lwjgl.opengl.GL30C.GL_DRAW_FRAMEBUFFER_BINDING
import org.lwjgl.opengl.GL30C.GL_READ_FRAMEBUFFER
import org.lwjgl.opengl.GL30C.GL_READ_FRAMEBUFFER_BINDING
import org.lwjgl.opengl.GL30C.glBindFramebuffer

import java.lang.reflect.Method

@Mod.EventBusSubscriber(modid = GTLAdditions.MOD_ID, value = [Dist.CLIENT])
@OnlyIn(Dist.CLIENT)
object ChronosRenderCore {

    private val preview = java.lang.Boolean.getBoolean("chronoswhorl.preview")
    private val frameView = Matrix4f()
    private val frameProjection = Matrix4f()
    private var frameCaptured = false
    private val shaderBuffer by lazy { BufferBuilder(TriAxisType.INSTANCE.bufferSize()) }
    private var shaderApiChecked = false
    private var shaderApi: Any? = null
    private var shaderPackInUse: Method? = null
    private var shaderApiFailed = false

    @JvmStatic
    @SubscribeEvent
    fun draw(event: RenderLevelStageEvent) {
        when (event.getStage()) {
            RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES -> {
                // Forge 1.20.1 passes the projection pose stack at AFTER_LEVEL; keep the world view from here.
                frameView.set(event.getPoseStack().last().pose())
                frameProjection.set(event.getProjectionMatrix())
                frameCaptured = true
                if (!shaderPackActive()) drawBlockEntities(event)
            }
            RenderLevelStageEvent.Stage.AFTER_LEVEL -> {
                if (frameCaptured) {
                    if (shaderPackActive()) drawAfterLevel(event)
                    frameCaptured = false
                }
            }
            else -> {}
        }
    }

    private fun drawBlockEntities(event: RenderLevelStageEvent) {
        val machines = ChronosRenderTracker.snapshot()
        if (machines.isEmpty()) return
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        val cam = event.getCamera().getPosition()
        val pose = event.getPoseStack()
        val buffers = mc.renderBuffers().bufferSource()
        var drawn = false
        for (machine in machines) {
            if (machine.getLevel() !== level || (!preview && !machine.isFormed())) continue
            val pos = machine.getPos()
            val face = machine.getFrontFacing()
            val x = pos.getX() + 0.5 - 50.0 * face.getStepX()
            val y = pos.getY() + 71.5
            val z = pos.getZ() + 0.5 - 50.0 * face.getStepZ()
            val dx = x - cam.x
            val dy = y - cam.y
            val dz = z - cam.z
            val reach = TriAxisRenderer.viewDistance.toDouble()
            if (dx * dx + dy * dy + dz * dz > reach * reach ||
                !event.getFrustum().isVisible(AABB(x - 45.0, y - 45.0, z - 45.0, x + 45.0, y + 45.0, z + 45.0))
            ) {
                continue
            }
            pose.pushPose()
            try {
                pose.translate(dx, dy, dz)
                pose.scale(1.56f, 1.56f, 1.56f)
                TriAxisRenderer.render(pose, buffers, level.getGameTime(), event.getPartialTick())
                drawn = true
            } finally {
                pose.popPose()
            }
        }
        if (drawn) buffers.endBatch(TriAxisType.INSTANCE)
    }

    private fun drawAfterLevel(event: RenderLevelStageEvent) {
        val machines = ChronosRenderTracker.snapshot()
        if (machines.isEmpty()) return
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        val cam = event.getCamera().getPosition()
        val pose = PoseStack()
        val buffer = shaderBuffer
        buffer.begin(TriAxisType.INSTANCE.mode(), TriAxisType.INSTANCE.format())
        try {
            val source = MultiBufferSource { type -> buffer }
            var drawn = false
            for (machine in machines) {
                if (machine.getLevel() !== level || (!preview && !machine.isFormed())) continue
                val pos = machine.getPos()
                val face = machine.getFrontFacing()
                val x = pos.getX() + 0.5 - 50.0 * face.getStepX()
                val y = pos.getY() + 71.5
                val z = pos.getZ() + 0.5 - 50.0 * face.getStepZ()
                val dx = x - cam.x
                val dy = y - cam.y
                val dz = z - cam.z
                val reach = TriAxisRenderer.viewDistance.toDouble()
                if (dx * dx + dy * dy + dz * dz > reach * reach ||
                    !event.getFrustum().isVisible(AABB(x - 45.0, y - 45.0, z - 45.0, x + 45.0, y + 45.0, z + 45.0))
                ) {
                    continue
                }
                pose.pushPose()
                try {
                    pose.translate(dx, dy, dz)
                    pose.scale(1.56f, 1.56f, 1.56f)
                    TriAxisRenderer.render(pose, source, level.getGameTime(), event.getPartialTick())
                    drawn = true
                } finally {
                    pose.popPose()
                }
            }
            if (!drawn) return
            val modelView = RenderSystem.getModelViewStack()
            val projection = Matrix4f(RenderSystem.getProjectionMatrix())
            val sorting = RenderSystem.getVertexSorting()
            val shader = RenderSystem.getShader()
            val depthTest = glIsEnabled(GL_DEPTH_TEST)
            val depthMask = glGetBoolean(GL_DEPTH_WRITEMASK)
            val depthFunc = glGetInteger(GL_DEPTH_FUNC)
            val readFramebuffer = glGetInteger(GL_READ_FRAMEBUFFER_BINDING)
            val drawFramebuffer = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)
            modelView.pushPose()
            try {
                modelView.setIdentity()
                modelView.mulPoseMatrix(frameView)
                RenderSystem.applyModelViewMatrix()
                RenderSystem.setProjectionMatrix(Matrix4f(frameProjection), sorting)
                TriAxisType.INSTANCE.setupRenderState()
                try {
                    // Iris has already composited the level at this point; the shared world buffers would be deferred.
                    BufferUploader.drawWithShader(buffer.end())
                } finally {
                    TriAxisType.INSTANCE.clearRenderState()
                }
            } finally {
                modelView.popPose()
                RenderSystem.applyModelViewMatrix()
                RenderSystem.setProjectionMatrix(projection, sorting)
                shader?.let { current -> RenderSystem.setShader { current } }
                RenderSystem.depthMask(depthMask)
                RenderSystem.depthFunc(depthFunc)
                if (depthTest) RenderSystem.enableDepthTest() else RenderSystem.disableDepthTest()
                glBindFramebuffer(GL_READ_FRAMEBUFFER, readFramebuffer)
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER, drawFramebuffer)
            }
        } finally {
            if (buffer.building()) buffer.end().release()
            buffer.discard()
        }
    }

    private fun shaderPackActive(): Boolean {
        if (!shaderApiChecked) {
            shaderApiChecked = true
            if (ModList.get().isLoaded("oculus") || ModList.get().isLoaded("iris")) {
                for (name in arrayOf("net.irisshaders.iris.api.v0.IrisApi", "net.coderbot.iris.api.v0.IrisApi")) {
                    try {
                        val api = Class.forName(name)
                        val instance = api.getMethod("getInstance").invoke(null)
                        val method = api.getMethod("isShaderPackInUse")
                        shaderApi = instance
                        shaderPackInUse = method
                        break
                    } catch (e: ReflectiveOperationException) {
                    } catch (e: LinkageError) {
                    }
                }
                if (shaderApi == null || shaderPackInUse == null) shaderApiFailed = true
            }
        }
        if (shaderApiFailed) return true
        val api = shaderApi ?: return false
        return try {
            shaderPackInUse!!.invoke(api) as Boolean
        } catch (e: ReflectiveOperationException) {
            shaderApiFailed = true
            true
        }
    }
}
