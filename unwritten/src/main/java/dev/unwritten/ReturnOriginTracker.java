package dev.unwritten;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Holds dimension-entry origins until the matching successful dimension-change event.
 * This is intentionally independent of the server tick loop: a travel request may span
 * ticks, and only the corresponding event, logout, or shutdown may consume the pending entry.
 */
final class ReturnOriginTracker {
    private record Pending(String from, String to, PlayerHistory.ReturnAnchor anchor) {}
    private final Map<UUID, Pending> pending = new HashMap<>();

    void stage(UUID playerId, String from, String to, PlayerHistory.ReturnAnchor anchor,
               boolean alreadyHasAnchor) {
        if (alreadyHasAnchor) {
            // A manual or recovered anchor supersedes any abandoned in-flight capture.
            pending.remove(playerId);
            return;
        }
        if (!ReturnAnchorPolicy.shouldCapture(from, to)) return;
        // The first external origin wins even if a duplicate travel event arrives
        // before the matching dimension-change callback is delivered.
        pending.putIfAbsent(playerId, new Pending(from, to, anchor));
    }

    boolean commit(UUID playerId, String from, String to, PlayerHistory history) {
        Pending entry = pending.remove(playerId);
        return entry != null
                && entry.from().equals(from)
                && entry.to().equals(to)
                && history.rememberReturnAnchor(entry.anchor());
    }

    void discard(UUID playerId) {
        pending.remove(playerId);
    }

    void clear() {
        pending.clear();
    }

    int pendingCount() {
        return pending.size();
    }
}
