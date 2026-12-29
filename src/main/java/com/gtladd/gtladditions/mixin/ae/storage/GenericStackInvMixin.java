package com.gtladd.gtladditions.mixin.ae.storage;

import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import appeng.helpers.externalstorage.GenericStackInv;
import com.gtladd.gtladditions.api.ae2.IMEStorage;
import com.gtladd.gtladditions.api.ae2.StorageTreeReader;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(GenericStackInv.class)
public abstract class GenericStackInvMixin implements IMEStorage {

    @Shadow(remap = false)
    @Final
    protected GenericStack[] stacks;

    @Override
    public void forEachAvailableStack(StorageTreeReader.AccumulateConsumer sink) {
        for (var stack : this.stacks) {
            if (stack != null && stack.amount() > 0) {
                sink.accumulate((MEStorage) this, stack.what(), stack.amount());
            }
        }
    }
}
