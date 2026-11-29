# The Unwritten — engineering roadmap

Target: Minecraft 26.3, NeoForge 26.3.0.118, Java 25  
Active development branch: `the-unwritten-26.3`

## Implemented (verification varies)

- Per-player horror director, karma, progression and bounded persistent state, with lower tension scaling in Help and stronger pressure in Sacrifice.
- Watcher apparitions, Null presence/whispers and a registered Stalker chase mob with owner-bound targeting and bounded last-seen pursuit.
- Mineshaft and ore-triggered encounter conditions.
- Fake-player mimic movement and a synthetic player-profile rendering path.
- Reversible fake join/leave and client-only TAB presentation.
- Targeted clock anomalies with restoration.
- Help corridor placement and Sacrifice-inspired altar/dialogue.
- Persisted player history, bed memory and atomic player-state files.
- Versioned return-anchor data with validation, migration from history formats v1/v2, first-origin-wins semantics and consume-only-after-success policy.
- Automatic pre-travel origin capture committed only after successful entry into an `unwritten:` dimension; safe return command with temporary chunk tickets, collision/border/build-height/fluid/player checks, orientation restoration, auto-recovery on login/respawn, and cleanup on logout/server stop.
- Custom 26.3 Help biome and amplified terrain with a podzol/dirt material rule, dark forest vegetation, cave ambience and a dedicated Help shrine structure set.
- Custom 26.3 Sacrifice biome and floating-islands terrain with soul-soil/blackstone/basalt material rules, ash ambience, a void-start platform and procedural altar landmarks.
- Procedural, seeded-variant three-room deepslate shrines in Help and multi-chamber basalt/blackstone ritual courts in Sacrifice, generated through biome-specific jigsaw structure sets; generation is chunk-local, flat-surface-only and never carves or replaces terrain.
- Safe asynchronous spawn search, temporary chunk tickets, admin entry commands, and story transitions after Help and Sacrifice sequences.
- Dedicated-server CI generates arrival chunks, verifies each dimension's fixed biome and confirms a safe landing surface at startup.
- Sacrifice's ritual completion flag is committed only after a successful dimension transfer.

## In progress / not yet integrated

- Dedicated-server GameTests now exercise the login and respawn recovery callbacks with persisted return anchors; still verify a real disconnect/restart cycle and missing-destination recovery.
- Replace the current procedural feature-pool elements with hand-authored NBT templates and multi-piece jigsaw connections, retaining the biome-specific variants and safe placement rules.
- Story-structure placement checks `mayInteract` for every block and uses a two-phase versioned write-ahead journal: durable block-ID intent before placement, then final block-state confirmation after all neighbor updates. Recovery processes only the latest entry per position, preserves same-block player edits, and remains compatible with v1 journals. Verify claim-mod compatibility and test forced-crash recovery.
- A dedicated `unwritten:stalker` entity type now owns chase lifecycle and registration; its first renderer now uses a deterministic generated pixel-art texture but still reuses the vanilla husk model. Custom geometry, animation and sound assets remain in progress.
- Optional Essential integration through a supported, local opt-in API.
- GameTests authored for transient Stalker registration, Help-entry/return, Help-to-Sacrifice origin preservation, two-player anchor isolation, login/respawn recovery, and both multi-room shrine feature layouts; latest CI execution is pending.
- Client-rendering smoke test, a real in-game death/reconnect cycle, and third-party claim-mod compatibility.

## Verification boundaries

The last confirmed green CI run predates the custom jigsaw structure sets, dedicated Stalker entity, write-ahead placement journal and the new GameTests. It confirmed the earlier dimension implementation could compile and boot a dedicated server with both story dimensions loaded. The latest branch's build and test workflows are queued, so the newer changes are not yet verified. The new GameTests and crash-recovery server scenario are configured but have not reported results.
