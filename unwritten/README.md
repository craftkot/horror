# The Unwritten

Original standalone adaptive horror mod for Minecraft 26.3, NeoForge 26.3.0.118 and Java 25. Existing modpack files are untouched.

## Implemented code

- Per-player horror director with tension, karma-dependent event probability and cooldowns.
- Separate atmospheric layer: private footstep echoes along remembered routes in familiar areas, with bounded per-world local history and independent cooldowns.
- Versioned per-player state files under `unwritten/`, with periodic, disconnect and shutdown saves.
- Data-pack registered Help and Sacrifice story dimensions, safe arrival handling, story transitions and distinct pressure tuning.
- Karma changes from monster kills (+1) and passive land/water creature kills (-3).
- Targeted spatial sounds, a temporary client-only watcher, and a dedicated registered Stalker mob for bounded server-side chase encounters.
- Private temporary world apparitions restored from authoritative world state without changing actual blocks.
- Viewer-scoped social anomalies: fake joins, fake departures, synthetic player projections, staged mimics, donor-skin binding and cleanup that never changes real server membership.
- Optional Essential friend aliases for fake joins. Essential is client-only and optional; no Essential dependency is required on the dedicated server.

## Verification

- CI compiles the mod and runs 27 standalone Java checks, including social-alias validation and the reflection-only Essential bridge.
- Dedicated-server CI verifies both story dimensions, safe arrival surfaces, interrupted structure-placement recovery, registered structures, shrine trials, co-op and story progression.
- Dedicated-server integration exercises actual `ServerPlayer` login/logout and death/respawn events, independent story return anchors, vanilla-death isolation, and story-death recovery that survives immediate logout and a fresh login in the vanilla anchor dimension. It also verifies synthetic TAB/entity cleanup after respawn, social request validation, timeout fallback and unchanged real player membership.
- Two-client in-world CI connects two actual Minecraft clients to one local server. It verifies Stalker world rendering, distinct co-op cues, viewer-private fake join/departure, shared synthetic identity, donor skin, actual client-to-server friend-alias response, fallback when Essential is absent, cleanup and no cross-client leakage.
- Client smoke verifies the renderer bootstrap. Latest verified run: [Minecraft build](https://github.com/craftkot/horror/actions/runs/46786701216), [two-client in-world test](https://github.com/craftkot/horror/actions/runs/46786701324), [client smoke](https://github.com/craftkot/horror/actions/runs/46786701519), [core tests](https://github.com/craftkot/horror/actions/runs/46786701282).
- Essential's current API shape was checked against its source and the bridge is tested with API-shaped mocks. The CI does not install or authenticate a real Essential client, so live friend-name resolution with Essential installed still needs a manual in-game check. API mismatch, missing friends or lookup failure safely fall back to fictional aliases.
- Third-party claim-mod compatibility and full animation fidelity still need manual playtesting.

Help uses an amplified custom forest biome and custom podzol surface. Sacrifice uses upper floating islands plus a sparse lower island belt, a custom ash biome and a void-start arrival platform. Procedural deepslate shrines and basalt altars appear on suitable surfaces, with biome-specific jigsaw sets. Native multi-piece NBT archive and crypt templates supplement the procedural shrines; dedicated CI validates direct jigsaw assembly and registered structure placement.

## Build

From repository root: `gradle -p unwritten build` (Gradle 9.2.1, JDK 25). CI uploads the JAR only on success.

## Model asset policy

The vanilla-player mimic uses the vanilla player renderer, source player skin and equipment data. The Stalker still has a temporary in-project model; do not extend or replace it with invented creature geometry. The original source mod assets are not present in this repository, and The Broken Script targets Minecraft 1.21.1 while this port targets 26.3. Integrating an original model requires inspecting the exact source asset, its license/permission and a compatible 26.3 rendering adapter. Do not copy or redistribute ARR assets into this repository without permission.
