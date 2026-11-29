# The Unwritten — engineering roadmap

Target: Minecraft 26.3, NeoForge 26.3.0.118, Java 25  
Active development branch: `the-unwritten-26.3`

## Implemented and CI-checked

- Per-player horror director, karma, progression and bounded persistent state.
- Watcher apparitions, Null presence/whispers and a provisional chase adapter.
- Mineshaft and ore-triggered encounter conditions.
- Fake-player mimic movement and a synthetic player-profile rendering path.
- Reversible fake join/leave and client-only TAB presentation.
- Targeted clock anomalies with restoration.
- Help corridor placement and Sacrifice-inspired altar/dialogue.
- Persisted player history, bed memory and atomic player-state files.
- **This iteration:** versioned return-anchor data with validation, migration from history formats v1/v2, first-origin-wins semantics and consume-only-after-success policy.

## In progress / not yet integrated

- Capture a return anchor automatically when entering a mod-owned dimension.
- Implement actual Help and Sacrifice dimension registrations and safe spawn/return.
- Validate destination build height, collision, border and loaded-chunk policy in the game adapter.
- Recover pending returns after death, disconnect, server restart or a missing destination dimension.
- Protect structure placement against claims/protection mods and improve crash-safe placement.
- Replace temporary husk/chase proxies with custom entities, models, animation and sounds.
- Optional Essential integration through a supported, local opt-in API.
- Dedicated-server and multiplayer runtime smoke tests.

## Verification boundaries

Green CI confirms compilation and the standalone Java policy tests only. It does not prove that the mod was launched in a real Minecraft client/server, that custom dimensions work, or that player rendering is visually correct.
