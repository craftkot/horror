# Dimension return trips

- A pre-travel event records the exact source position and rotation only when entering an `unwritten:` dimension from outside the mod.
- The anchor is committed only after a successful dimension change. Mod-initiated entry also explicitly stages the origin immediately before teleport and commits it after confirmed success, so it does not depend exclusively on the event callback.
- Pending external-origin captures survive server ticks but expire after 200 ticks; canceled attempts, logout and shutdown cannot leave an indefinite stale capture. Mod-initiated entries discard prior uncommitted attempts and clean up on failure.
- The tracker has standalone tests for 200 simulated server ticks, exact event matching, mismatched destinations, duplicate event notifications, stale-capture cleanup, nested story travel, logout cleanup, shutdown cleanup and two-player isolation.
- First origin wins; Help-to-Sacrifice transitions do not overwrite the original world.
- `/unwritten return` returns to the saved origin. `/unwritten return mark` is an operator-only, self-only manual marker for testing and recovery; it never replaces an existing anchor.
- A temporary PORTAL chunk ticket loads the origin area. The manager waits up to 100 server ticks. Entry and return share a reference-counted lease pool so finishing one player's request does not release another player's request for the same dimension and chunk. The underlying vanilla ticket type remains PORTAL; interactions with external portal-ticket users have not been independently verified.
- Landing search checks a four-block radius and vertical offsets, loaded chunks, world border, build height, sturdy floor, standing-player clearance, fluids, hazardous blocks and other players. The same validator is used for story entry, return and startup. Pending transfers stop on death, and every waiting branch is bounded by the 100-tick timeout.
- The original yaw and pitch are restored. The anchor is consumed only after a successful teleport.
- The durable anchor survives logout and restart. In-flight chunk tickets are recreated on login.
- Logging in or respawning inside an `unwritten:` dimension triggers deferred recovery after the player is alive and registered. Death inside a story dimension is tracked via the clone event: even if vanilla respawns the player in the original dimension, the manager attempts to restore their saved coordinates rather than silently discarding the anchor. Ordinary login in the anchor dimension does not consume an anchor or trigger teleportation. Missing dimensions and unsafe positions preserve the anchor.
- Logout saves the player's state and cancels temporary tickets. Server stop releases all tickets.

The Sacrifice story completion flag is set only by a successful dimension-transfer callback; a failed/unsafe/timeout arrival does not permanently consume the ritual.

## Dedicated-server integration

The development-only command `unwritten_ci_roundtrip` is registered only with TestFramework present, non-production mode and the explicit `unwritten.storyIntegrationTest` JVM flag. CI runs it in a separate disposable world using two real ServerPlayer objects and memory connections, exercising both custom dimensions, first-origin persistence on disk, independent Nether/Overworld returns, nonoverlapping arrival positions and restored position/rotation. A passing run is required before counting these scenarios as verified. This is a server-side integration test, not a real graphical-client test.

## In-game integration checklist

These scenarios cannot be truthfully marked verified by the isolated GameTestServer because it has no real player and only creates its test Overworld. Run them on a disposable dedicated-server world with the built mod installed:

1. Player A starts in the Overworld, records coordinates and view rotation, then enters Help with the story transition or operator command.
2. Player A moves around in Help, enters Sacrifice, then uses `/unwritten return`; the first Overworld origin and rotation must be restored.
3. Player B starts in the Nether, enters Sacrifice, and returns; Player B must return to the Nether without affecting Player A's anchor.
4. Player A enters Help, logs out while inside, restarts the server, and logs back in; recovery must return them to the saved origin.
5. Repeat with death/respawn inside Help and Sacrifice, including a bed placed inside a story dimension.
6. Block the saved landing area with solid blocks or fluids; return must choose a nearby safe position or fail without consuming the anchor.
7. Disconnect during a pending chunk load; the ticket must be released and the anchor must remain available after reconnect.

Record server logs and exact source/destination coordinates for each run before declaring full player-level integration complete.

No blocks, items or player inventory are modified during return. The companion dimension manager registers `unwritten:help` and `unwritten:sacrifice`; `/unwritten enter help` and `/unwritten enter sacrifice` are operator-only test commands, while story sequences also initiate their respective transitions. The current isolated GameTestServer suite does not exercise a player dimension round-trip: it registers Stalker, shrine layout, landing safety and same-dimension return-manager tests with a server-side mock player. The mock-player test checks rejection of blocked return sites, anchor retention, exact position/rotation restoration and successful anchor consumption; it does not establish client or story-dimension round-trip behavior. A dedicated-server boot checks dimension availability and safe arrival surfaces. Core tests verify per-player UUID persistence, independent anchor lifecycles and pending-origin retention across ticks. Real-player round-trip, simultaneous two-player server travel and death/respawn recovery still require an in-game integration test.

## Reconnect integration segment
The isolated `unwritten-recovery-integration` branch adds a development-only server command that removes two actual ServerPlayer instances via PlayerList (firing logout), creates fresh instances with the same UUIDs and fires actual login events via placeNewPlayer, and checks the live return manager restores two independent persisted origins and does not repeat consumed returns. Memory connections and explicit saved-dimension fixtures are used; full remote-client handshake and vanilla player-data deserialization are outside this test. Dedicated CI passed on d55ec32; real remote-client handshake remains outside the test.

## Optional companion travel
When a story-driven transition succeeds, eligible survival players within 16 blocks of the departure point receive a private invitation. `/unwritten follow` is non-admin and voluntary; it works for 90 seconds, only from the same dimension and near that departure point while the leader is still in the destination. Each traveler uses normal safe arrival and an independent return anchor. Followers do not generate additional invitations; admin entry does not invite. No real player is forced to move. Dedicated integration covers refusal without invitation, distance, successful following, exact independent return, expiry and a departed leader. CI pending.

## Death recovery integration
A separate development-only dedicated-server test kills two survival ServerPlayers in Help and Sacrifice through the vanilla damage path, handles their normal respawn requests, verifies new living player instances, and checks exact independent returns to their persisted Overworld and Nether origins. The memory transport is still used; graphical death-screen interaction is not tested. CI pending.
