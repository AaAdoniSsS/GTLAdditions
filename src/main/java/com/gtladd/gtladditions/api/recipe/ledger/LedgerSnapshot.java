package com.gtladd.gtladditions.api.recipe.ledger;

import org.gtlcore.gtlcore.api.capability.IMERecipeHandler;
import org.gtlcore.gtlcore.api.machine.trait.IMERecipeHandlerTrait;
import org.gtlcore.gtlcore.api.machine.trait.IRecipeCapabilityMachine;
import org.gtlcore.gtlcore.api.machine.trait.MEPatternRecipeHandlePart;
import org.gtlcore.gtlcore.api.machine.trait.RecipeHandlePart;
import org.gtlcore.gtlcore.common.machine.multiblock.part.ae.MEPatternBufferPartMachineBase;
import org.gtlcore.gtlcore.common.machine.multiblock.part.ae.MEPatternBufferProxyPartMachine;
import org.gtlcore.gtlcore.mixin.gtm.ae.machine.MEHatchPartMachineAccessor;

import com.gregtechceu.gtceu.api.capability.recipe.FluidRecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.capability.recipe.ItemRecipeCapability;
import com.gregtechceu.gtceu.api.machine.trait.MachineTrait;
import com.gregtechceu.gtceu.integration.ae2.machine.MEBusPartMachine;
import com.gregtechceu.gtceu.integration.ae2.machine.MEInputHatchPartMachine;

import com.lowdragmc.lowdraglib.syncdata.ISubscription;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import com.gtladd.gtladditions.api.ae2.GridStockCache;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.List;

final class LedgerSnapshot {

    final IRecipeCapabilityMachine rcm;
    @Nullable
    final RecipeSearchContext context;
    final List<PartLedger> partLedgers = new ObjectArrayList<>();
    final List<SupplyPart> supplyParts = new ObjectArrayList<>();
    Reference2ObjectOpenHashMap<MEPatternRecipeHandlePart, Int2ObjectOpenHashMap<SupplyPart>> slotSupplies = new Reference2ObjectOpenHashMap<>();
    Reference2ObjectOpenHashMap<RecipeHandlePart, SupplyPart> handleSupplies = new Reference2ObjectOpenHashMap<>();
    final ObjectArrayList<SupplyPart> spareSupplies = new ObjectArrayList<>();
    @Nullable
    SupplyPart sharedSupply;
    final ObjectOpenHashSet<StockKey> stockingClaims = new ObjectOpenHashSet<>();

    record StockKey(IGrid grid, AEKey key) {}

    boolean snapshotBuilt;
    boolean ledgerBuilt;
    volatile boolean externalDirty;
    long topologySignature;
    boolean topologySignatureValid;
    boolean topologyChecked;
    boolean patternLayoutDirty;
    Reference2ObjectOpenHashMap<MEPatternRecipeHandlePart, PatternLayout> patternLayouts = new Reference2ObjectOpenHashMap<>();
    long snapshotVersion;
    static final int LEDGER_CACHE_ENTRIES = 16_384;
    final LedgerCacheBudget ledgerCacheBudget = new LedgerCacheBudget(LEDGER_CACHE_ENTRIES);
    boolean searchDomainsBuilt;
    ObjectArrayList<ObjectArrayList<PartLedger>> searchDomains;
    final ObjectArrayList<ObjectArrayList<PartLedger>> domainPool = new ObjectArrayList<>();
    int domainCursor;
    @Nullable
    ObjectArrayList<IGrid> gridsCache;

    final Object2ObjectOpenHashMap<StockKey, NetworkDeduction> networkDeductions = new Object2ObjectOpenHashMap<>();

    static final class NetworkDeduction {

        long snapshotTick;
        long amount;
    }

    static final class PatternLayout {

        @Nullable
        IMERecipeHandler<?, ?> itemHandler;
        @Nullable
        IMERecipeHandler<?, ?> fluidHandler;
        int[] itemSlots = new int[0];
        int[] fluidSlots = new int[0];
        @Nullable
        Int2ObjectMap<?> itemLimits;
        @Nullable
        Int2ObjectMap<?> fluidLimits;
        @Nullable
        MEPatternBufferPartMachineBase buffer;
        Object[] slotObjects = new Object[0];
        long topologyHash;
        long handlerListHash;
        final ObjectArrayList<ISubscription> subscriptions = new ObjectArrayList<>();
        boolean listenersReady;

