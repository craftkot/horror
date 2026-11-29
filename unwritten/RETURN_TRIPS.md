# Dimension return trips

- A pre-travel event records the exact source position and rotation only when entering an `unwritten:` dimension from outside the mod.
- The anchor is committed only after `PlayerChangedDimensionEvent` confirms the transfer.
- First origin wins; Help-to-Sacrifice transitions do not overwrite the original world.
- `/unwritten return` returns to the saved origin. `/unwritten return mark` is a self-only manual marker for testing and recovery; it never replaces an existing anchor.
- A temporary PORTAL chunk ticket loads the origin area. The manager waits up to 100 server ticks and then releases the ticket.
- Landing search checks a four-block radius and vertical offsets, loaded chunks, world border, build height, sturdy floor, head/feet collision, fluids and other players.
- The original yaw and pitch are restored. The anchor is consumed only after a successful teleport.
- The durable anchor survives logout and restart. In-flight chunk tickets are recreated on login.
- Logging in or respawning inside an `unwritten:` dimension triggers automatic recovery. Missing dimensions and unsafe positions preserve the anchor.
- Logout saves the player's state and cancels temporary tickets. Server stop releases all tickets.

The Sacrifice story completion flag is set only by a successful dimension-transfer callback; a failed/unsafe/timeout arrival does not permanently consume the ritual.

No blocks, items or player inventory are modified during return. The companion dimension manager registers `unwritten:help` and `unwritten:sacrifice`; `/unwritten enter help` and `/unwritten enter sacrifice` are operator-only test commands, while story sequences also initiate their respective transitions. The GameTest suite now exercises a mock server player entering Help through the real travel manager and returning to the exact original position, plus two-player anchor isolation. The new GameTests are awaiting CI execution. Death/respawn recovery still needs a dedicated runtime test.
