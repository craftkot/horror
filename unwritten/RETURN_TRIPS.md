# Dimension return trips

- A pre-travel event records the exact source position and rotation only when entering an `unwritten:` dimension from outside the mod.
- The anchor is committed only after `PlayerChangedDimensionEvent` confirms the transfer.
- Pending origin captures are held by a tick-independent tracker until the matching dimension-change event, logout, or shutdown; they are not discarded by the periodic return tick.
- The tracker has standalone tests for 200 simulated server ticks, exact event matching, mismatched destinations, nested story travel, logout cleanup, shutdown cleanup and two-player isolation.
- First origin wins; Help-to-Sacrifice transitions do not overwrite the original world.
- `/unwritten return` returns to the saved origin. `/unwritten return mark` is a self-only manual marker for testing and recovery; it never replaces an existing anchor.
- A temporary PORTAL chunk ticket loads the origin area. The manager waits up to 100 server ticks and then releases the ticket.
- Landing search checks a four-block radius and vertical offsets, loaded chunks, world border, build height, sturdy floor, head/feet collision, fluids and other players.
- The original yaw and pitch are restored. The anchor is consumed only after a successful teleport.
- The durable anchor survives logout and restart. In-flight chunk tickets are recreated on login.
- Logging in or respawning inside an `unwritten:` dimension triggers automatic recovery. Missing dimensions and unsafe positions preserve the anchor.
- Logout saves the player's state and cancels temporary tickets. Server stop releases all tickets.

The Sacrifice story completion flag is set only by a successful dimension-transfer callback; a failed/unsafe/timeout arrival does not permanently consume the ritual.

No blocks, items or player inventory are modified during return. The companion dimension manager registers `unwritten:help` and `unwritten:sacrifice`; `/unwritten enter help` and `/unwritten enter sacrifice` are operator-only test commands, while story sequences also initiate their respective transitions. The current isolated GameTestServer suite does not exercise a player dimension round-trip: it registers the Stalker and shrine layout tests only. A dedicated-server boot checks dimension availability and safe arrival surfaces. Core tests verify per-player UUID persistence, independent anchor lifecycles and pending-origin retention across ticks. Real-player round-trip, simultaneous two-player server travel and death/respawn recovery still require an in-game integration test.
