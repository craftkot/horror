# Story dimensions

The mod contributes two data-pack dimensions and verifies both are available on the server's `ServerStartedEvent`.

## Help — `unwritten:help`
- Fixed `minecraft:the_void` biome with vanilla Overworld noise settings as a stable terrain baseline.
- Overworld dimension effects, no skylight, ceiling and near-zero ambient light.
- The Help narrative sequence enters this dimension after its 600-tick sequence finishes.

## Sacrifice — `unwritten:sacrifice`
- Same stable terrain baseline and no-mob void biome.
- End dimension effects and very low ambient light.
- The altar dialogue enters this dimension after its 1200-tick sequence finishes.

## Arrival and recovery
- Both dimensions are data-pack registered; no static Java registry mutation is needed.
- The server verifies both dimension keys at startup and fails loudly if either is missing.
- Entry loads the spawn area using a temporary chunk ticket and searches a bounded radius for a safe surface position.
- Landing rejects fluids, collision, non-sturdy floors, out-of-bounds positions, unloaded chunks and occupied player hitboxes.
- Failed entry leaves the player in the source dimension and does not create a return anchor.
- Successful entry passes through the return manager's pre-travel event, which saves the first non-mod origin. Help-to-Sacrifice progression does not overwrite that origin.
- `/unwritten enter help` and `/unwritten enter sacrifice` are operator-only test commands. `/unwritten return` remains available to a player holding a saved anchor.

## Current limitations
The biome and terrain are intentionally conservative placeholders: no custom biome, structure set, portal block, custom skybox, or custom terrain noise settings are introduced in this iteration.