        void resetListeners(LedgerSnapshot snapshot,
                            @Nullable IMERecipeHandler<?, ?> item,
                            @Nullable IMERecipeHandler<?, ?> fluid) {
            closeListeners();
            listen(snapshot, item);
            listen(snapshot, fluid);
        }

        private void listen(LedgerSnapshot snapshot, @Nullable IMERecipeHandler<?, ?> handler) {
            if (!(handler instanceof IMERecipeHandlerTrait<?, ?> trait)) return;
            subscriptions.add(trait.addChangedListener(snapshot::onPatternSourceChanged));
            subscriptions.add(trait.addBufferChangedListener(snapshot::onPatternSourceChanged));
        }

        void closeListeners() {
            for (var subscription : subscriptions) subscription.unsubscribe();
            subscriptions.clear();
            listenersReady = false;
        }
    }

    LedgerSnapshot(IRecipeCapabilityMachine rcm, @Nullable RecipeSearchContext context) {
        this.rcm = rcm;
        this.context = context;
    }

    void onSourceChanged() {
        var ctx = context;
        if (ctx != null && ctx.isOwnMutation()) return;
        externalDirty = true;
    }

    void onPatternSourceChanged() {
        var ctx = context;
        if (ctx != null && ctx.isOwnMutation()) return;
        patternLayoutDirty = true;
        topologyChecked = false;
    }

    void beginCycle() {
        invalidateStructure();
    }

    void invalidateStructure() {
        snapshotBuilt = false;
        ledgerBuilt = false;
        gridsCache = null;
        searchDomainsBuilt = false;
        topologyChecked = false;
        if (searchDomains != null) searchDomains.clear();
    }

    void refresh() {
        if (snapshotBuilt) return;
        snapshotBuilt = true;
        boolean force = externalDirty;
        externalDirty = false;
        walkSources(force);
    }

    void ensureAmounts() {
        if (ledgerBuilt) return;
        ledgerBuilt = true;
        IGrid grid = null;
        ObjectArrayList<ContentEntry> pending = null;
        for (var ledger : partLedgers) {
            long mask = ledger.liveMask();
            while (mask != 0) {
                int bit = Long.numberOfTrailingZeros(mask);
                mask &= mask - 1;
                var e = ledger.entry(bit);
                if (e == null) continue;
                if (e.amount != -1) continue;
                if (e.aeKey == null || e.grid == null) {
                    e.amount = 0;
                    continue;
                }
                if (e.grid != grid) {
                    fillPending(grid, pending);
                    grid = e.grid;
                    pending = new ObjectArrayList<>();
                }
                pending.add(e);
            }
        }
        fillPending(grid, pending);
    }

    void fillPending(@Nullable IGrid grid, @Nullable List<ContentEntry> pending) {
        if (grid == null || pending == null || pending.isEmpty()) return;
        var keys = new ObjectOpenHashSet<AEKey>(pending.size());
        for (var e : pending) keys.add(e.aeKey);
        var amounts = GridStockCache.getAmounts(grid.getStorageService(), keys, 20);
        long nowTick = GridStockCache.getSnapshotTick(grid.getStorageService());
        for (var e : pending) {
            e.amount = amounts.getValue(e.aeKey);
            if (networkDeductions.isEmpty()) continue;
            var probe = new StockKey(grid, e.aeKey);
            var d = networkDeductions.get(probe);
            if (d == null) continue;
            if (nowTick > d.snapshotTick) {
                networkDeductions.remove(probe);
                continue;
            }
            e.amount = Math.max(0, e.amount - d.amount);
        }
    }

    void recordNetworkDeduction(IGrid grid, AEKey key, long amount) {
        var probe = new StockKey(grid, key);
        var d = networkDeductions.computeIfAbsent(probe, k -> new NetworkDeduction());
        d.snapshotTick = GridStockCache.getSnapshotTick(grid.getStorageService());
        d.amount += amount;
    }

    void clearNetworkDeductions() {
        networkDeductions.clear();
    }

