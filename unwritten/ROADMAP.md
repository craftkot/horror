# The Unwritten — engineering roadmap

Target: Minecraft 26.3, NeoForge 26.3.0.118, Java 25  
Active development branch: `the-unwritten-26.3`

## Implemented (verification varies)

- Per-player horror director, karma, progression and bounded persistent state, with lower tension scaling in Help and stronger pressure in Sacrifice.
- Independent atmospheric layer records a bounded local route memory per player and replays old footsteps along previously visited paths, with a separate persisted cooldown and no world modifications. It yields to active direct encounters; initial implementation and migration passed core tests and Minecraft build on 6ac799e. A rare high-familiarity variant now projects the viewer's own synthetic silhouette at the last remembered step, vanishing on gaze or after 24 ticks. No attack, real player, or actual world edit. Server integration passed on 0693a9d.
- Watcher apparitions, Null presence/whispers and a registered Stalker chase mob with owner-bound targeting and bounded last-seen pursuit.
- Mineshaft and ore-triggered encounter conditions. Stalking apparitions now approach along supported collision-checked positions only while unobserved, stopping at a distance; the mineshaft variant retreats after sustained gaze with a bounded lifetime and obstruction handling. Real chase damage is limited to the assigned player. Existing placeholder models are unchanged. Segment verified on 0b0fa78.
- Fake-player mimic movement and a synthetic player-profile rendering path. Mimics now watch from a distance, approach along collision-checked supported positions, then mirror the viewer before revealing the Stalker. Confined spaces retain the direct mirror fallback. Server integration passed on 0693a9d.
- Reversible fake join/leave and client-only TAB presentation, with linked whispers and mimics; dedicated integration passed on 0693a9d.
- New contextual sound sequences: fixed-source knocks, false mining underground, approaching footsteps that react to a viewer turning around. Eight original ambient text variants. Private and bounded; no world writes. Core tests and dedicated-server integration passed on 6fe3200.
- Targeted clock anomalies with restoration.
- Staged dimension-specific atmospheric segment: Help's distant call responds to sustained gaze without attacking; Sacrifice's ash procession uses spatial cues and an optional existing stalk apparition; Null's echo redirects the sound and responds to gaze after Null is present. No new models or world changes. Dedicated tests passed on f16ecfd.
- Private visual anomalies now include a phantom arch and a false underground barricade, with bounded geometry, no server block changes, proximity/real-edit cleanup and contextual director selection. Dedicated-server integration passed on e9481bc.
- Help corridor placement and Sacrifice-inspired altar/dialogue.
- Persisted player history, bed memory and atomic player-state files.
- Versioned return-anchor data with validation, migration from history formats v1/v2, first-origin-wins semantics and consume-only-after-success policy.
- Automatic pre-travel origin capture committed only after successful entry into an `unwritten:` dimension; safe return command with temporary chunk tickets, collision/border/build-height/fluid/player checks, orientation restoration, auto-recovery on login/respawn, and cleanup on logout/server stop.
- Custom 26.3 Help biome and amplified terrain with a podzol/dirt material rule, dark forest vegetation, cave ambience and a dedicated Help shrine structure set.
- Custom 26.3 Sacrifice biome and floating-islands terrain with soul-soil/blackstone/basalt material rules, ash ambience, a void-start platform and procedural altar landmarks.
- Procedural, seeded-variant three-room deepslate shrines in Help and multi-chamber basalt/blackstone ritual courts in Sacrifice, generated through biome-specific jigsaw structure sets; generation is chunk-local, accepts at most two blocks of terrain variation and adds only air-space foundations above solid ground. No existing terrain is carved or replaced by procedural shrines.
- New Help memorial and Sacrifice ruined gate landmarks with independent seeded placements and two orientations. Both share safe chunk-local placement and preserve existing shrines. Optional lore discoveries connect both locations and persist independently by player UUID (history v5). Generation and persistent lore integration passed on 324e97a.
- Safe asynchronous spawn search, temporary chunk tickets, admin entry commands, and story transitions after Help and Sacrifice sequences.
- Dedicated-server CI generates arrival chunks, verifies each dimension's fixed biome and confirms a safe landing surface at startup.
- Sacrifice's ritual completion flag is committed only after a successful dimension transfer.
- Stalker pursuit now distinguishes direct sight, nearby audible movement, last-known-position tracking and a bounded search pattern. Sneaking and staying still do not reveal an occluded player. Native navigation remains authoritative; no teleporting through walls. Policy tests and Minecraft build passed on 1550f82.
- Optional Help/Sacrifice shrine trials activate via an empty-hand interaction with a central marker or lantern. They provide distinct escalating encounters and use the existing return manager for a command-free exit. Dedicated-server trial integration passed on 3eeaecd.

