package com.gtladd.gtladditions.common.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import org.jetbrains.annotations.Nullable;

/**
 * 浮光号深空工业舰的炮口光球锚点。由主机在成型时放到炮口球心所在格，本身不可见、不可选、不可拆，
 * 只为让光球渲染挂在炮口位置，避免 Chloride 按主机方块实体坐标做距离剔除时把远处炮口特效一起剔掉。
 * 结构里该格在 pattern 中是空格（any），所以放下锚点不会破坏结构匹配。
 */
public final class FuguangMuzzleAnchorBlock extends BaseEntityBlock {

    public FuguangMuzzleAnchorBlock() {
        super(Properties.of()
                .mapColor(MapColor.NONE)
                .strength(-1.0F, 3600000.0F)
                .noCollission()
                .noOcclusion()
                .noLootTable()
                .pushReaction(PushReaction.BLOCK));
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FuguangMuzzleAnchorBlockEntity(pos, state);
    }

    // 只在服务端 tick 作废清理；渲染所需状态在客户端渲染时向主机查询。
    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (lvl, pos, st, be) -> {
            if (be instanceof FuguangMuzzleAnchorBlockEntity anchor) anchor.serverTick();
        };
    }
}