    void refreshDirtyAmounts() {
        for (var ledger : partLedgers) {
            long dirty = ledger.takeDirtyMask();
            while (dirty != 0) {
                int bit = Long.numberOfTrailingZeros(dirty);
                dirty &= dirty - 1;
                var entry = ledger.entry(bit);
                if (entry == null || !entry.deductOnConsume) continue;
                long actual;
                if (entry.grid != null && entry.aeKey != null) {
                    actual = readDirtyNetwork(entry);
                } else if (entry.sourceHandle != null) {
                    actual = entry.sourceHandle.readActual(entry);
                } else if (entry.sourceSlot != null) {
                    actual = entry.sourceSlot.readActual(entry);
                } else {
                    continue;
                }
                if (actual == HandleCache.SOURCE_UNKNOWN) continue;
                if (actual == HandleCache.SOURCE_ABSENT) {
                    if (entry.sourceHandle != null) entry.sourceHandle.removeCached(entry);
                    else if (entry.sourceSlot != null) entry.sourceSlot.removeCached(entry);
                    entry.removeAllRows();
                } else {
                    entry.amount = actual;
                }
            }
        }
    }

    long readDirtyNetwork(ContentEntry entry) {
        var keys = new ObjectOpenHashSet<AEKey>(1);
        keys.add(entry.aeKey);
        var amounts = GridStockCache.getAmounts(entry.grid.getStorageService(), keys, 20);
        long nowTick = GridStockCache.getSnapshotTick(entry.grid.getStorageService());
        long amount = amounts.getValue(entry.aeKey);
        var probe = new StockKey(entry.grid, entry.aeKey);
        var deduction = networkDeductions.get(probe);
        if (deduction != null) {
            if (nowTick > deduction.snapshotTick) {
                networkDeductions.remove(probe);
            } else {
                amount = Math.max(0, amount - deduction.amount);
            }
        }
        return amount;
    }

    static long mixTopology(long hash, long value) {
        return hash ^ (value + 0x9e3779b97f4a7c15L + (hash << 6) + (hash >>> 2));
    }

    static long mixTopology(long hash, @Nullable Object value) {
        return mixTopology(hash, System.identityHashCode(value));
    }

    long computeTopologySignature() {
        long hash = 0xcbf29ce484222325L;
        boolean distinct = rcm.isDistinct();
        hash = mixTopology(hash, distinct ? 1L : 2L);
        if (!distinct) {
            var sharedPart = rcm.getSharedRecipeHandlePart();
            hash = mixTopology(hash, sharedPart);
            if (sharedPart != null) {
                var shared = handleSupplies.get(sharedPart);
                if (shared != null) hash = mixTopology(hash, shared.topologyHash);
            }
        }
        var normals = rcm.getNormalRecipeHandlePart(IO.IN);
        hash = mixTopology(hash, normals.size());
        for (var part : normals) {
            hash = mixTopology(hash, part);
            var supply = handleSupplies.get(part);
            if (supply != null) hash = mixTopology(hash, supply.topologyHash);
        }
        for (var part : rcm.getMEPatternRecipeHandleParts()) {
            hash = mixTopology(hash, part);
            var layout = patternLayouts.get(part);
            long partHash = layout != null && !patternLayoutDirty ? layout.topologyHash : patternTopologyHash(part);
            hash = mixTopology(hash, partHash);
        }
        return hash;
    }

    static long patternTopologyHash(MEPatternRecipeHandlePart part) {
        long hash = 0xcbf29ce484222325L;
        int handlers = 0;
        for (var handler : part.getMERecipeHandlers()) {
            hash = mixTopology(hash, handler);
            int[] slots = handler.getActiveSlots();
            hash = mixTopology(hash, slots.length);
            for (int slot : slots) hash = mixTopology(hash, slot);
            handlers++;
        }
        return mixTopology(hash, handlers);
    }

    boolean topologyChanged() {
        if (!snapshotBuilt || !topologySignatureValid || topologyChecked) return false;
        topologyChecked = true;
        long current = computeTopologySignature();
        if (current == topologySignature) return false;
        topologySignature = current;
        return true;
    }

