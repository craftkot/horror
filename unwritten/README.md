# The Unwritten
Original adaptive horror mod for Minecraft 26.3, NeoForge 26.3.0.118, Java 25. Existing 1.20.1 modpack files are untouched.

## Implemented code
- Per-player director with tension, karma-dependent event probability and cooldowns.
- Separate atmospheric layer: occasional private footstep echoes along remembered routes in familiar areas, with a bounded per-world local save and independent cooldown. No remote tracking or gameplay changes.
- Bounded region visit history and per-world, per-player versioned state files under unwritten/. Periodic, disconnect and shutdown saves.
- Data-pack registered Help and Sacrifice story dimensions with a safe spawn manager, story-triggered transitions and distinct horror-pressure tuning.
- Karma changes from killing monsters (+1), passive land or water creatures (-3).
- Targeted spatial sounds and private apparitions rendered with the original Watcher model, plus a dedicated registered Stalker mob for bounded server-side chase encounters.
- Private temporary obsidian apparition restored from authoritative world state, without changing actual blocks.

## Model and asset provenance
- The social mimic uses Minecraft's vanilla player renderer, source player's skin and equipment data; this is intentional because it impersonates a real player.
- The Stalker and distant apparitions use the **original Watcher model, texture, glow layers and animations from Alex's Caves**, through the 26.3 NeoForge continuation **Alex's Caves Continued 1.1.3**. The project does not copy or repackage those assets; it uses the source mod's renderer at runtime.
- Required runtime dependencies: [Alex's Caves Continued](https://modrinth.com/mod/alexs-caves-continued) (LGPL-3.0) and [CodxLib](https://modrinth.com/mod/codxlib) (required by Alex's Caves Continued). Install the NeoForge 26.3 builds on both server and clients. A small compatibility mixin maps Alex's Caves 1.1.3's removed `ModConfig.Type.COMMON` reference to NeoForge 26.3's equivalent `LOCAL`; it does not patch or repackage the dependency.
- The source model is a Watcher, not a bespoke Stalker design. The Unwritten AI owns its movement/chase; the original Watcher possession mechanic is explicitly disabled in this adapter.
- The Broken Script and The Stalker Horror assets are not copied: their published asset terms do not grant unrestricted reuse. A compatible source model is used instead.

## Verification
- CI compiles the mod and runs standalone policy tests.
- The dedicated-server job boots Minecraft 26.3, verifies both story dimensions and safe arrival surfaces, and tests journal recovery after a server restart.
- The two-client in-world test verifies social projection, TAB isolation, synthetic identity cleanup and the Stalker entity lifecycle. The external Watcher renderer must also pass the client smoke test before this model integration is considered complete.
- Real-world gameplay, Essential-authenticated friends and third-party claim-mod compatibility still need runtime verification.

## Build
From repository root: `gradle -p unwritten build` (Gradle 9.2.1, JDK 25).

## Language / Язык
The mod uses each client's Minecraft language setting. English and Russian are included; players can use different languages in the same world. Русский: Настройки → Язык → Русский. Сюжет, сообщения, ложные личные сообщения, субтитры и названия существ переведены; имена игроков и команды не изменяются. Alex's Caves and CodxLib provide their own translations.
