# Night Signals project context

## Find the current truth

Night Signals is the server-side Fabric mod for Minecraft Java **26.3**. The initial reference for this guide is [v0.4.26](../releases/README.md). Check `src/main/resources/fabric.mod.json` for the build's version and dependencies, `git log -5 --oneline` for later changes and `python tools/agents.py list` for concurrent tasks. A documentation commit can be newer than the last playable release. Keep this map current when behavior or ownership boundaries change.

Use the [README](../README.md) for timing and mechanics, [command guide](../COMMANDS.md) for manual reproduction and [examples](../examples/) for default and manual-only settings. Source and tests settle discrepancies. Historical design studies, earlier snapshots and issue discussions may describe rejected behavior.

The mod ID is `serversidehorror`. `ServersideHorror.onInitialize` calls `CommonClass.init`. Java sources are in [com/mars/serversidehorror](../src/main/java/com/mars/serversidehorror/). `src/main/resources/serversidehorror.mixins.json` registers the mixins. Fabric Loader alone must work. Fabric API and local Geyser support are optional. No client mod or texture pack is required.

## Follow an event

1. `mixin/ServerPlayerMixin` drives `PlayerEvents.of(player).events.tick()` and handles waking. `PlayerListMixin` handles joins and logout. `Escalation` rolls natural events, starts follow-ups and manages personal grace. `ManualCommands` and `CommandRegistry` provide separate command paths.
2. `mixin/MinecraftServerMixin` advances player sessions, jumpscares and footsteps once per server tick. `PlayerEvents` owns per-player queues, watchers, visitors, mining and mimic. Its stop paths clear transient effects. `SavedDataHorror` persists shared world data and individual default scare cycles.
3. `mixin/ServerLevelMixin` forwards player STEP events and calls `NightClock` for the Overworld. `mixin/MiningActionMixin` reports digging. Keep injections registered, ensure tick handlers run exactly once and avoid sharing mutable state between viewers.

## Ownership and regression map

Use `python tools/agents.py areas` for exact paths. The table identifies where tasks are coupled. Reserve test files separately when shared.

| Work | Main code | What to protect | Tests |
|---|---|---|---|
| Backrooms | `Backrooms`, `BackroomsLevel`, `BackroomsRooms`, `BackroomsGenerator`, `BackroomsLayout`, `BackroomsReturns`, `MinecraftServerMixin` | Six levels and a separate boiler annex. Command-only travel. Preserve the first outside origin across level changes. Maintain stable room selection, aligned doors, per-player return data and the base-only switch. | `BackroomsCheck` |
| Watchers | `Watcher`, `WatcherReveal`, `WatcherPath`, `WatcherEscape`, `WatcherDoors`, `WatcherAppearance` | Short route to full opaque cover required at spawn. Replan on flight. Owner-only movement, head tracking, approach and gaze. Never place a real player entity. | `WatcherCheck`, `AppearanceCheck` and `smoke/Check` |
| Mining | `PhantomMining`, `MiningActionMixin` | Concealed, plausible tunnel toward player. Stop on sustained observation, even through a wall. Tool-based timings. No excavation. The ending torch is a private block illusion. | `MiningCheck` |
| Stuck doors | `StuckDoor`, `DoorTarget`, `DoorTargetMixin`, `DoorBlockMixin` | Prepare private interaction targets before use. A vanilla block click cannot start a lock. Remove targets on release, interruption or stop. | `StuckDoorCheck` |
| Hauntings | `Hauntings`, `LevelChunkMixin`, `ServerLevelMixin` | Write both real door halves before unload save. Check door closures within 24 blocks. Private chest lids respect real openers. | `HauntingCheck` |
| Walking and sprint | `Footsteps` | Independent queues. Terrain search, audible approach and delayed sprint. Keep separate from mimic. | `EventCheck` and `smoke/Check` |
| Mimic | `MimicSteps` | Learn actual STEP cadence, close in, account for camera speed and visibility, then use a trailing step and private shriek. | `EventCheck` |
| Jumpscares | `Jumpscares`, `GeyserPlayers`, `night-signals-masks.json` | Wait for steady movement, aim and space. Preserve Java contours and forced particles. Local Geyser uses a bounded pattern and Java fallback. | `smoke/Check` and the test Geyser stub |
| Water splash | `WaterSplash`, `ManualCommands`, `Escalation` | One private ambient cue at real open water. No follow-up in either direction. Keep the legacy operator sound list separate. | `SplashCheck` |
| Lightning | `CosmeticLightning`, `PlayerEvents`, `CommonClass` | Share the flash and thunder. No world entity, duplicate sounds, watcher or follow-up. Clean up each viewer independently. | `LightningCheck` |
| Visitors, hazards and shared time | `CommonClass`, `PlayerEvents`, `NightClock`, structure data and mixins | Private TAB entries, messages and profile cleanup. Separate physical changes from illusions. One Overworld roll for long night. | `smoke/Check` |
| Shared wiring | `Escalation`, `PlayerEvents`, commands, config and example JSON | Start only on success. Preserve permission checks and stop semantics. Keep new natural effects off in the manual-only example. | `EventCheck` and `smoke/Check` |