## In progress / not yet integrated

- New native multi-piece NBT archive (Help) and crypt (Sacrifice) structures use sparse main/annex templates. The generated structures retain distinct biome tags and seeded native rotation. Dedicated CI passes direct jigsaw assembly and registered structure placement on 0b5219f, with actual surface-height validation. A new natural-generation integration locates the structures far from the manual test region, generates their real chunks and verifies a connected walkable two-room layout. Natural placement passed on 0b0fa78. This does not yet measure statistical frequency.
- Story-structure placement checks `mayInteract` for every block and uses a two-phase versioned write-ahead journal: durable block-ID intent before placement, then final block-state confirmation after all neighbor updates. Recovery processes only the latest entry per position, preserves same-block player edits, and remains compatible with v1 journals. Verify claim-mod compatibility and test forced-crash recovery.
- Stalker now has an original model layer, asymmetric jointed arms, coat, mask/jaw geometry, and separate idle, walking and aggressive animation poses. It no longer uses the husk renderer/model, but retains the existing server-side mob base and hitbox. Minecraft compilation and dedicated-server integration passed on 3395593. A separate opt-in development client CI now attempts a real software-rendered title-screen boot, including the actual renderer constructor, baked geometry, texture registration, animation checks and Ogg decoding. Client bootstrap passed on 0b0fa78. Full in-world rendering and subjective audio quality remain unverified. First original synthesized Ogg Vorbis sound is bundled and registered for the Stalker reveal and gaze response; client playback is pending validation.
- Optional Essential integration: Essential 1.5.2 supports NeoForge 26.3, but the inspected public EssentialAPI has no friend-list interface. Do not rely on internal connection-manager classes or transmit private contact lists to a server. Real online server-player identities remain supported.
- GameTestServer verifies Stalker registration, both shrine geometries, obstruction preservation, landing safety and same-dimension return with a server-side test player. Nine required tests passed on 450b9eb. The shrine trial integration passed on 3eeaecd.
- Fixed a lifecycle bug where the return manager cleared pending origin captures every server tick before a matching dimension-change callback could commit them. A dedicated tick-independent origin tracker now owns pending captures; core tests verify 200-tick retention, matching-event commit, mismatched-event rejection, nested travel, logout/shutdown cleanup and distinct player histories/persisted anchors by UUID. Dedicated server integration passed on f1f0f9f for two memory-connected server players and actual Help/Sacrifice/Nether/Overworld transitions, including independent on-disk anchors and exact returns. Graphical client and true death/reconnect remain unverified.
- Client-rendering smoke test, a real in-game death/reconnect cycle, and third-party claim-mod compatibility.

## Verification boundaries

The dedicated-server CI verifies both custom dimensions, generated safe arrival surfaces, and recovery of interrupted placement journals across a server restart. The isolated GameTestServer skips story bootstrap; the normal dedicated server verifies the real dimensions and two memory-connected ServerPlayers. Client rendering, real death/reconnect, and third-party multiplayer/claim-mod behavior remain unverified.

## Private co-op target
Prioritize a playable two-player alpha, existing assets, safe world changes and actual co-op pacing over public-release polish. Both dimension-events and reconnect server integration passed in isolated branches; combined regression pending.

Co-op segment: an optional paired Null-related scare presents distinct sound and text cues to two nearby players. Both are excluded from ordinary random events during the short sequence; cancellation affects the pair, with a two-minute online cooldown. A calm epilogue no longer requires solitude. No additional models or world edits. Separate CI pending.

## Archive and crypt discoveries
The existing native archive and crypt annexes offer alternate sources of their respective landmark clues. Interact with an intact annex marker (lodestone or chiseled nether bricks) with an empty hand. Recognition requires the connected main-room marker, matching floors and walkable passage in the correct dimension; standalone blocks do not qualify. Existing per-player flags, persistence, trials and epilogue conditions are retained; no save-version bump. Actual dedicated-server structure integration pending.
