package com.gtladd.gtladditions.common.block;

import org.gtlcore.gtlcore.api.machine.IGTLRenderDisabled;

import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import com.gtladd.gtladditions.common.machine.multiblock.controller.fl.FloatingLightNewController;
import com.gtladd.gtladditions.common.register.GTLAddBlocks;
import org.jetbrains.annotations.Nullable;

/**
 * 炮口光球锚点的方块实体。保存所属主机坐标，并同步主机前向和是否显示光球（运行中且未被禁用渲染）；
 * 客户端渲染只依赖这些同步值和锚点自身坐标，不再需要主机所在区块已加载。
 * 服务端 tick 发现主机已不存在或未成型后自行移除，避免拆机后留下不可见的锚点方块。
 */
public final class FuguangMuzzleAnchorBlockEntity extends BlockEntity {

    private static final int REMOVE_GRACE_TICKS = 20;

    @Nullable
    private BlockPos hostPos;
    private boolean active;
    private Direction front = Direction.NORTH;
    private int missingTicks;

    public FuguangMuzzleAnchorBlockEntity(BlockPos pos, BlockState state) {
        super(GTLAddBlocks.FUGUANG_MUZZLE_ANCHOR_ENTITY.get(), pos, state);
    }

    @Nullable
    public BlockPos getHostPos() {
        return hostPos;
    }

    public boolean isActive() {
        return active;
    }

    public Direction getFront() {
        return front;
    }

    public void setHostPos(BlockPos hostPos) {
        this.hostPos = hostPos;
        missingTicks = 0;
        sync();
    }

    public void serverTick() {
        if (level == null || level.isClientSide || hostPos == null) return;
        // 主机所在区块未加载时先不判定，避免启动/加载顺序把锚点误删。
        if (!level.hasChunkAt(hostPos)) return;
        FloatingLightNewController host = resolveHost();
        if (host == null || !host.isFormed()) {
            if (active) {
                active = false;
                sync();
            }
            if (++missingTicks > REMOVE_GRACE_TICKS) {
                level.removeBlock(worldPosition, false);
            }
            return;
        }
        // 主机换向后旧锚点不在新的炮口位置，立即让位，避免 20 tick 宽限期内快速重新成型留下双锚点。
        if (!worldPosition.equals(host.muzzleAnchorPos())) {
            level.removeBlock(worldPosition, false);
            return;
        }
        missingTicks = 0;
        boolean nowActive = host.isActive() && !IGTLRenderDisabled.isRenderDisabled(host);
        Direction nowFront = host.getFrontFacing();
        if (active != nowActive || front != nowFront) {
            active = nowActive;
            front = nowFront;
            sync();
        }
    }

    @Nullable
    private FloatingLightNewController resolveHost() {
        if (level == null || hostPos == null) return null;
        if (level.getBlockEntity(hostPos) instanceof IMachineBlockEntity holder &&
                holder.getMetaMachine() instanceof FloatingLightNewController host) {
            return host;
        }
        return null;
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (hostPos != null) tag.putLong("HostPos", hostPos.asLong());
        tag.putBoolean("Active", active);
        tag.putString("Front", front.getName());
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        hostPos = tag.contains("HostPos") ? BlockPos.of(tag.getLong("HostPos")) : null;
        active = tag.getBoolean("Active");
        front = Direction.byName(tag.getString("Front"));
        if (front == null || front.getAxis().isVertical()) front = Direction.NORTH;
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
