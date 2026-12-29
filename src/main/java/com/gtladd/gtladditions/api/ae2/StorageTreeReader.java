package com.gtladd.gtladditions.api.ae2;

import org.gtlcore.gtlcore.utils.NumberUtils;

import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.wrapper.InvWrapper;
import net.minecraftforge.items.wrapper.SidedInvWrapper;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.storage.ExternalStorageFacade;
import com.gtladd.gtladditions.mixin.ae.storage.FluidHandlerFacadeAccessor;
import com.gtladd.gtladditions.mixin.ae.storage.ItemHandlerFacadeAccessor;
import com.gtladd.gtladditions.mixin.mc.CompoundContainerAccessor;
import com.gtladd.gtladditions.mixin.mc.SidedInvWrapperAccessor;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.agrona.collections.Object2LongHashMap;
import org.agrona.collections.Object2ObjectHashMap;
import org.agrona.collections.ObjectHashSet;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayDeque;

public final class StorageTreeReader {

    record Pending(MEStorage storage, @Nullable IMEStorageFilter gate) {}

    final ArrayDeque<Pending> queue = new ArrayDeque<>();
    final Object2ObjectHashMap<AEKey, ObjectArrayList<MEStorage>> seenSources = new Object2ObjectHashMap<>();
    Object2LongHashMap<AEKey> out;

    public interface AccumulateConsumer {

        void accumulate(MEStorage storage, AEKey key, long amount);
    }

    void read(MEStorage root, ObjectHashSet<AEKey> keys, Object2LongHashMap<AEKey> out) {
        if (keys.isEmpty()) return;
        this.out = out;
        for (var key : keys) out.put(key, 0L);
        queue.clear();
        seenSources.clear();
        queue.add(new Pending(root, null));

        while (!queue.isEmpty()) {
            var pending = queue.poll();

            if (pending.storage() instanceof IMEStorageNode node) {
                var flatten = node.flattenCache();
                if (flatten != null) {
                    for (var e : flatten.entries) queue.add(new Pending(e.storage(), e.gate()));
                    continue;
                }
            }

            readLeaf(pending, keys);
        }
    }

    void readLeaf(Pending pending, ObjectHashSet<AEKey> keys) {
        if (pending.storage instanceof IMEStorage leaf) {
            var inf = leaf.getInfinityMap();
            if (inf != null) {
                for (var key : keys) {
                    var value = inf.get(key);
                    if (value != null) {
                        accumulate(pending, key, value instanceof BigInteger amount ? NumberUtils.getLongValue(amount) : value.longValue());
                    }
                }
                return;
            }
            var map = leaf.getStorageMap();
            if (map != null) {
                for (var key : keys) accumulate(pending, key, map.getLong(key));
                return;
            }
            leaf.forEachAvailableStack((storage, key, amount) -> {
                if (amount <= 0 || !keys.contains(key)) return;
                accumulate(pending, key, amount);
            });
            return;
        }
        var counter = pending.storage.getAvailableStacks();
        for (var key : keys) accumulate(pending, key, counter.get(key));
    }

    void accumulate(Pending pending, AEKey key, long amount) {
        if (amount <= 0) return;
        if (pending.gate != null && !pending.gate.canReport(key)) return;
        if (alreadyCounted(key, pending.storage)) return;
        long current = out.getValue(key);
        if (current <= 0) {
            out.put(key, amount);
            return;
        } else if (current == Long.MAX_VALUE) {
            return;
        }
        long sum = current + amount;
        out.put(key, sum < 0 ? Long.MAX_VALUE : sum);
    }

    boolean alreadyCounted(AEKey key, MEStorage storage) {
        var list = seenSources.computeIfAbsent(key, k -> new ObjectArrayList<>(2));
        for (var meStorage : list) if (sameMEStorage(meStorage, storage)) return true;
        list.add(storage);
        return false;
    }

    boolean sameMEStorage(MEStorage s1, MEStorage s2) {
        if (s1 == s2) return true;
        if (s1 == null || s2 == null) return false;
        if (!(s1 instanceof ExternalStorageFacade es1) || !(s2 instanceof ExternalStorageFacade es2)) return false;

        if (es1.getKeyType() != es2.getKeyType()) return false;

        if (s1 instanceof ITargetedExternalStorage t1 && s2 instanceof ITargetedExternalStorage t2) {
            var dimension1 = t1.getDimension();
            var dimension2 = t2.getDimension();
            var pos1 = t1.getTargetPos();
            var pos2 = t2.getTargetPos();
            if (dimension1 != null && dimension2 != null && pos1 != null && pos2 != null) {
                if (!dimension1.equals(dimension2)) return false;
                if (pos1.equals(pos2)) return true;
                return sameDoubleChestTarget(s1, s2);
            }
        }

        if (s1 instanceof ItemHandlerFacadeAccessor f1 && s2 instanceof ItemHandlerFacadeAccessor f2) {
            return sameItemHandler(f1.getHandler(), f2.getHandler());
        }
        if (s1 instanceof FluidHandlerFacadeAccessor f1 && s2 instanceof FluidHandlerFacadeAccessor f2) {
            return f1.getHandler() == f2.getHandler();
        }
        return false;
    }

    static boolean sameItemHandler(@Nullable IItemHandler h1, @Nullable IItemHandler h2) {
        if (h1 == h2) return true;
        if (h1 == null || h2 == null) return false;

        if (h1 instanceof SidedInvWrapper w1 && h2 instanceof SidedInvWrapper w2) {
            return ((SidedInvWrapperAccessor) w1).getInv() == ((SidedInvWrapperAccessor) w2).getInv();
        }

        if (!(h1 instanceof InvWrapper w1) || !(h2 instanceof InvWrapper w2)) return false;

        return sameContainerView(w1.getInv(), w2.getInv());
    }

    static boolean sameDoubleChestTarget(MEStorage s1, MEStorage s2) {
        if (!(s1 instanceof ItemHandlerFacadeAccessor f1) || !(s2 instanceof ItemHandlerFacadeAccessor f2)) return false;
        if (!(f1.getHandler() instanceof InvWrapper w1) || !(f2.getHandler() instanceof InvWrapper w2)) return false;
        return sameContainerView(w1.getInv(), w2.getInv());
    }

    static boolean sameContainerView(Container inv1, Container inv2) {
        if (inv1 == inv2) return true;
        if (inv1 instanceof CompoundContainer c1 && inv2 instanceof CompoundContainer c2) {
            return sameCompoundContainer(c1, c2);
        }
        if (inv1 instanceof CompoundContainer compound) return isCompoundPart(compound, inv2);
        if (inv2 instanceof CompoundContainer compound) return isCompoundPart(compound, inv1);
        return false;
    }

    static boolean isCompoundPart(CompoundContainer compound, Container part) {
        var accessor = (CompoundContainerAccessor) compound;
        return accessor.getContainer1() == part || accessor.getContainer2() == part;
    }

    static boolean sameCompoundContainer(Container inv1, Container inv2) {
        if (!(inv1 instanceof CompoundContainer c1) || !(inv2 instanceof CompoundContainer c2)) return false;
        var a1 = ((CompoundContainerAccessor) c1).getContainer1();
        var a2 = ((CompoundContainerAccessor) c1).getContainer2();
        var b1 = ((CompoundContainerAccessor) c2).getContainer1();
        var b2 = ((CompoundContainerAccessor) c2).getContainer2();
        return a1 == b1 || a1 == b2 || a2 == b1 || a2 == b2;
    }
}
