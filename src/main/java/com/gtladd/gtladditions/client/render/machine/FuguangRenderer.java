package com.gtladd.gtladditions.client.render.machine;

import org.gtlcore.gtlcore.utils.RenderUtil;

import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity;
import com.gregtechceu.gtceu.api.machine.MetaMachine;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import com.gtladd.gtladditions.GTLAdditions;
import com.gtladd.gtladditions.common.block.FuguangMuzzleAnchorBlockEntity;
import com.gtladd.gtladditions.common.register.GTLAddBlocks;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * 炮口光球渲染在炮口锚点方块实体上，而不是主机上。锚点由主机成型时放在炮口球心所在格，
 * 运行状态和前向由锚点方块实体从主机同步；这样 Chloride 按方块实体坐标做距离剔除时以炮口为准，
 * 不会因为离主机超过 128 格就消失。
 */
@Mod.EventBusSubscriber(modid = GTLAdditions.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
@OnlyIn(Dist.CLIENT)
public final class FuguangRenderer implements BlockEntityRenderer<FuguangMuzzleAnchorBlockEntity> {

    public FuguangRenderer(BlockEntityRendererProvider.Context context) {}

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(GTLAddBlocks.FUGUANG_MUZZLE_ANCHOR_ENTITY.get(), FuguangRenderer::new);
    }

    @Override
    public void render(FuguangMuzzleAnchorBlockEntity anchor, float partial, PoseStack stack,
                       MultiBufferSource buffers, int light, int overlay) {
        var level = anchor.getLevel();
        if (level == null || !anchor.isActive()) return;
        Direction dir = anchor.getFront();
        if (dir.getAxis().isVertical()) return;
        BlockPos bp = anchor.getBlockPos();
        double distance = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()
                .distanceToSqr(bp.getX() + .5, bp.getY() + .5, bp.getZ() + .5);
        if (distance > 256 * 256) return;
        float tick = level.getGameTime() + partial;
        BlockPos hostPos = anchor.getHostPos();
        if (hostPos != null && level.getBlockEntity(hostPos) instanceof IMachineBlockEntity holder &&
                holder.getMetaMachine() instanceof MetaMachine machine) {
            tick = RenderUtil.getSmoothTick(machine, partial);
        }
        stack.pushPose();
        try {
            stack.translate(.5, .5, .5);
            stack.mulPose(new Quaternionf().rotationY((float) Math.atan2(-dir.getStepZ(), dir.getStepX())));
            Matrix4f mat = stack.last().pose();
            VertexConsumer sink = buffers.getBuffer(RenderType.lightning());
            MuzzleMesh.draw(tick, distance < 96 * 96,
                    (a, b, c, rgb, alpha) -> sink.vertex(mat, a, b, c)
                            .color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha).endVertex());
        } finally {
            stack.popPose();
        }
    }

    @Override
    public boolean shouldRenderOffScreen(FuguangMuzzleAnchorBlockEntity anchor) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 512;
    }
}
