package com.gtladd.gtladditions.mixin.eae;

import appeng.api.stacks.AEKey;
import com.glodblock.github.extendedae.common.inventory.InfinityCellInventory;
import com.gtladd.gtladditions.api.ae2.IMEStorage;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(InfinityCellInventory.class)
public abstract class InfinityCellInventoryMixin implements IMEStorage {

    @Shadow(remap = false)
    @Final
    private AEKey record;

    private static final Object2LongMap<AEKey> RECORD_ITEM = new Object2LongOpenHashMap<>(2);

    @Override
    public Object2LongMap<AEKey> getStorageMap() {
        if (RECORD_ITEM.isEmpty()) RECORD_ITEM.put(record, Long.MAX_VALUE);
        return RECORD_ITEM;
    }
}
