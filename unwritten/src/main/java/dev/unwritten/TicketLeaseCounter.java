package dev.unwritten;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Server-thread reference counting for shared chunk requests. */
final class TicketLeaseCounter<K> {
    private final Map<K, Integer> counts = new HashMap<>();
    private final Consumer<K> add, remove;

    TicketLeaseCounter(Consumer<K> add, Consumer<K> remove) {
        this.add = add;
        this.remove = remove;
    }

    void acquire(K key) {
        int count = counts.getOrDefault(key, 0);
        // Refresh the underlying timed ticket even for an overlapping request.
        add.accept(key);
        counts.put(key, count + 1);
    }

    void release(K key) {
        Integer count = counts.get(key);
        if (count == null) return;
        if (count == 1) {
            remove.accept(key);
            counts.remove(key);
        } else counts.put(key, count - 1);
    }

    int count(K key) { return counts.getOrDefault(key, 0); }
}
