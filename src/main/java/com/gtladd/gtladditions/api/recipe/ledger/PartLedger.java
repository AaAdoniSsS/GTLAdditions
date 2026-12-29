package com.gtladd.gtladditions.api.recipe.ledger;

import org.gtlcore.gtlcore.utils.NumberUtils;

import com.gregtechceu.gtceu.api.recipe.lookup.AbstractMapIngredient;
import com.gregtechceu.gtceu.api.recipe.lookup.MapItemStackIngredient;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap;
import org.agrona.collections.Object2LongHashMap;
import org.agrona.collections.ObjectLongToLongFunction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public final class PartLedger {

    static final int MAX_ENTRIES = 64;
    static final int MAX_PROBE_CACHE = 256;
    static final int MAX_LIST_CACHE = 64;

    record RowRef(PartLedger ledger, int bit) {}

    final List<ContentEntry> entries = new ObjectArrayList<>();
    long liveMask;
    long dirtyMask;
    final Object2LongHashMap<AbstractMapIngredient> variantOwners = new Object2LongHashMap<>(0);
    @Nullable
    SupplyPart owner;

    final LedgerCacheBudget cacheBudget;
    @Nullable
    Int2LongOpenHashMap itemHashMask;
    @Nullable
    Reference2LongOpenHashMap<AbstractMapIngredient> probeMaskCache;
    @Nullable
    Reference2LongOpenHashMap<List<AbstractMapIngredient>> listMaskCache;

    PartLedger(@NotNull LedgerCacheBudget cacheBudget) {
        this.cacheBudget = cacheBudget;
    }

    boolean addEntry(ContentEntry entry) {
        if (liveMask == -1L) return false;
        int bit = Long.numberOfTrailingZeros(~liveMask);
        while (entries.size() <= bit) entries.add(null);
        entries.set(bit, entry);
        long n = 1L << bit;
        liveMask |= n;
        for (var v : entry.variants) {
            variantOwners.compute(v, (ObjectLongToLongFunction<? super AbstractMapIngredient>) (a, l) -> l | n);
            if (v instanceof MapItemStackIngredient) addItemHashMask(v, n);
        }
        entry.attachRow(this, bit);
        return true;
    }

    private boolean isLive(int bit) {
        return bit >= 0 && bit < MAX_ENTRIES && (liveMask & (1L << bit)) != 0;
    }

    public long liveMask() {
        return liveMask;
    }

    boolean replaceEntry(int bit, ContentEntry entry) {
        if (!isLive(bit)) return false;
        invalidateMaskCaches();
        long n = 1L << bit;
        var old = entries.get(bit);
        clearEntryIndex(old, n);
        old.detachRow(this, bit);
        entries.set(bit, entry);
        indexEntry(entry, n);
        entry.attachRow(this, bit);
        return true;
    }

    boolean removeEntry(int bit) {
        if (!isLive(bit)) return false;
        invalidateMaskCaches();
        long n = 1L << bit;
        liveMask &= ~n;
        dirtyMask &= ~n;
        var old = entries.get(bit);
        entries.set(bit, null);
        clearEntryIndex(old, n);
        old.detachRow(this, bit);
        return true;
    }

    void invalidateMaskCaches() {
        var probes = probeMaskCache;
        if (probes != null) {
            cacheBudget.refund(probes.size());
            probeMaskCache = null;
        }
        var lists = listMaskCache;
        if (lists != null) {
            cacheBudget.refund(lists.size());
            listMaskCache = null;
        }
    }

    private void indexEntry(ContentEntry entry, long n) {
        for (var v : entry.variants) {
            variantOwners.compute(v, (ObjectLongToLongFunction<? super AbstractMapIngredient>) (a, l) -> l | n);
            if (v instanceof MapItemStackIngredient) addItemHashMask(v, n);
        }
    }

    private void clearEntryIndex(ContentEntry entry, long n) {
        for (var v : entry.variants) {
            long next = variantOwners.get(v) & ~n;
            if (next == 0) variantOwners.remove(v);
            else variantOwners.put(v, next);
            if (v instanceof MapItemStackIngredient) removeItemHashMask(v, n);
        }
    }

    private void addItemHashMask(@NotNull AbstractMapIngredient variant, long bit) {
        var hm = itemHashMask;
        if (hm == null) itemHashMask = hm = new Int2LongOpenHashMap(8, 0.3f);
        int h = variant.hashCode();
        hm.put(h, hm.get(h) | bit);
    }

    private void removeItemHashMask(@NotNull AbstractMapIngredient variant, long bit) {
        var hm = itemHashMask;
        if (hm == null) return;
        int h = variant.hashCode();
        long next = hm.get(h) & ~bit;
        if (next == 0) hm.remove(h);
        else hm.put(h, next);
    }

    void markDirty(int bit) {
        if (isLive(bit)) dirtyMask |= 1L << bit;
    }

    long takeDirtyMask() {
        long mask = dirtyMask & liveMask;
        dirtyMask = 0;
        return mask;
    }

    public int ownerCount() {
        return Long.bitCount(liveMask);
    }

    void reset() {
        invalidateMaskCaches();
        long mask = liveMask;
        while (mask != 0) {
            int bit = Long.numberOfTrailingZeros(mask);
            mask &= mask - 1;
            var entry = entries.get(bit);
            if (entry != null) entry.detachRow(this, bit);
        }
        liveMask = 0;
        dirtyMask = 0;
        entries.clear();
        variantOwners.clear();
        if (itemHashMask != null) itemHashMask.clear();
    }

    @Nullable
    public ContentEntry entry(int bit) {
        return isLive(bit) ? entries.get(bit) : null;
    }

    public long ownerMaskOf(AbstractMapIngredient variant) {
        var cache = probeMaskCache;
        if (cache != null && cache.containsKey(variant)) return cache.getLong(variant);
        long mask = variantOwners.getValue(variant);
        if (mask == 0) mask = scanOwnerMask(variant);
        cacheProbe(variant, mask, cache);
        return mask;
    }

    public long ownerMask(List<AbstractMapIngredient> variants) {
        var cache = listMaskCache;
        if (cache != null && cache.containsKey(variants)) return cache.getLong(variants);
        long mask = 0;
        for (var v : variants) {
            long m = variantOwners.getValue(v);
            if (m != 0) mask |= m;
            else mask |= ownerMaskOf(v);
        }
        cacheList(variants, mask, cache);
        return mask;
    }

    long scanOwnerMask(AbstractMapIngredient variant) {
        if (!(variant instanceof MapItemStackIngredient)) return 0L;
        var hm = itemHashMask;
        if (hm == null) return 0L;
        long candidates = hm.get(variant.hashCode());
        long mask = 0;
        while (candidates != 0) {
            int bit = Long.numberOfTrailingZeros(candidates);
            candidates &= candidates - 1;
            var entry = entries.get(bit);
            for (var v : entry.variants) {
                if (v.equals(variant) || variant.equals(v)) {
                    mask |= 1L << bit;
                    break;
                }
            }
        }
        return mask;
    }

    void cacheProbe(AbstractMapIngredient variant, long mask,
                    @Nullable Reference2LongOpenHashMap<AbstractMapIngredient> cache) {
        if (cache != null && cache.size() >= MAX_PROBE_CACHE) return;
        if (!cacheBudget.tryAcquire()) return;
        if (cache == null) probeMaskCache = cache = new Reference2LongOpenHashMap<>(12, 0.3f);
        cache.put(variant, mask);
    }

    void cacheList(List<AbstractMapIngredient> variants, long mask,
                   @Nullable Reference2LongOpenHashMap<List<AbstractMapIngredient>> cache) {
        if (cache != null && cache.size() >= MAX_LIST_CACHE) return;
        if (!cacheBudget.tryAcquire()) return;
        if (cache == null) listMaskCache = cache = new Reference2LongOpenHashMap<>(12, 0.3f);
        cache.put(variants, mask);
    }

    static final class MaskProbe {

        long pool;
        long available;
        boolean existence;
        boolean notConsumed;
    }

    static long denseIdx(int ledgerIdx, int bit) {
        return ((long) ledgerIdx << 6) | bit;
    }

    void probe(long mask, @Nullable Long2LongOpenHashMap takenByBit, int ledgerIdx, MaskProbe out) {
        long pool = 0;
        long available = 0;
        boolean anyReal = false;
        boolean scalingSeen = false;
        boolean notConsumed = false;
        while (mask != 0) {
            int bit = Long.numberOfTrailingZeros(mask);
            mask &= mask - 1;
            var e = entries.get(bit);
            if (e == null) continue;
            if (e.notConsumedSupply) notConsumed = true;
            if (e.scalesWithParallel) {
                scalingSeen = true;
                if (e.amount > 0) {
                    pool = NumberUtils.saturatedAdd(pool, e.amount);
                    if (takenByBit != null) {
                        long remain = e.amount - takenByBit.get(denseIdx(ledgerIdx, bit));
                        if (remain > 0) available = NumberUtils.saturatedAdd(available, remain);
                    }
                }
            } else if (!e.notConsumedSupply) {
                anyReal = true;
            }
        }
        out.pool = pool;
        out.available = available;
        out.existence = !scalingSeen && anyReal;
        out.notConsumed = notConsumed;
    }
}