    void walkSources(boolean force) {
        long version = ++snapshotVersion;
        boolean patternForce = patternLayoutDirty;
        patternLayoutDirty = false;
        if (searchDomains != null) searchDomains.clear();
        searchDomainsBuilt = false;
        var previousSlots = slotSupplies;
        var previousHandles = handleSupplies;
        var previousLayouts = patternLayouts;
        var oldSupplies = new ObjectArrayList<>(supplyParts);
        slotSupplies = new Reference2ObjectOpenHashMap<>();
        handleSupplies = new Reference2ObjectOpenHashMap<>();
        patternLayouts = new Reference2ObjectOpenHashMap<>();
        supplyParts.clear();
        sharedSupply = null;
        for (var mePart : rcm.getMEPatternRecipeHandleParts()) {
            walkPatternPart(mePart, version, patternForce, previousSlots, previousLayouts);
        }
        for (var e : previousLayouts.reference2ObjectEntrySet()) {
            if (patternLayouts.get(e.getKey()) != e.getValue()) e.getValue().closeListeners();
        }
        var sharedPart = rcm.isDistinct() ? null : rcm.getSharedRecipeHandlePart();
        if (sharedPart != null) {
            sharedSupply = matchSupply(sharedPart, version, previousHandles);
            fillOrSkipLedgers(sharedSupply, aggregateNormal(sharedSupply, sharedPart, null, version, force));
        }
        for (var part : rcm.getNormalRecipeHandlePart(IO.IN)) {
            var supply = matchSupply(part, version, previousHandles);
            fillOrSkipLedgers(supply, aggregateNormal(supply, part, sharedSupply, version, force));
        }
        for (var old : oldSupplies) {
            if (old.seenVersion == version) continue;
            old.retire();
            spareSupplies.add(old);
        }
        partLedgers.clear();
        for (var supply : supplyParts) partLedgers.addAll(supply.ledgers);
        if (!topologyChecked) topologySignature = computeTopologySignature();
        topologySignatureValid = true;
        topologyChecked = true;
    }

    SupplyPart matchSupply(RecipeHandlePart part, long version,
                           Reference2ObjectOpenHashMap<RecipeHandlePart, SupplyPart> previous) {
        var supply = previous.get(part);
        if (supply == null || supply.handlePart != part) {
            supply = spareSupplies.isEmpty() ? new SupplyPart() : spareSupplies.pop();
            supply.patternPart = null;
            supply.slot = -1;
            supply.handlePart = part;
        }
        supply.seenVersion = version;
        supplyParts.add(supply);
        handleSupplies.put(part, supply);
        return supply;
    }

    SupplyPart matchSlotSupply(MEPatternRecipeHandlePart part, int slot, long version,
                               Reference2ObjectOpenHashMap<MEPatternRecipeHandlePart, Int2ObjectOpenHashMap<SupplyPart>> previous) {
        SupplyPart supply = null;
        var bySlot = previous.get(part);
        if (bySlot != null) supply = bySlot.get(slot);
        if (supply == null || supply.patternPart != part || supply.slot != slot) {
            supply = spareSupplies.isEmpty() ? new SupplyPart() : spareSupplies.pop();
            supply.patternPart = part;
            supply.slot = slot;
            supply.handlePart = null;
        }
        supply.seenVersion = version;
        supplyParts.add(supply);
        slotSupplies.computeIfAbsent(part, k -> new Int2ObjectOpenHashMap<>()).put(slot, supply);
        return supply;
    }

    @Nullable
    SupplyPart slotSupply(MEPatternRecipeHandlePart part, int slot) {
        var bySlot = slotSupplies.get(part);
        return bySlot == null ? null : bySlot.get(slot);
    }

    @Nullable
    SupplyPart supplyOf(@Nullable MEPatternRecipeHandlePart part, int slot, @Nullable RecipeHandlePart handle) {
        if (part != null) return slotSupply(part, slot);
        return handle == null ? null : handleSupplies.get(handle);
    }

