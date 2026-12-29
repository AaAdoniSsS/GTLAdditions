package com.gtladd.gtladditions.api.ae2;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import org.jetbrains.annotations.Nullable;

public interface ITargetedExternalStorage {

    void setTarget(ResourceKey<Level> dimension, BlockPos targetPos);

    @Nullable
    ResourceKey<Level> getDimension();

    @Nullable
    BlockPos getTargetPos();
}
