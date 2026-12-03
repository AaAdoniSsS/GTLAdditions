package com.gtladd.gtladditions.api.ae2;

import org.gtlcore.gtlcore.integration.ae2.storagegraph.StorageKeyAmount;
import org.gtlcore.gtlcore.utils.NumberUtils;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import org.agrona.collections.ObjLongConsumer;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;

public interface IMEStorage extends StorageKeyAmount {

    @Nullable
    default Object2ObjectMap<AEKey, ? extends Number> getInfinityMap() {
        return null;
    }

    @Nullable
    default Object2LongMap<AEKey> getStorageMap() {
        return null;
    }

    default void forEachAvailableStack(ObjLongConsumer<AEKey> sink) {}

    @Override
    default long gtlcore$amountOf(AEKey key) {
        var infinity = getInfinityMap();
        if (infinity != null) {
            Number value = infinity.get(key);
            if (value == null) return 0L;
            return value instanceof BigInteger big ? NumberUtils.getLongValue(big) : value.longValue();
        }
        var storage = getStorageMap();
        if (storage != null) {
            return storage.containsKey(key) ? storage.getLong(key) : 0L;
        }
        return -1L;
    }
}