    ObjectArrayList<ContentEntry> aggregateNormal(SupplyPart supply,
                                                  RecipeHandlePart part,
                                                  @Nullable SupplyPart shared,
                                                  long version, boolean force) {
        boolean changed = false;
        long topologyHash = 0xcbf29ce484222325L;
        int handlerCount = 0;
        for (var entry : part.getHandlerFastIterable()) {
            var cap = entry.getKey();
            topologyHash = mixTopology(topologyHash, cap);
            boolean supported = cap == ItemRecipeCapability.CAP || cap == FluidRecipeCapability.CAP;
            boolean fluid = cap == FluidRecipeCapability.CAP;
            for (var handler : entry.getValue()) {
                topologyHash = mixTopology(topologyHash, handler);
                topologyHash = mixTopology(topologyHash, handler.isDistinct() ? 1L : 2L);
                handlerCount++;
                if (!supported) continue;
                var cache = supply.handleCaches.computeIfAbsent(handler, k -> new HandleCache(this, handler, fluid));
                cache.refresh(version, force);
                changed |= cache.changed;
            }
        }
        supply.topologyHash = mixTopology(topologyHash, handlerCount);
        for (var it = supply.handleCaches.reference2ObjectEntrySet().fastIterator(); it.hasNext();) {
            var e = it.next();
            if (e.getValue().version != version) {
                changed = true;
                e.getValue().close();
                it.remove();
            }
        }
        var sharedList = shared == null ? null : shared.aggregated;
        if (!force && !changed && supply.aggregated != null && supply.lastSharedList == sharedList) return supply.aggregated;
        stockingClaims.clear();
        var agg = new ObjectArrayList<ContentEntry>();
        for (var entry : part.getHandlerFastIterable()) {
            var cap = entry.getKey();
            if (cap != ItemRecipeCapability.CAP && cap != FluidRecipeCapability.CAP) continue;
            for (var handler : entry.getValue()) {
                var cache = supply.handleCaches.get(handler);
                if (cache == null || cache.list == null) continue;
                for (var e : cache.list) {
                    if (e.grid != null && e.aeKey != null && !stockingClaims.add(new StockKey(e.grid, e.aeKey))) continue;
                    agg.add(e);
                }
            }
        }
        if (sharedList != null) {
            for (var cache : shared.handleCaches.values()) {
                if (!cache.fluid || cache.list == null) continue;
                for (var e : cache.list) {
                    if (e.grid != null && e.aeKey != null && !stockingClaims.add(new StockKey(e.grid, e.aeKey))) continue;
                    agg.add(e);
                }
            }
        }
        supply.aggregated = agg;
        supply.lastSharedList = sharedList;
        return agg;
    }

    record EntryKey(AEKey identityKey, boolean scalesWithParallel, boolean deductOnConsume,
                    boolean notConsumedSupply, @Nullable IGrid grid, @Nullable AEKey aeKey) {}

    record RowLoc(PartLedger ledger, int bit) {}

    static EntryKey keyOf(ContentEntry entry) {
        return new EntryKey(entry.identityKey, entry.scalesWithParallel, entry.deductOnConsume,
                entry.notConsumedSupply, entry.grid, entry.aeKey);
    }

    void fillOrSkipLedgers(SupplyPart supply, ObjectArrayList<ContentEntry> agg) {
        if (supply.filledList == agg) return;
        supply.filledList = agg;
        var oldRows = new Object2ObjectOpenHashMap<EntryKey, ArrayDeque<RowLoc>>();
        for (var ledger : supply.ledgers) {
            long mask = ledger.liveMask();
            while (mask != 0) {
                int bit = Long.numberOfTrailingZeros(mask);
                mask &= mask - 1;
                var entry = ledger.entry(bit);
                if (entry == null) continue;
                oldRows.computeIfAbsent(keyOf(entry), k -> new ArrayDeque<>())
                        .addLast(new RowLoc(ledger, bit));
            }
        }
        var additions = new ObjectArrayList<ContentEntry>();
        for (var entry : agg) {
            var candidates = oldRows.get(keyOf(entry));
            if (candidates != null && !candidates.isEmpty()) {
                var old = candidates.removeFirst();
                if (!old.ledger.replaceEntry(old.bit, entry)) additions.add(entry);
            } else {
                additions.add(entry);
            }
        }
        for (var candidates : oldRows.values()) {
            while (!candidates.isEmpty()) {
                var old = candidates.removeFirst();
                old.ledger.removeEntry(old.bit);
            }
        }
        var touched = new ObjectOpenHashSet<PartLedger>();
        for (var entry : additions) {
            PartLedger target = null;
            for (int i = supply.ledgers.size() - 1; i >= 0; i--) {
                var candidate = supply.ledgers.get(i);
                if (candidate.ownerCount() < PartLedger.MAX_ENTRIES) {
                    target = candidate;
                    break;
                }
            }
            if (target == null) {
                target = new PartLedger(ledgerCacheBudget);
                target.owner = supply;
                supply.ledgers.add(target);
            }
            if (target.addEntry(entry)) touched.add(target);
        }
        for (var ledger : touched) ledger.invalidateMaskCaches();
        for (int i = supply.ledgers.size() - 1; i >= 0; i--) {
            var ledger = supply.ledgers.get(i);
            if (ledger.ownerCount() == 0) {
                ledger.reset();
                supply.ledgers.remove(i);
            }
        }
    }

