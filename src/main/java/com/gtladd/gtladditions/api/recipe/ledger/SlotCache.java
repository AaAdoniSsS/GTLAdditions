package com.gtladd.gtladditions.api.recipe.ledger;

import org.gtlcore.gtlcore.api.capability.IMERecipeHandler;
import org.gtlcore.gtlcore.common.machine.multiblock.part.ae.MEPatternBufferPartMachineBase;

import com.lowdragmc.lowdraglib.side.fluid.FluidStack;

import net.minecraft.world.item.ItemStack;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

@SuppressWarnings("all")
final class SlotCache {

    final ObjectOpenHashSet<AEItemKey> realItemKeys = new ObjectOpenHashSet<>();
    final ObjectOpenHashSet<AEFluidKey> realFluidKeys = new ObjectOpenHashSet<>();
    @Nullable
    ObjectArrayList<ContentEntry> list;
    @Nullable
    IMERecipeHandler<?, ?> sourceItemHandler;
    @Nullable
    IMERecipeHandler<?, ?> sourceFluidHandler;
    int sourceSlot = -1;
    @Nullable
    Object sourceSlotIdentity;
    long sourceSlotRevision = Long.MIN_VALUE;

    void close() {
        sourceItemHandler = null;
        sourceFluidHandler = null;
        sourceSlot = -1;
        sourceSlotIdentity = null;
        sourceSlotRevision = Long.MIN_VALUE;
    }

    @NotNull
    ObjectArrayList<ContentEntry> refresh(@Nullable IMERecipeHandler<?, ?> itemHandler,
                                          @Nullable IMERecipeHandler<?, ?> fluidHandler, int slot,
                                          @Nullable Int2ObjectMap<?> itemLimits,
                                          @Nullable Int2ObjectMap<?> fluidLimits,
                                          @Nullable MEPatternBufferPartMachineBase buffer,
                                          @Nullable Object slotSource, boolean force) {
        boolean sameSource = sourceItemHandler == itemHandler && sourceFluidHandler == fluidHandler && sourceSlot == slot;
        sourceItemHandler = itemHandler;
        sourceFluidHandler = fluidHandler;
        sourceSlot = slot;
        Object slotIdentity = slotSource instanceof PatternSlotRevision ? slotSource : null;
        long slotRevision = Long.MIN_VALUE;
        if (slotIdentity instanceof PatternSlotRevision revision) slotRevision = revision.getSlotRevision();
        if (!force && list != null && sameSource && slotIdentity != null &&
                slotIdentity == sourceSlotIdentity && slotRevision == sourceSlotRevision) {
            return list;
        }
        sourceSlotIdentity = slotIdentity;
        sourceSlotRevision = slotRevision;
        if (force || list == null || !refreshInPlace(itemHandler, fluidHandler, slot, itemLimits, fluidLimits, buffer)) {
            list = build(itemHandler, fluidHandler, slot, itemLimits, fluidLimits, buffer);
        }
        return list;
    }

    boolean refreshInPlace(@Nullable IMERecipeHandler<?, ?> itemHandler,
                           @Nullable IMERecipeHandler<?, ?> fluidHandler, int slot,
                           @Nullable Int2ObjectMap<?> itemLimits,
                           @Nullable Int2ObjectMap<?> fluidLimits,
                           @Nullable MEPatternBufferPartMachineBase buffer) {
        int i = 0;
        var entries = list;
        if (itemHandler != null) {
            var realKeys = realItemKeys;
            realKeys.clear();
            for (var e0 : Object2LongMaps.fastIterable((Object2LongMap<ItemStack>) itemHandler.getSingleSlotStackMap(slot))) {
                var stack = e0.getKey();
                long amount = e0.getLongValue();
                if (stack == null || stack.isEmpty() || amount <= 0) continue;
                if (i >= entries.size()) return false;
                var e = entries.get(i++);
                if (!e.scalesWithParallel || !AEItemKey.of(stack).equals(e.identityKey)) return false;
                e.amount = amount;
                realKeys.add(AEItemKey.of(stack));
            }
            var circuit = buffer != null ? buffer.getCircuitForRecipe(slot) : ItemStack.EMPTY;
            if (!circuit.isEmpty()) {
                if (i >= entries.size()) return false;
                var e = entries.get(i++);
                if (e.scalesWithParallel || e.notConsumedSupply || !AEItemKey.of(circuit).equals(e.identityKey)) return false;
                e.amount = 1;
            }
            if (itemLimits != null) {
                Object contents = itemLimits.get(slot);
                if (contents instanceof List<?> l) {
                    var circuitKey = circuit.isEmpty() ? null : AEItemKey.of(circuit);
                    for (var o : l) {
                        if (!(o instanceof ItemStack st) || st.isEmpty()) continue;
                        if (st.getCount() != Integer.MAX_VALUE) {
                            var key = AEItemKey.of(st);
                            if (realKeys.contains(key) || key.equals(circuitKey)) continue;
                        }
                        if (i >= entries.size()) return false;
                        var e = entries.get(i++);
                        if (e.scalesWithParallel || !e.notConsumedSupply || !AEItemKey.of(st).equals(e.identityKey)) return false;
                        e.amount = 1;
                    }
                }
            }
        }
        if (fluidHandler != null) {
            var realKeys = realFluidKeys;
            realKeys.clear();
            for (var e0 : Object2LongMaps.fastIterable((Object2LongMap<FluidStack>) fluidHandler.getSingleSlotStackMap(slot))) {
                var fs = e0.getKey();
                long amount = e0.getLongValue();
                if (fs == null || fs.isEmpty() || amount <= 0) continue;
                if (i >= entries.size()) return false;
                var e = entries.get(i++);
                if (!e.scalesWithParallel || !AEFluidKey.of(fs.getFluid(), fs.getTag()).equals(e.identityKey)) return false;
                e.amount = amount;
                realKeys.add(AEFluidKey.of(fs.getFluid()));
            }
            if (fluidLimits != null) {
                Object contents = fluidLimits.get(slot);
                if (contents instanceof List<?> l) {
                    for (var o : l) {
                        if (!(o instanceof FluidStack fs) || fs.isEmpty()) continue;
                        if (fs.getAmount() != Integer.MAX_VALUE && realKeys.contains(AEFluidKey.of(fs.getFluid()))) continue;
                        if (i >= entries.size()) return false;
                        var e = entries.get(i++);
                        if (e.scalesWithParallel || !e.notConsumedSupply || !AEFluidKey.of(fs.getFluid(), fs.getTag()).equals(e.identityKey)) return false;
                        e.amount = 1;
                    }
                }
            }
        }
        return i == entries.size();
    }

