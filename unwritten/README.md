# The Unwritten
Original standalone adaptive horror mod for Minecraft 26.3, NeoForge 26.3.0.118, Java 25. Existing modpack files are untouched.

## Implemented code
- Per-player director with tension, karma-dependent event probability and cooldowns.
- Separate atmospheric layer: occasional private footstep echoes along remembered routes in familiar areas, with a bounded per-world local save and independent cooldown. No remote tracking or gameplay changes.
- Bounded region visit history and per-world, per-player versioned state files under unwritten/. Periodic, disconnect and shutdown saves.
- Data-pack registered Help and Sacrifice story dimensions with a safe spawn manager, story-triggered transitions and distinct horror-pressure tuning.
- Karma changes from killing monsters (+1), passive land or water creatures (-3).
- Targeted spatial sounds, a temporary client-only watcher using a vanilla enderman placeholder, and a dedicated registered Stalker mob for bounded server-side chase encounters. The Stalker currently uses the vanilla Husk model and texture as an explicit fallback; it no longer ships invented creature geometry or a generated custom texture.
- Private temporary obsidian apparition restored from authoritative world state, without changing actual blocks.

## Model and asset policy
- The social mimic uses Minecraft's vanilla player renderer, source player's skin and equipment data.
- The Stalker uses Minecraft's vanilla Husk model/texture as a temporary compatibility fallback.
- The project is based on mechanics and design references from existing horror mods, but source model assets are not automatically reusable. The Broken Script explicitly prohibits reusing its entity models/textures without permission; The Stalker Horror is marked All Rights Reserved. Their published builds target older Minecraft versions (1.20.1 Forge / 1.21.1 NeoForge), not this 26.3 NeoForge port.
- Do not extract, copy, embed, or redistribute those models/textures without written permission. A future original model integration must have explicit asset permission or a compatible permissively licensed source mod, plus a 26.3 renderer adapter.
- The temporary fallback is intentionally honest and compatible; it is not represented as an original horror-mod model.

## Verification
- CI is configured to compile the mod and run standalone policy tests.
- The dedicated-server job boots Minecraft 26.3, verifies both story dimensions and safe arrival surfaces (creating a themed emergency platform only when a seed has no natural safe spawn), and simulates an interrupted block placement across a server restart to test journal recovery.
- Client rendering, a real in-game death/reconnect cycle and third-party claim-mod compatibility still need runtime verification.
- Help uses an amplified custom forest biome and custom podzol surface. Sacrifice uses upper floating islands plus a second sparse lower island belt, a custom ash biome and a void-start arrival platform. Procedural deepslate shrines and basalt altars appear on suitable flat surfaces, with biome-specific jigsaw shrine/altar sets; the Help biome no longer opts into vanilla structure sets. Native multi-piece NBT archive and crypt templates supplement the procedural shrines; dedicated CI validates both direct jigsaw assembly and registered structure placement.

## Build
From repository root: `gradle -p unwritten build` (Gradle 9.2.1, JDK 25).
