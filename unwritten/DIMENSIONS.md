# Story dimensions

The mod contributes two data-pack dimensions and verifies both are available on the server's `ServerStartedEvent`.

## Help — `unwritten:help`
- Custom `unwritten:help` biome with a dark forest palette, cave ambience, ash motes, vanilla forest vegetation and hostiles. Uses the 26.3 amplified terrain preset with a custom podzol/dirt surface rule.
- Overworld dimension renderer with custom fog/sky colors, skylight and low ambient light.
- The Help narrative sequence enters this dimension after its 600-tick sequence finishes.

## Sacrifice — `unwritten:sacrifice`
- Custom `unwritten:sacrifice` biome with ash ambience, soul-sand-valley audio, Nether-themed features and a curated hostile spawn list. Uses 26.3 floating-islands terrain with an additional sparse lower island band (roughly Y=16–120) and a custom soul-soil/blackstone/basalt material rule.
- Overworld renderer with blood-red fog/sky colors, skylight and low ambient light.
- The altar dialogue enters this dimension after its 1200-tick sequence finishes.

## Arrival and recovery
- Both dimensions are data-pack registered; no static Java registry mutation is needed.
- The server pre-generates the four chunks covering the arrival search in each dimension, verifies the fixed biome, and checks for a safe landing surface. Startup fails loudly if any check fails.
- Entry loads the spawn area using a temporary chunk ticket and searches a bounded radius for a safe surface position.
- Landing rejects fluids, collision, non-sturdy floors, out-of-bounds positions, unloaded chunks and occupied player hitboxes.
- Failed entry leaves the player in the source dimension and does not create a return anchor.
- Successful entry passes through the return manager's pre-travel event, which saves the first non-mod origin. Help-to-Sacrifice progression does not overwrite that origin.
- `/unwritten enter help` and `/unwritten enter sacrifice` are operator-only test commands. `/unwritten return` remains available to a player holding a saved anchor.

## Current limitations
Help is an amplified mountain forest with mineshaft, ancient-city, trial-chamber and ruined-portal biome eligibility. Sacrifice is a floating-island wasteland with bastion, fortress, fossil and Nether-portal eligibility. Both biomes also generate chunk-local 5×5 landmarks away from the spawn safety area: a deepslate watch shrine in Help and a basalt/blackstone altar in Sacrifice. Vanilla structure sets are reused through additive biome tags; larger multi-piece structure templates and portal blocks remain future work. Both dimensions pre-generate their arrival chunks at server startup and fail fast if their biome or safe landing surface is missing.