    void walkPatternPart(MEPatternRecipeHandlePart part, long version, boolean force,
                         Reference2ObjectOpenHashMap<MEPatternRecipeHandlePart, Int2ObjectOpenHashMap<SupplyPart>> previous,
                         Reference2ObjectOpenHashMap<MEPatternRecipeHandlePart, PatternLayout> previousLayouts) {
        var layout = patternLayout(part, previousLayouts, force);
        patternLayouts.put(part, layout);
        var itemHandler = layout.itemHandler;
        var fluidHandler = layout.fluidHandler;
        var slots = itemHandler != null ? layout.itemSlots : layout.fluidSlots;
        var buffer = layout.buffer;
        for (int i = 0; i < slots.length; i++) {
            int slot = slots[i];
            var supply = matchSlotSupply(part, slot, version, previous);
            var cache = supply.slotCache;
            if (cache == null) supply.slotCache = cache = new SlotCache();
            fillOrSkipLedgers(supply, cache.refresh(itemHandler, fluidHandler, slot,
                    layout.itemLimits, layout.fluidLimits, buffer, layout.slotObjects[i], force));
        }
    }

    PatternLayout patternLayout(MEPatternRecipeHandlePart part,
                                Reference2ObjectOpenHashMap<MEPatternRecipeHandlePart, PatternLayout> previousLayouts,
                                boolean force) {
        var layout = previousLayouts.get(part);
        if (!force && layout != null) {
            long handlerListHash = 0xcbf29ce484222325L;
            int handlerCount = 0;
            for (var h : part.getMERecipeHandlers()) {
                handlerListHash = mixTopology(handlerListHash, h);
                handlerCount++;
            }
            if (mixTopology(handlerListHash, handlerCount) == layout.handlerListHash) return layout;
        }
        IMERecipeHandler<?, ?> itemHandler = null;
        IMERecipeHandler<?, ?> fluidHandler = null;
        int[] itemSlots = new int[0];
        int[] fluidSlots = new int[0];
        long topologyHash = 0xcbf29ce484222325L;
        long handlerListHash = 0xcbf29ce484222325L;
        int handlerCount = 0;
        MEPatternBufferPartMachineBase buffer = null;
        boolean bufferResolved = false;
        for (var h : part.getMERecipeHandlers()) {
            handlerListHash = mixTopology(handlerListHash, h);
            topologyHash = mixTopology(topologyHash, h);
            var cap = h.getCapability();
            int[] slots;
            if (cap == ItemRecipeCapability.CAP && itemHandler == null) {
                itemHandler = h;
                itemSlots = h.getActiveSlots();
                slots = itemSlots;
            } else if (cap == FluidRecipeCapability.CAP && fluidHandler == null) {
                fluidHandler = h;
                fluidSlots = h.getActiveSlots();
                slots = fluidSlots;
            } else {
                slots = h.getActiveSlots();
            }
            topologyHash = mixTopology(topologyHash, slots.length);
            for (int slot : slots) topologyHash = mixTopology(topologyHash, slot);
            handlerCount++;
            if (!bufferResolved && h instanceof MachineTrait trait) {
                var machine = trait.getMachine();
                if (machine instanceof MEPatternBufferProxyPartMachine proxy) {
                    buffer = proxy.getBuffer();
                    bufferResolved = true;
                } else if (machine instanceof MEPatternBufferPartMachineBase base) {
                    buffer = base;
                    bufferResolved = true;
                }
            }
        }
        topologyHash = mixTopology(topologyHash, handlerCount);
        if (layout == null) layout = new PatternLayout();
        boolean handlersChanged = layout.itemHandler != itemHandler || layout.fluidHandler != fluidHandler;
        layout.itemHandler = itemHandler;
        layout.fluidHandler = fluidHandler;
        layout.itemSlots = itemSlots;
        layout.fluidSlots = fluidSlots;
        layout.itemLimits = slotLimitContents(itemHandler);
        layout.fluidLimits = slotLimitContents(fluidHandler);
        if (!layout.listenersReady || handlersChanged) {
            layout.resetListeners(this, itemHandler, fluidHandler);
            layout.listenersReady = true;
        }
        layout.topologyHash = topologyHash;
        layout.handlerListHash = mixTopology(handlerListHash, handlerCount);
        layout.buffer = buffer;
        var slots = layout.itemHandler != null ? layout.itemSlots : layout.fluidSlots;
        layout.slotObjects = new Object[slots.length];
        for (int i = 0; i < slots.length; i++) layout.slotObjects[i] = patternSlot(layout.buffer, slots[i]);
        return layout;
    }

