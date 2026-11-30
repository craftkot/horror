package dev.unwritten;

import java.util.UUID;

public final class ReturnOriginTrackerTest {
    public static void main(String[] args) {
        var tracker = new ReturnOriginTracker();
        var aliceId = UUID.randomUUID();
        var bobId = UUID.randomUUID();
        var alice = new PlayerHistory();
        var bob = new PlayerHistory();
        var aliceOrigin = new PlayerHistory.ReturnAnchor("minecraft:overworld", 12.5, 70, -8.5, 90, 0);
        var bobOrigin = new PlayerHistory.ReturnAnchor("minecraft:the_nether", -44.25, 32, 91.75, -45, 15);

        tracker.stage(aliceId, "minecraft:overworld", "unwritten:help", aliceOrigin, false);
        tracker.stage(bobId, "minecraft:the_nether", "unwritten:sacrifice", bobOrigin, false);
        check(tracker.pendingCount() == 2, "independent pending captures");

        // Duplicate entry notifications must not replace the first exact origin.
        var duplicateOrigin = new PlayerHistory.ReturnAnchor("minecraft:overworld", 999, 80, 999, 0, 0);
        tracker.stage(aliceId, "minecraft:overworld", "unwritten:help", duplicateOrigin, false);
        check(tracker.pendingCount() == 2, "duplicate capture does not add another player entry");

        for (int tick = 1; tick < ReturnOriginTracker.CAPTURE_TTL_TICKS; tick++) {
            tracker.tick();
            check(tracker.pendingCount() == 2, "pending captures survive server tick " + tick);
        }

        check(!tracker.commit(aliceId, "minecraft:overworld", "unwritten:sacrifice", alice),
                "mismatched destination must not commit");
        check(alice.returnAnchor().isEmpty(), "mismatched callback leaves history untouched");
        check(tracker.pendingCount() == 1, "mismatched callback consumes only its stale pending entry");

        tracker.stage(aliceId, "minecraft:overworld", "unwritten:help", aliceOrigin, false);
        tracker.stage(aliceId, "minecraft:overworld", "unwritten:help", duplicateOrigin, false);
        check(tracker.commit(aliceId, "minecraft:overworld", "unwritten:help", alice),
                "first capture remains committable after duplicate event");
        check(alice.returnAnchor().orElseThrow().equals(aliceOrigin),
                "duplicate event cannot overwrite the first exact origin");
        check(bob.returnAnchor().isEmpty(), "bob has not committed before his own callback");
        check(tracker.commit(bobId, "minecraft:the_nether", "unwritten:sacrifice", bob),
                "bob callback commits independently");
        check(bob.returnAnchor().orElseThrow().equals(bobOrigin), "bob exact origin persisted");
        check(tracker.pendingCount() == 0, "all matching captures consumed");

        // Nested story-dimension travel must not replace the first origin.
        tracker.stage(aliceId, "unwritten:help", "unwritten:sacrifice",
                new PlayerHistory.ReturnAnchor("unwritten:help", 0, 64, 0, 0, 0), true);
        check(tracker.pendingCount() == 0, "nested travel cannot stage a replacement");

        tracker.stage(aliceId, "minecraft:overworld", "unwritten:help", aliceOrigin, false);
        check(tracker.pendingCount() == 1, "fresh pending capture staged");
        tracker.stage(aliceId, "minecraft:overworld", "unwritten:help", aliceOrigin, true);
        check(tracker.pendingCount() == 0, "existing manual/recovered anchor discards stale capture");

        tracker.stage(aliceId, "minecraft:overworld", "unwritten:help", aliceOrigin, false);
        tracker.discard(aliceId);
        check(tracker.pendingCount() == 0, "logout discards pending capture");

        tracker.stage(aliceId, "minecraft:overworld", "unwritten:help", aliceOrigin, false);
        tracker.clear();
        check(tracker.pendingCount() == 0, "shutdown clears pending captures");

        var retry = new PlayerHistory();
        tracker.stage(aliceId, "minecraft:overworld", "unwritten:help", aliceOrigin, false);
        for (int tick = 0; tick < ReturnOriginTracker.CAPTURE_TTL_TICKS; tick++) tracker.tick();
        check(tracker.pendingCount() == 0, "abandoned external request expires");
        tracker.stage(aliceId, "minecraft:overworld", "unwritten:help", duplicateOrigin, false);
        check(tracker.commit(aliceId, "minecraft:overworld", "unwritten:help", retry), "retry commits after expiry");
        check(retry.returnAnchor().orElseThrow().equals(duplicateOrigin), "retry captures fresh origin");

        var switched = new PlayerHistory();
        tracker.stage(aliceId, "minecraft:overworld", "unwritten:help", aliceOrigin, false);
        tracker.stage(aliceId, "minecraft:overworld", "unwritten:sacrifice", duplicateOrigin, false);
        check(tracker.commit(aliceId, "minecraft:overworld", "unwritten:sacrifice", switched),
                "new destination replaces an abandoned pending request");
        check(switched.returnAnchor().orElseThrow().equals(duplicateOrigin), "new target captures fresh origin");
    }

    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }
}
