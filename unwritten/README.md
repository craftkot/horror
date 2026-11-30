# The Unwritten
Original standalone adaptive horror mod for Minecraft 26.3, NeoForge 26.3.0.118, Java 25. Existing modpack files are untouched.
## Implemented code
- Per-player director with tension, karma-dependent event probability and cooldowns.
- Separate atmospheric layer: occasional private footstep echoes along remembered routes in familiar areas, with a bounded per-world local save and independent cooldown. No remote tracking or gameplay changes.
- Bounded region visit history and per-world, per-player versioned state files under unwritten/. Periodic, disconnect and shutdown saves.
- Data-pack registered Help and Sacrifice story dimensions with a safe spawn manager, story-triggered transitions and distinct horror-pressure tuning.
- Karma changes from killing monsters (+1), passive land or water creatures (-3).
- Targeted spatial sounds, a temporary client-only watcher using a vanilla enderman placeholder, and a dedicated registered Stalker mob for bounded server-side chase encounters, with its own generated pixel-art texture (the base model is still a husk).
- Private temporary obsidian apparition restored from authoritative world state, without changing actual blocks.
## Verification
- CI is configured to compile the mod and run 24 standalone policy tests.
- The dedicated-server job boots Minecraft 26.3, verifies both story dimensions and safe arrival surfaces (creating a themed emergency platform only when a seed has no natural safe spawn), and simulates an interrupted block placement across a server restart to test journal recovery.
- Seven required GameTests passed on f1f0f9f, covering Stalker, both shrines, refusal to overwrite water, landing safety, and return of a server-side mock player. A dedicated-server test on the same commit also passed the real Help/Sacrifice route and independent Nether/Overworld origins for two memory-connected ServerPlayers. A new optional shrine-trial integration is awaiting CI.
- The latest workflow run must confirm the GameTestServer compatibility guard and the dedicated-server integration checks.
- Client rendering, a real in-game death/reconnect cycle and third-party claim-mod compatibility still need runtime verification.
- Help uses an amplified custom forest biome and custom podzol surface. Sacrifice uses upper floating islands plus a second sparse lower island belt, a custom ash biome and a void-start arrival platform. Procedural deepslate shrines and basalt altars appear on suitable flat surfaces, with biome-specific jigsaw shrine/altar sets; the Help biome no longer opts into vanilla structure sets. Larger multi-piece NBT templates remain future work.
## Build
From repository root: gradle -p unwritten build (Gradle 9.2.1, JDK 25). CI uploads the JAR only on success.
