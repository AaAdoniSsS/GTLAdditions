package com.gtladd.gtladditions.mixin.gtlcore.integration.ae;

import org.gtlcore.gtlcore.integration.ae2.storage.CircuitInfinityCellInventory;
import org.gtlcore.gtlcore.integration.ae2.storagegraph.StorageKeyAmount;

import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(CircuitInfinityCellInventory.class)
public abstract class CircuitInfinityCellInventoryMixin implements StorageKeyAmount {

    @Shadow(remap = false)
    public abstract boolean isPreferredStorageFor(AEKey what, IActionSource source);

    @Override
    public long gtlcore$amountOf(AEKey key) {
        return isPreferredStorageFor(key, null) ? Long.MAX_VALUE : 0L;
    }
}
