package com.gtladd.gtladditions.mixin.ae.storage;

import org.gtlcore.gtlcore.integration.ae2.storagegraph.StorageKeyAmount;

import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import com.glodblock.github.extendedae.common.inventory.InfinityCellInventory;
import com.glodblock.github.extendedae.common.items.InfinityCell;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(InfinityCellInventory.class)
public abstract class ExtendedAEInfinityCellInventoryMixin implements StorageKeyAmount {

    @Shadow(remap = false)
    public abstract boolean isPreferredStorageFor(AEKey what, IActionSource source);

    @Override
    public long gtlcore$amountOf(AEKey key) {
        return isPreferredStorageFor(key, null) ? InfinityCell.getAsIntMax(key) : 0L;
    }
}