## Decisions to preserve

- Read the horror design rules in `AGENTS.md`. Watchers and starers select another known player when available, with the viewer as a fallback. Use last saved gear offline and live gear online. Keep the fake UUID separate, copy only visible equipment details once and never replay actions. Preserve explicit name overrides and self-copy for eligible profiles. Exclude Herobrine and MarsThePlanet_ from every watcher and starer selection, including saved names and dot-prefixed Bedrock names. Keep the legacy herobrine_starer event settings working.
- Always begin a watcher behind full cover. Use the same repeatable search for commands and natural rolls. Favor entrances around 18° from aim and allow fully hidden starts directly ahead. The planned approach and crossing must stay at least 20 blocks from the initial viewer position. Send the concealed spawn immediately and walk on the first tick. Keep step, pass and partial reveals weighted 50/30/20 at 2.5 blocks/s. Only random passes can fall back to a step. Explicit step, pass and peek commands must retain the requested mode across retries. Keep cancellation scoped to the current player's own pending request. Natural rolls can retry a failed placement three times over 12 seconds. Keep natural encounters silent. Look for visible waypoints up to 50 blocks away and up to 15 blocks above or below the player. Preserve floor heights along entrance lanes. Straight one-block ascents stay grounded during both arrival and escape. The watcher command shares the 50-block search but reports each failure to the issuer and retries every 100 ticks without a cap until success or session cleanup. Send success only after the entity packet.
- Horror should feel physically plausible. A watcher must be able to hide within a route cost of five, with extra cost for climbing or moving toward the player. Flight starts immediately within 12 blocks, even mid-reveal or during the gaze pause. Sprinting by itself never triggers flight. A sustained 15-degree gaze alone keeps its half-second reaction pause. It ignores hazards and drop depth. A rim can hide it in midair, even with no floor. Check the open sides of pillars and wall ends directly. Prefer nearby cover on foot over a deep drop at spawn and in flight. Two stacked opaque blocks can suffice. Keep solid collision and require full concealment for three ticks on foot or five during a fall. Door movements and sounds are per viewer. Keep the real door and redstone untouched, restore live state on stop and respect closed iron doors. Test beside a trunk, doorway, wall corner or pit. A failed spawn on empty terrain is expected.
- The complete particle pool is **1 Split mask, 3 Bloodshot, 4 Splinter, 6 The Swarm, 7 The Seam**. Preserve explicit mask IDs in commands and saves. Each player sees every enabled design before a repeat. Java particle reduction was declined. Do not restore earlier drafts from previews. Favor readable silhouettes for a one-second reveal.
- Personal effects include sounds, steps, mimic, mining, watchers, visitors, jumpscares and follow-ups. Players side by side can experience different events. Cosmetic lightning uses vanilla packets for the target and nearby viewers tracking the chunk. Lightning is standalone. Automatic strikes start the target’s personal break immediately without spawning a watcher or scheduling a follow-up. Real torch edits, fire, signs, heads, traps and constructed teleport destinations affect the shared world. Only the intended player teleports. Long night freezes the shared Overworld clock.
- Default world-age grace is three Minecraft days. Automatic sequences can schedule a different private effect after 12–25 seconds and then a five-minute personal break. `/horror stop` clears the caller's session. `/horror stop all` and console `horror stop` also release long night. World edits persist.
- The singleplayer owner can use `/horror` with cheats off. LAN guests and dedicated players need the existing permission level. Real chat recording and replay default to off.

## Evidence and handoff

The build uses `python build.py` with Java 25. The test entry point is [smoke/Check.java](../src/test/java/smoke/Check.java). [Feature checks](../src/test/java/com/mars/serversidehorror/) run from the temporary smoke JAR. See [build and test](../README.md#build-and-test). Server packet tests cannot establish client appearance or actual Bedrock translation.

A useful handoff includes the task, base and reviewed commit, changed behavior, tests and outcomes, any shared edits still needed, and a manual reproduction step. Keep live task notes in the local registry or task chat. Only enduring design decisions belong in this file.
