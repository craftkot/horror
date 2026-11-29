# The Unwritten — engineering roadmap

Target: Minecraft 26.3, NeoForge 26.3.0.118, Java 25  
Active development branch: `the-unwritten-26.3`

## Implemented and CI-checked

- Per-player horror director, karma, progression and bounded persistent state, with lower tension scaling in Help and stronger pressure in Sacrifice.
- Watcher apparitions, Null presence/whispers and a provisional chase adapter.
- Mineshaft and ore-triggered encounter conditions.
- Fake-player mimic movement and a synthetic player-profile rendering path.
- Reversible fake join/leave and client-only TAB presentation.
- Targeted clock anomalies with restoration.
- Help corridor placement and Sacrifice-inspired altar/dialogue.
- Persisted player history, bed memory and atomic player-state files.
- Versioned return-anchor data with validation, migration from history formats v1/v2, first-origin-wins semantics and consume-only-after-success policy.
- Automatic pre-travel origin capture committed only after successful entry into an `unwritten:` dimension; safe return command with temporary chunk tickets, collision/border/build-height/fluid/player checks, orientation restoration, auto-recovery on login/respawn, and cleanup on logout/server stop.
- Custom 26.3 Help biome and amplified terrain with a podzol/dirt material rule, dark forest vegetation, cave ambience and additive structure tags.
- Custom 26.3 Sacrifice biome and floating-islands terrain with soul-soil/blackstone/basalt material rules, ash ambience, a void-start platform and procedural altar landmarks.
- Procedural 5×5 deepslate shrines in Help and basalt/blackstone altars in Sacrifice; generation is chunk-local, flat-surface-only and never carves or replaces terrain.
- Safe asynchronous spawn search, temporary chunk tickets, admin entry commands, and story transitions after Help and Sacrifice sequences.
- Dedicated-server CI generates arrival chunks, verifies each dimension's fixed biome and confirms a safe landing surface at startup.
- Sacrifice's ritual completion flag is committed only after a successful dimension transfer.

## In progress / not yet integrated

- Test live recovery after death/disconnect/server restart and a missing destination dimension in a dedicated server.
- Custom Help and Sacrifice jigsaw structure sets now generate the mod's procedural shrine pieces; vanilla structure eligibility has been removed from the custom Help biome.
- Expand the initial single-piece shrine sets into multi-piece bespoke structure pools with tested NBT templates and biome-specific variation.
- Structure placement checks `mayInteract` for every block before and during placement; test compatibility with common claim mods and add a crash-safe placement journal.
- Replace temporary husk/chase proxies with custom entities, models, animation and sounds.
- Optional Essential integration through a supported, local opt-in API.
- Multiplayer runtime smoke tests.

## Verification boundaries

Green CI confirms compilation, standalone Java policy tests, JSON validation, actual chunk generation in both dimensions, expected biome IDs and safe arrival surfaces. It does not exercise a real player's teleport/return flow, death recovery, client rendering or multiplayer behavior.
