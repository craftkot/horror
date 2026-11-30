# Story dimensions

The mod contributes two data-pack dimensions and verifies both are available on the server's `ServerStartedEvent`.

## Help — `unwritten:help`
- Custom biome `unwritten:help`, amplified Overworld-derived terrain, podzol/dirt material rules, dark-forest vegetation and cave ambience.
- No skylight, ceiling and near-zero ambient light.
- A custom `unwritten:help_shrine` jigsaw structure set selects a procedural, chunk-local three-room shrine compound. It is intentionally not registered as a vanilla mineshaft, ancient city, ruined portal or trial-chamber biome.
- The Help narrative sequence enters this dimension after its 600-tick sequence finishes.

## Sacrifice — `unwritten:sacrifice`
- Custom biome and floating-island density terrain, soul-soil/blackstone/basalt material rules and ash ambience.
- A void-start platform is generated at the dimension origin.
- A custom `unwritten:sacrifice_shrine` jigsaw structure set selects a procedural basalt/blackstone ritual court with a central altar and four pylons.
- The altar dialogue enters this dimension after its 1200-tick sequence finishes.

## Arrival and recovery
- Both dimensions are data-pack registered; no static Java registry mutation is needed.
- The server generates the arrival chunks, verifies each dimension's fixed biome and confirms a safe arrival surface. If a seed has no safe natural surface near the origin, it creates a small, dimension-themed emergency platform at the upper build range.
- Entry loads the spawn area using a temporary chunk ticket and searches a bounded radius for a safe surface position.
- Landing rejects fluids, collision, non-sturdy floors, out-of-bounds positions, unloaded chunks and occupied player hitboxes.
- Failed entry leaves the player in the source dimension and does not create a return anchor.
- Successful entry passes through the return manager's pre-travel event, which saves the first non-mod origin. Help-to-Sacrifice transitions do not overwrite that origin.
- `/unwritten enter help` and `/unwritten enter sacrifice` are operator-only test commands. `/unwritten return` remains available to a player holding a saved anchor.

## Structure implementation boundary
The procedural shrine and small-landmark pools contain one feature-pool element each. Each custom feature builds a compound inside one chunk with seeded variants. Separate archives and crypts use native multi-piece NBT jigsaws. The procedural features accept solid, air-clear sites with at most two blocks of elevation variation, adding foundations only into air above existing terrain. They preflight the complete plan and roll back partial placements if a block cannot be placed. Player-triggered Help corridors and Sacrifice altars use a disk-backed write-ahead journal; startup recovery removes only matching blocks from an interrupted placement and preserves unrelated edits.

## Shrine trials
Interact with the central marker or its lantern using an empty main hand. Help offers a 12-second sequence; Sacrifice a 20-second sequence with a threatening apparition opportunity. Stay within 14 blocks; moving away, breaking the shrine, dying or leaving cancels the trial, with no item loss or world writes. Successful completion requests safe return to the existing saved anchor; `/unwritten return` remains a fallback. Only generated-shrine geometry in the two custom dimensions qualifies. The trial is optional and per player.

Dedicated CI exercises both shrine types using the actual feature generator, server players, cancellation and staggered completion. It advances trial ticks synchronously to verify the server behavior; this is not a visual client test.

## Additional landmarks
Help memorials are smaller ruined shelters with a stone marker and three soul lanterns. Sacrifice gates are traversable basalt arches with a crying-obsidian lintel and two side markers. Each has two seeded orientations and an independent biome-specific structure set. Their five-by-five footprint fits sites that cannot hold a full shrine. Existing shrines and their return mechanics are unchanged. These remain procedural feature-pool landmarks, not NBT-based multi-piece jigsaws.

Empty-hand interaction with the memorial center or the gate's chiseled side marker (or their lanterns) reveals a persistent clue. Each type is recorded once per player; discovering both reveals a connecting line. No mandatory task, resource cost or forced dimension transfer. History format v5 adds two bounded discovery flags; older saves remain readable.

## Modular NBT landmarks
Help archives and Sacrifice crypts use original 7×5×7 NBT pieces with explicitly cleared interior and doorways, linked through native jigsaw connectors into a main room and annex. The two sets are rare and independently biome-scoped. Existing procedural shrines and their strict safety checks stay unchanged. These new structures are normal world-generation structures, not runtime placements in established bases; vanilla jigsaw generation can intersect naturally generated terrain. Template generator: `node unwritten/tools/generate-structures.mjs`. Registered structure placement and connected geometry passed dedicated CI on 0b5219f. Natural generation CI now locates both registered structures far from the manual fixtures, generates their real chunks, and verifies both markers, the connected two-block-high passage and solid walkway. First run pending. This tests discovery/geometry, not a statistically representative spawn rate.

## Optional chapter: the way home
The two memorial/gate clues and the two completed shrine trials form a persistent personal storyline. A trial is counted when its sequence completes, even if its independent safe return is obstructed. Once the player is back in the Overworld without an anchor, alone in a calm area, the three-line epilogue can play. It pauses ordinary random encounters, retries after interruption, and is recorded once only at completion. No forced travel, item loss or end to the ongoing horror. History v6 preserves v1–v5 migration.