    ObjectArrayList<ContentEntry> build(@Nullable IMERecipeHandler<?, ?> itemHandler,
                                        @Nullable IMERecipeHandler<?, ?> fluidHandler, int slot,
                                        @Nullable Int2ObjectMap<?> itemLimits,
                                        @Nullable Int2ObjectMap<?> fluidLimits,
                                        @Nullable MEPatternBufferPartMachineBase buffer) {
        var out = new ObjectArrayList<ContentEntry>();
        if (itemHandler != null) {
            var realKeys = realItemKeys;
            realKeys.clear();
            for (var e0 : Object2LongMaps.fastIterable((Object2LongMap<ItemStack>) itemHandler.getSingleSlotStackMap(slot))) {
                var stack = e0.getKey();
                long amount = e0.getLongValue();
                if (stack == null || stack.isEmpty() || amount <= 0) continue;
                var e = HandleCache.itemEntry(amount, stack, null, null, true, true, null, null, false);
                if (e != null) {
                    out.add(e);
                    realKeys.add(AEItemKey.of(stack));
                }
            }
            var circuit = buffer != null ? buffer.getCircuitForRecipe(slot) : ItemStack.EMPTY;
            if (!circuit.isEmpty()) {
                var e = HandleCache.itemEntry(1, circuit, null, null, false, false, null, null, false);
                if (e != null) out.add(e);
            }
            if (itemLimits != null) {
                Object contents = itemLimits.get(slot);
                if (contents instanceof List<?> l) {
                    var circuitKey = circuit.isEmpty() ? null : AEItemKey.of(circuit);
                    for (var o : l) {
                        if (!(o instanceof ItemStack st) || st.isEmpty()) continue;
                        if (st.getCount() != Integer.MAX_VALUE) {
                            var key = AEItemKey.of(st);
                            if (realKeys.contains(key) || key.equals(circuitKey)) continue;
                        }
                        var e = HandleCache.itemEntry(1, st, null, null, false, false, null, null, true);
                        if (e != null) out.add(e);
                    }
                }
            }
        }
        if (fluidHandler != null) {
            var realKeys = realFluidKeys;
            realKeys.clear();
            for (var e0 : Object2LongMaps.fastIterable((Object2LongMap<FluidStack>) fluidHandler.getSingleSlotStackMap(slot))) {
                var fs = e0.getKey();
                long amount = e0.getLongValue();
                if (fs == null || fs.isEmpty() || amount <= 0) continue;
                var e = HandleCache.fluidEntry(amount, fs, null, null, true, true, null, null, false);
                if (e != null) {
                    out.add(e);
                    realKeys.add(AEFluidKey.of(fs.getFluid()));
                }
            }
            if (fluidLimits != null) {
                Object contents = fluidLimits.get(slot);
                if (contents instanceof List<?> l) {
                    for (var o : l) {
                        if (!(o instanceof FluidStack fs) || fs.isEmpty()) continue;
                        if (fs.getAmount() != Integer.MAX_VALUE && realKeys.contains(AEFluidKey.of(fs.getFluid()))) continue;
                        var e = HandleCache.fluidEntry(1, fs, null, null, false, false, null, null, true);
                        if (e != null) out.add(e);
                    }
                }
            }
        }
        for (var e : out) e.sourceSlot = this;
        return out;
    }

    long readActual(ContentEntry target) {
        if (target.identityKey instanceof AEItemKey && sourceItemHandler != null) {
            var map = sourceItemHandler.getSingleSlotStackMap(sourceSlot);
            for (var entry : Object2LongMaps.fastIterable((Object2LongMap<ItemStack>) map)) {
                var stack = entry.getKey();
                if (stack == null || stack.isEmpty()) continue;
                if (AEItemKey.of(stack).equals(target.identityKey)) return entry.getLongValue();
            }
            return HandleCache.SOURCE_ABSENT;
        }
        if (target.identityKey instanceof AEFluidKey && sourceFluidHandler != null) {
            var map = sourceFluidHandler.getSingleSlotStackMap(sourceSlot);
            for (var entry : Object2LongMaps.fastIterable((Object2LongMap<FluidStack>) map)) {
                var fs = entry.getKey();
                if (fs == null || fs.isEmpty()) continue;
                if (AEFluidKey.of(fs.getFluid(), fs.getTag()).equals(target.identityKey)) return entry.getLongValue();
            }
            return HandleCache.SOURCE_ABSENT;
        }
        return HandleCache.SOURCE_UNKNOWN;
    }

    void removeCached(ContentEntry entry) {
        if (list != null) list.remove(entry);
    }
}