    @Nullable
    private static Method patternSlotMethod;
    private static boolean patternSlotMethodChecked;

    @Nullable
    static Object patternSlot(@Nullable MEPatternBufferPartMachineBase buffer, int slot) {
        if (buffer == null) return null;
        if (!patternSlotMethodChecked) {
            patternSlotMethodChecked = true;
            try {
                patternSlotMethod = MEPatternBufferPartMachineBase.class.getDeclaredMethod("getInternalSlotOrNull", int.class);
                patternSlotMethod.setAccessible(true);
            } catch (ReflectiveOperationException ignored) {
                patternSlotMethod = null;
            }
        }
        if (patternSlotMethod == null) return null;
        try {
            return patternSlotMethod.invoke(buffer, slot);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    @Nullable
    static Int2ObjectMap<?> slotLimitContents(@Nullable IMERecipeHandler<?, ?> handler) {
        return handler == null ? null : handler.getActiveAndUnCachedSlotsLimitContentsMap();
    }

    @Nullable
    static MEPatternBufferPartMachineBase findPatternBuffer(MEPatternRecipeHandlePart part) {
        for (var h : part.getMERecipeHandlers()) {
            if (h instanceof MachineTrait trait) {
                var machine = trait.getMachine();
                if (machine instanceof MEPatternBufferProxyPartMachine proxy) return proxy.getBuffer();
                if (machine instanceof MEPatternBufferPartMachineBase base) return base;
            }
        }
        return null;
    }

    static GridAccess findGridFor(Object handler) {
        if (!(handler instanceof MachineTrait trait)) return null;
        var part = trait.getMachine();
        if (part instanceof MEBusPartMachine bus) {
            var grid = bus.getMainNode().getGrid();
            return grid == null ? null : new GridAccess(grid, bus.getActionSource());
        }
        if (part instanceof MEInputHatchPartMachine hatch) {
            var grid = hatch.getMainNode().getGrid();
            return grid == null ? null : new GridAccess(grid, ((MEHatchPartMachineAccessor) hatch).getActionSource());
        }
        return null;
    }

    record GridAccess(IGrid grid, IActionSource source) {}

    List<ObjectArrayList<PartLedger>> searchDomains() {
        if (searchDomainsBuilt) return searchDomains;
        searchDomainsBuilt = true;
        var domains = searchDomains;
        if (domains == null) searchDomains = domains = new ObjectArrayList<>();
        else domains.clear();
        domainCursor = 0;
        for (var supply : supplyParts) {
            if (supply.patternPart != null) {
                for (var ledger : supply.ledgers) {
                    var domain = obtainDomain();
                    domain.add(ledger);
                    domains.add(domain);
                }
            } else if (!supply.ledgers.isEmpty()) {
                var domain = obtainDomain();
                domain.addAll(supply.ledgers);
                domains.add(domain);
            }
        }
        return domains;
    }

    ObjectArrayList<PartLedger> obtainDomain() {
        ObjectArrayList<PartLedger> domain;
        if (domainCursor < domainPool.size()) domain = domainPool.get(domainCursor);
        else domainPool.add(domain = new ObjectArrayList<>());
        domainCursor++;
        domain.clear();
        return domain;
    }

    List<IGrid> grids() {
        if (gridsCache == null) {
            gridsCache = new ObjectArrayList<>();
            for (var ledger : partLedgers) {
                long mask = ledger.liveMask();
                while (mask != 0) {
                    int bit = Long.numberOfTrailingZeros(mask);
                    mask &= mask - 1;
                    var e = ledger.entry(bit);
                    if (e == null) continue;
                    if (e.grid != null && !gridsCache.contains(e.grid)) gridsCache.add(e.grid);
                }
            }
        }
        return gridsCache;
    }
}
