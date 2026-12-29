package com.gtladd.gtladditions.mixin.gtlcore.integration.ae;

import org.gtlcore.gtlcore.integration.ae2.storage.CircuitInfinityCellInventory;

import com.gregtechceu.gtceu.common.item.IntCircuitBehaviour;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import com.gtladd.gtladditions.api.ae2.IMEStorage;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(CircuitInfinityCellInventory.class)
public abstract class CircuitInfinityCellInventoryMixin implements IMEStorage {

    @Unique
    private static final Object2LongMap<AEKey> CIRCUIT_MAP = new Object2LongOpenHashMap<>(36);

    static {
        for (int i = 0; i < 33; ++i) {
            CIRCUIT_MAP.put(AEItemKey.of(IntCircuitBehaviour.stack(i)), Long.MAX_VALUE);
        }
    }

    @Override
    public Object2LongMap<AEKey> getStorageMap() {
        return CIRCUIT_MAP;
    }
}
