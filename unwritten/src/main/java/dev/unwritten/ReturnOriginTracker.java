package dev.unwritten;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Holds dimension-entry origins until the matching successful dimension-change event.
 * A capture survives normal server ticks but expires after a bounded interval if a
 * cancelled third-party transfer never produces a matching dimension-change event.
 */
final class ReturnOriginTracker {
    static final int CAPTURE_TTL_TICKS = 200;
    private record Pending(String from, String to, PlayerHistory.ReturnAnchor anchor, long expiresAt) {}
    private long clock;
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
        pending.compute(playerId, (id, old) -> old != null && old.from().equals(from) && old.to().equals(to)
                ? old : new Pending(from, to, anchor, clock + CAPTURE_TTL_TICKS));
    }

    boolean commit(UUID playerId, String from, String to, PlayerHistory history) {
        Pending entry = pending.remove(playerId);
        return entry != null
                && entry.from().equals(from)
                && entry.to().equals(to)
                && history.rememberReturnAnchor(entry.anchor());
    }

    void tick() {
        clock++;
        pending.values().removeIf(entry -> entry.expiresAt() <= clock);
    }

    void discard(UUID playerId) {
        pending.remove(playerId);
    }

    void clear() {
        pending.clear();
        clock = 0;
    }

    int pendingCount() {
        return pending.size();
    }
}
