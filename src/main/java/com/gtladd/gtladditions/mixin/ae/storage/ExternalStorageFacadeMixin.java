package com.gtladd.gtladditions.mixin.ae.storage;

import org.gtlcore.gtlcore.integration.ae2.storagegraph.ExternalInventoryIdentity;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.ExternalStorageFacade;
import com.gtladd.gtladditions.api.ae2.IMEStorage;
import com.gtladd.gtladditions.api.ae2.ITargetedExternalStorage;
import com.gtladd.gtladditions.api.ae2.StorageTreeReader;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ExternalStorageFacade.class)
public abstract class ExternalStorageFacadeMixin implements IMEStorage, ITargetedExternalStorage {

    @Shadow(remap = false)
    protected boolean extractableOnly;

    @Unique
    @Nullable
    private ResourceKey<Level> dimension;
    @Unique
    @Nullable
    private BlockPos targetPos;

    @Override
    public void setTarget(ResourceKey<Level> dimension, BlockPos targetPos) {
        this.dimension = dimension;
        this.targetPos = targetPos;
    }

    @Override
    @Nullable
    public ResourceKey<Level> getDimension() {
        return this.dimension;
    }

    @Override
    @Nullable
    public BlockPos getTargetPos() {
        return this.targetPos;
    }

    @Override
    public void forEachAvailableStack(StorageTreeReader.AccumulateConsumer sink) {
        var self = (ExternalStorageFacade) (Object) this;
        // 创箱、创罐在 core 图存储里按 Integer.MAX_VALUE 报可用量；库存缓存读取器也保持同一上限。
        boolean infinite = ExternalInventoryIdentity.isInfinite(self);
        if (this.extractableOnly) {
            var counter = new KeyCounter();
            ((MEStorage) this).getAvailableStacks(counter);
            for (var entry : counter) {
                sink.accumulate(self, entry.getKey(), infinite ? Integer.MAX_VALUE : entry.getLongValue());
            }
            return;
        }
        for (int i = 0, slots = self.getSlots(); i < slots; i++) {
            var stack = self.getStackInSlot(i);
            if (stack != null && stack.amount() > 0) {
                sink.accumulate(self, stack.what(), infinite ? Integer.MAX_VALUE : stack.amount());
            }
        }
    }
}
