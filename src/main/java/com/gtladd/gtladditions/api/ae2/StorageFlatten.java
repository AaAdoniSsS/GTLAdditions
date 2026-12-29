package com.gtladd.gtladditions.api.ae2;

import appeng.api.storage.MEStorage;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicLong;

public final class StorageFlatten {

    public record Entry(MEStorage storage, @Nullable IMEStorageFilter gate) {}

    static final AtomicLong TOPOLOGY_VERSION = new AtomicLong();

    public static void invalidateTopology() {
        TOPOLOGY_VERSION.incrementAndGet();
    }

    Entry[] entries;
    long version;

    StorageFlatten(Entry[] entries) {
        this.entries = entries;
        this.version = TOPOLOGY_VERSION.get();
    }

    public boolean isUpToDate() {
        return this.version == TOPOLOGY_VERSION.get();
    }

    public int size() {
        return this.entries.length;
    }

    public Entry get(int index) {
        return this.entries[index];
    }

    public static StorageFlatten reBuild(IMEStorageNode root, StorageFlatten flatten) {
        var out = new ObjectArrayList<Entry>();
        var queue = new ArrayDeque<Entry>();
        var children = new ObjectArrayList<MEStorage>();
        var visited = new ReferenceOpenHashSet<IMEStorageNode>(4);
        visited.add(root);

        root.collectChildStorages(children);
        for (var child : children) if (child != null && !child.getClass().getName().contains("CraftingServiceStorage")) queue.add(new Entry(child, null));

        while (!queue.isEmpty()) {
            var pending = queue.poll();
            var storage = pending.storage();

            var gate = pending.gate();
            if (storage instanceof IMEStorageFilter filter) gate = IMEStorageFilter.and(gate, filter);

            if (storage instanceof IMEStorageNode node) {
                if (!visited.add(node)) continue;
                children.clear();
                node.collectChildStorages(children);
                for (var child : children) if (child != null) queue.add(new Entry(child, gate));
                continue;
            }
            out.add(new Entry(storage, gate));
        }

        if (flatten == null) flatten = new StorageFlatten(out.toArray(Entry[]::new));
        else {
            flatten.entries = out.toArray(Entry[]::new);
            flatten.version = TOPOLOGY_VERSION.get();
        }

        return flatten;
    }
}
