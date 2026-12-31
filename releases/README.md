# Night Signals releases

Each version tag points to its source snapshot and includes the matching JAR in this directory. The commits record the import of the preserved snapshots. Their timestamps are import times. The 1.20.1 release came from the original project handoff. The 26.3 versions through 0.4.4 came from local source archives, including the preview.

| Tag | Minecraft Java | JAR | Main change |
|---|---|---|---|
| `v0.5.70` | 26.3 | [0.5.70](night-signals-26.3-0.5.70.jar) | Keep trying the mimic throughout horde and archer encounters. Allow cliffs and daylight, exclude nearby lava and the End. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.69` | 26.3 | [0.5.69](night-signals-26.3-0.5.69.jar) | Catch brief landings during horde and archer encounters. A mimic can stage a death on safe ground even when no ten-block return is available. Check the return on login. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.68` | 26.3 | [0.5.68](night-signals-26.3-0.5.68.jar) | Separate event scheduling, searches and save recovery. Protect builds and [reopen saves after removal](../README.md#removing-night-signals), even during Long Night and Backrooms visits. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.67` | 26.3 | [0.5.67](night-signals-26.3-0.5.67.jar) | Surround the Level 1 start with parking, omit beds from Level 0 copies and privately notify players caught by the Forgotten. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.66` | 26.3 | [0.5.66](night-signals-26.3-0.5.66.jar) | Point Level 0 signs straight at the nearest drop and place guide torches more often as the exit approaches, within 100 blocks. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.65` | 26.3 | [0.5.65](night-signals-26.3-0.5.65.jar) | A confirmed look or approach always scares the footstep mimic away, even after synchronization. Remove `response`, `minDiscoveryTicks` and `maxDiscoveryTicks` from `events.mimic.tuning` if present. |
| `v0.5.64` | 26.3 | [0.5.64](night-signals-26.3-0.5.64.jar) | Exclude ordinary bows from low-health mimic kills and spiders from staged hordes |
| `v0.5.63` | 26.3 | [0.5.63](night-signals-26.3-0.5.63.jar) | Give the Forgotten three pale Cluster eyes and retain the single Ivory eye in the source. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.62` | 26.3 | [0.5.62](night-signals-26.3-0.5.62.jar) | Four distant masks across a wider field of view, colored dust for Geyser and a hunger and saturation refill on the first mimic return |
| `v0.5.61` | 26.3 | [0.5.61](night-signals-26.3-0.5.61.jar) | Remove head and arm glitches from the Forgotten while keeping its single white eye and rigid glide. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.60` | 26.3 | [0.5.60](night-signals-26.3-0.5.60.jar) | Horde survivors step aside to clear the view of the mimic and its pickups |
| `v0.5.59` | 26.3 | [0.5.59](night-signals-26.3-0.5.59.jar) | Restore the original 2.5-block silhouette and rigid glide, keeping the fragmented head and tracking eye. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.58` | 26.3 | [0.5.58](night-signals-26.3-0.5.58.jar) | Give the Level 0 pursuer a fragmented head, a single tracking eye, a torn teal shirt and an uneven gait. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.57` | 26.3 | [0.5.57](night-signals-26.3-0.5.57.jar) | Hordes spread across both flanks and the rear with at least two blocks between spawn centers |
| `v0.5.56` | 26.3 | [0.5.56](night-signals-26.3-0.5.56.jar) | Hordes keep standard gear, hit at least as hard as against gold and step back four blocks for the mimic |
| `v0.5.55` | 26.3 | [0.5.55](night-signals-26.3-0.5.55.jar) | Route the black figure into view at Level 0 spawn and keep blackout jumpscares distant. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.54` | 26.3 | [0.5.54](night-signals-26.3-0.5.54.jar) | Hordes weigh damage in both directions to choose Power bows and Sharpness swords |
| `v0.5.53` | 26.3 | [0.5.53](night-signals-26.3-0.5.53.jar) | Arrive beside a random chest within 32 blocks, facing it as the lid closes |
| `v0.5.52` | 26.3 | [0.5.52](night-signals-26.3-0.5.52.jar) | Remove the torch tutorial board and shorten the Russian portal note in Level 0. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.51` | 26.3 | [0.5.51](night-signals-26.3-0.5.51.jar) | Add Level 0 exit signs, torches, Overstay and the anonymous passer. Keep Backrooms scares harmless and let the horde track players behind cover outside the maze. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.50` | 26.3 | [0.5.50](night-signals-26.3-0.5.50.jar) | Hordes surround a low-health target and spare the last half-heart |
| `v0.5.49` | 26.3 | [0.5.49](night-signals-26.3-0.5.49.jar) | Separate archer event and surviving hordes that watch the mimic and disappear out of view |
| `v0.5.48` | 26.3 | [0.5.48](night-signals-26.3-0.5.48.jar) | Timed guided shots, nearby mobs watching the archer and renewed pursuit until out of sight |
| `v0.5.47` | 26.3 | [0.5.47](night-signals-26.3-0.5.47.jar) | Update the Russian Level 0 guide to warn against building a base in a changing maze. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.46` | 26.3 | [0.5.46](night-signals-26.3-0.5.46.jar) | Scatter Overworld build fragments and signs through Level 0 with new choices per visit. Update the explorer notes. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.45` | 26.3 | [0.5.45](night-signals-26.3-0.5.45.jar) | The shooter waits after firing and runs for cover when spotted |
| `v0.5.44` | 26.3 | [0.5.44](night-signals-26.3-0.5.44.jar) | Share one temporary maze until the last player leaves. Add a Level 0 respawn bed hall and four explorer notes. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.43` | 26.3 | [0.5.43](night-signals-26.3-0.5.43.jar) | Larger hordes, five seconds of Poison II and a three-second low-health requirement for the killing mimic |
| `v0.5.42` | 26.3 | [0.5.42](night-signals-26.3-0.5.42.jar) | The horde watches the archer draw, shoot and run for cover |
| `v0.5.41` | 26.3 | [0.5.41](night-signals-26.3-0.5.41.jar) | Test a random or specific return effect with `/horror away` without disconnecting |
| `v0.5.40` | 26.3 | [0.5.40](night-signals-26.3-0.5.40.jar) | Revise Level 0 rooms and signs, suppress block drops and recover players with their gear and XP after fatal damage or bedrock escapes. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.39` | 26.3 | [0.5.39](night-signals-26.3-0.5.39.jar) | Shared roaming doubles and four return events after an hour offline |
| `v0.5.38` | 26.3 | [0.5.38](night-signals-26.3-0.5.38.jar) | Despawn surviving ambush mobs when their target dies or experiences a mimic death |
| `v0.5.37` | 26.3 | [0.5.37](night-signals-26.3-0.5.37.jar) | Real ambush mobs, Enderman anger and surviving attackers that lose aggression at five hearts |
| `v0.5.36` | 26.3 | [0.5.36](night-signals-26.3-0.5.36.jar) | Use the Night Signals language for both sides of newly generated Backrooms signs. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.35` | 26.3 | [0.5.35](night-signals-26.3-0.5.35.jar) | Stage private monster attacks with a Poison II archer, Watcher and mimic ending |
| `v0.5.34` | 26.3 | [0.5.34](night-signals-26.3-0.5.34.jar) | Use Vanilla Backrooms templates and noclip exits, with Server Backrooms wall patterns only in Level 0 multirooms. Requires the [room archive](../docs/backrooms.md#room-data). |
| `v0.5.33` | 26.3 | [0.5.33](night-signals-26.3-0.5.33.jar) | Let the mimic collect nearby drops as it runs past them |
| `v0.5.32` | 26.3 | [0.5.32](night-signals-26.3-0.5.32.jar) | Scatter private mimic drops like vanilla, collect nearby items ahead and hold eye contact before disconnect |
| `v0.5.31` | 26.3 | [0.5.31](night-signals-26.3-0.5.31.jar) | Queue personal rolls during encounters and retries, limit attempts to five minutes, filter operator feedback and localize mimic disconnects |
| `v0.5.30` | 26.3 | [0.5.30](night-signals-26.3-0.5.30.jar) | Have the mimic attack from behind or beside the player and sprint to each dropped stack |
| `v0.5.29` | 26.3 | [0.5.29](night-signals-26.3-0.5.29.jar) | Enable a 5% mimic death chance at three hearts, shorten the delay after recovery and match private sounds to the weapon |
| `v0.5.28` | 26.3 | [0.5.28](night-signals-26.3-0.5.28.jar) | Keep only current /horror commands, settings and Backrooms destinations. Unsupported settings disable events until corrected. |
| `v0.5.27` | 26.3 | [0.5.27](night-signals-26.3-0.5.27.jar) | Stage a private low-health mimic death with simulated loot and a safe return on login |
| `v0.5.26` | 26.3 | [0.5.26](night-signals-26.3-0.5.26.jar) | Show fake visitor deaths, joins, departures and advancements in each viewer's game language |
| `v0.5.25` | 26.3 | [0.5.25](night-signals-26.3-0.5.25.jar) | Randomize peripheral flashes, favor visible shadows within 40 blocks and vary fake visitor death notices |
| `v0.5.24` | 26.3 | [0.5.24](night-signals-26.3-0.5.24.jar) | Add private door and window knocks with a guaranteed response to investigation |
| `v0.5.23` | 26.3 | [0.5.23](night-signals-26.3-0.5.23.jar) | Replace close-up jumpscares with peripheral and distant flashes that disappear instantly |
| `v0.5.22` | 26.3 | [0.5.22](night-signals-26.3-0.5.22.jar) | Keep water splashes audible with Presence Footsteps and measure range from raised banks correctly |
| `v0.5.21` | 26.3 | [0.5.21](night-signals-26.3-0.5.21.jar) | Built-in Backrooms, spacious Level 0, survival noclipping and automatic transitions |
| `v0.5.20` | 26.3 | [0.5.20](night-signals-26.3-0.5.20.jar) | Handle Bedrock taps directly for stuck doors and keep Java interaction targets |
| `v0.5.19` | 26.3 | [0.5.19](night-signals-26.3-0.5.19.jar) | Find deeper concealed tunnels under raised floors and send the opening hit immediately for mining commands |
| `v0.5.18` | 26.3 | [0.5.18](night-signals-26.3-0.5.18.jar) | Remember sign text by author and place a real oak sign at the foot of their respawn bed |
| `v0.5.17` | 26.3 | [0.5.17](night-signals-26.3-0.5.17.jar) | Restrict automatic events by player name and let operators target one online player |
| `v0.5.16` | 26.3 | [0.5.16](night-signals-26.3-0.5.16.jar) | Queue personal rolls during grace, retry every five seconds for up to an hour per event |
| `v0.5.15` | 26.3 | [0.5.15](night-signals-26.3-0.5.15.jar) | Remove random event pairs and Reconnect, keep Following Gaze, mining endings and four visitor stories |
| `v0.5.14` | 26.3 | [0.5.14](night-signals-26.3-0.5.14.jar) | Separate walking footsteps and sprints from behind with independent commands and settings |
| `v0.5.13` | 26.3 | [0.5.13](night-signals-26.3-0.5.13.jar) | Remove Overworld generation and locate changes, preserve Backrooms and event dungeon travel |
| `v0.5.12` | 26.3 | [0.5.12](night-signals-26.3-0.5.12.jar) | Remove sign and player head hallucinations and their commands while keeping old settings readable |
| `v0.5.11` | 26.3 | [0.5.11](night-signals-26.3-0.5.11.jar) | Use the closest door within 20 blocks of the current respawn bed for home signs |
| `v0.5.10` | 26.3 | [0.5.10](night-signals-26.3-0.5.10.jar) | Private sign and head placement checks with discovery and cleanup feedback |
| `v0.5.9` | 26.3 | [0.5.9](night-signals-26.3-0.5.9.jar) | Restrict six private signs to a verified home entrance or interior within 20 blocks of the current personal spawn |
| `v0.5.8` | 26.3 | [0.5.8](night-signals-26.3-0.5.8.jar) | Silent visits, optional speech, goodbyes and five private visitor sequences |
| `v0.5.7` | 26.3 | [0.5.7](night-signals-26.3-0.5.7.jar) | 16 reviewed signs with private bed and logout messages and live names for groups of two or three |
| `v0.5.6` | 26.3 | [0.5.6](night-signals-26.3-0.5.6.jar) | Private signs and player heads, separate spawn rules, optional location-specific texts and discovery without follow-ups |
| `v0.5.5` | 26.3 | [0.5.5](night-signals-26.3-0.5.5.jar) | TAB mimics learn shared dialogue from new public chat with bounded retention and no speaker matching |
| `v0.5.4` | 26.3 | [0.5.4](night-signals-26.3-0.5.4.jar) | All TAB mimics use shared dialogue and never quote player history |
| `v0.5.3` | 26.3 | [0.5.3](night-signals-26.3-0.5.3.jar) | Removes all trap placement, commands and generation. Keeps two bell sounds and potion breaking in the default operator library |
| `v0.5.2` | 26.3 | [0.5.2](night-signals-26.3-0.5.2.jar) | The Stare, Following Gaze with a Watcher, a dedicated test command, player memory and localized visitor dialogue |
| `v0.5.1` | 26.3 | [0.5.1](night-signals-26.3-0.5.1.jar) | [Protect player builds](../README.md#protecting-player-builds) by retiring destructive events, filtering traps and placing rooms only in air |
| `v0.5.0` | 26.3 | [0.5.0](night-signals-26.3-0.5.0.jar) | [Independent event controls](../docs/configuration.md), flat config compatibility, bounded terrain jobs, saved-data loading fix, private session cleanup and [AI implementation guide](../docs/event-development.md) |
| `v0.4.53` | 26.3 | [0.4.53](night-signals-26.3-0.4.53.jar) | Use [Vanilla Backrooms room data](../docs/backrooms.md) for all six levels and the boiler floor, with exits from older saves |
| `v0.4.52` | 26.3 | [0.4.52](night-signals-26.3-0.4.52.jar) | Watchers enter through doors, vary their pace and choose fresh cover and smoother routes |
| `v0.4.51` | 26.3 | [0.4.51](night-signals-26.3-0.4.51.jar) | Keep five jumpscares with their original numbers and saved rotation progress |
| `v0.4.50` | 26.3 | [0.4.50](night-signals-26.3-0.4.50.jar) | Replace random sound scares with one private splash at nearby open water |
| `v0.4.49` | 26.3 | [0.4.49](night-signals-26.3-0.4.49.jar) | Choose step, pass or peek by command and keep the chosen reveal across retries |
| `v0.4.48` | 26.3 | [0.4.48](night-signals-26.3-0.4.48.jar) | Add command-only Backrooms levels 1 through 5 and a separate boiler room |
| `v0.4.47` | 26.3 | [0.4.47](night-signals-26.3-0.4.47.jar) | Watchers search up to 50 blocks away and 15 above or below, and step up without jumping |
| `v0.4.46` | 26.3 | [0.4.46](night-signals-26.3-0.4.46.jar) | Watchers favor cover near your crosshair at least 20 blocks away and ignore sprinting |
| `v0.4.45` | 26.3 | [0.4.45](night-signals-26.3-0.4.45.jar) | Fix mirrored Level 0 layouts and add `/horror backrooms next` for exploration |
| `v0.4.44` | 26.3 | [0.4.44](night-signals-26.3-0.4.44.jar) | Retry watcher commands every five seconds and explain failed placements in private chat |
| `v0.4.43` | 26.3 | [0.4.43](night-signals-26.3-0.4.43.jar) | Remove the window preview and its command |
| `v0.4.42` | 26.3 | [0.4.42](night-signals-26.3-0.4.42.jar) | Add Level 0 with a 50/50 room pool, manual entry and saved return points |
| `v0.4.41` | 26.3 | [0.4.41](night-signals-26.3-0.4.41.jar) | Hear doors reopen up to 24 blocks away and preview cracking glass without particles |
| `v0.4.40` | 26.3 | [0.4.40](night-signals-26.3-0.4.40.jar) | Catch stuck-door clicks before the client swings the door open |
| `v0.4.39` | 26.3 | [0.4.39](night-signals-26.3-0.4.39.jar) | Make lightning a standalone flash and thunder with no watcher or follow-up |
| `v0.4.38` | 26.3 | [0.4.38](night-signals-26.3-0.4.38.jar) | Rare real door openings on unload or within earshot, plus private chest lids behind the player |
| `v0.4.37` | 26.3 | [0.4.37](night-signals-26.3-0.4.37.jar) | Share a harmless lightning strike with nearby players and keep the watcher private |
| `v0.4.36` | 26.3 | [0.4.36](night-signals-26.3-0.4.36.jar) | Watchers emerge immediately and flee when you sprint toward them or come within 12 blocks |
| `v0.4.35` | 26.3 | [0.4.35](night-signals-26.3-0.4.35.jar) | Opaque doors occasionally stick for one player through three heavy blows |
| `v0.4.34` | 26.3 | [0.4.34](night-signals-26.3-0.4.34.jar) | Time private TAB visits, dismiss visitors by name and clear fake entries on real joins |
| `v0.4.33` | 26.3 | [0.4.33](night-signals-26.3-0.4.33.jar) | Watchers step, pass or peek from concealment outside the crosshair |
| `v0.4.32` | 26.3 | [0.4.32](night-signals-26.3-0.4.32.jar) | Exclude Herobrine and the legacy Herobrine profile from watcher and starer appearances |
| `v0.4.31` | 26.3 | [0.4.31](night-signals-26.3-0.4.31.jar) | Copy a random player’s skin, armor and held items and keep fleeing watchers ahead of a sprinting viewer |
| `v0.4.30` | 26.3 | [0.4.30](night-signals-26.3-0.4.30.jar) | Prefer wall corners and two-block pillars over deep drops |
| `v0.4.29` | 26.3 | [0.4.29](night-signals-26.3-0.4.29.jar) | Let fleeing watchers open and close doors for the targeted player |
| `v0.4.28` | 26.3 | [0.4.28](night-signals-26.3-0.4.28.jar) | Let watchers ignore hazards and disappear mid-fall once hidden |
| `v0.4.27` | 26.3 | [0.4.27](night-signals-26.3-0.4.27.jar) | Let watchers take cover by dropping into pits up to 20 blocks deep |
| `v0.4.26` | 26.3 | [0.4.26](night-signals-26.3-0.4.26.jar) | Require a short escape route to solid cover before spawning a watcher |
| `v0.4.25` | 26.3 | [0.4.25](night-signals-26.3-0.4.25.jar) | Make watchers flee behind cover before disappearing |
| `v0.4.24` | 26.3 | [0.4.24](night-signals-26.3-0.4.24.jar) | Widen the watcher gaze threshold from 7 to 15 degrees |
| `v0.4.23` | 26.3 | [0.4.23](night-signals-26.3-0.4.23.jar) | Place watchers out of view near cover and add head tracking, focused gaze, approach and timeout behavior |
| `v0.4.22` | 26.3 | [0.4.22](night-signals-26.3-0.4.22.jar) | Pause phantom mining reliably while facing the hidden miner |
| `v0.4.21` | 26.3 | [0.4.21](night-signals-26.3-0.4.21.jar) | Check mimic line of sight, sustained observation and camera turn speed |
| `v0.4.20` | 26.3 | [0.4.20](night-signals-26.3-0.4.20.jar) | Bring the mimic closer as it learns your rhythm, ending one block behind you |
| `v0.4.19` | 26.3 | [0.4.19](night-signals-26.3-0.4.19.jar) | Halve mimic learning phases, reaction times and final sound delays |
| `v0.4.18` | 26.3 | [0.4.18](night-signals-26.3-0.4.18.jar) | Sync mimic footsteps with player steps, react to discovery and wait for a stop before the final shriek |
| `v0.4.17` | 26.3 | [0.4.17](night-signals-26.3-0.4.17.jar) | Extend mimic footsteps to 45–60 seconds and vary start and stop delays independently |
| `v0.4.16` | 26.3 | [0.4.16](night-signals-26.3-0.4.16.jar) | Wait for a clear view, add mimic footsteps and personal escalation, and improve concealed mining |
| `v0.4.15` | 26.3 | [0.4.15](night-signals-26.3-0.4.15.jar) | Use unenchanted diamond shovel timing for dirt and gravel |
| `v0.4.14` | 26.3 | [0.4.14](night-signals-26.3-0.4.14.jar) | Approach through solid terrain with Efficiency V timing, investigation reactions and private endings |
| `v0.4.13` | 26.3 | [0.4.13](night-signals-26.3-0.4.13.jar) | Play two pickaxe strikes before every phantom block break |
| `v0.4.12` | 26.3 | [0.4.12](night-signals-26.3-0.4.12.jar) | Queue at least one pair of sounds when random mining finds a starting block |
| `v0.4.11` | 26.3 | [0.4.11](night-signals-26.3-0.4.11.jar) | Raise sprint footsteps to 150% of block volume and keep walking at 135% |
| `v0.4.10` | 26.3 | [0.4.10](night-signals-26.3-0.4.10.jar) | Restore the 0.4.7 walking paths and keep the louder jumpscare cue |
| `v0.4.9` | 26.3 | [0.4.9](night-signals-26.3-0.4.9.jar) | Raise the jumpscare sound level for all designs |
| `v0.4.8` | 26.3 | [0.4.8](night-signals-26.3-0.4.8.jar) | Make the opening footsteps pass close behind each listener |
| `v0.4.7` | 26.3 | [0.4.7](night-signals-26.3-0.4.7.jar) | Fix missing sprint sounds with Presence Footsteps enabled |
| `v0.4.6` | 26.3 | [0.4.6](night-signals-26.3-0.4.6.jar) | Give each player independent scares while keeping long night server-wide |
| `v0.4.5` | 26.3 | [0.4.5](night-signals-26.3-0.4.5.jar) | Follow each player’s walk with a delayed sprint over uneven ground |
| `v0.4.4` | 26.3 | [0.4.4](night-signals-26.3-0.4.4.jar) | Save each player's jumpscare cycle across restarts |
| `v0.4.3` | 26.3 | [0.4.3](night-signals-26.3-0.4.3.jar) | Replace The Wail with Splinter |
| `v0.4.2` | 26.3 | [0.4.2](night-signals-26.3-0.4.2.jar) | Force Java particles and optimize Geyser effects |
| `v0.4.1` | 26.3 | [0.4.1](night-signals-26.3-0.4.1.jar) | Add The Seam to the rotation |
| `v0.4.0` | 26.3 | [0.4.0](night-signals-26.3-0.4.0.jar) | Add the four favorites and eldritch alternatives |
| `v0.4.0-preview` | 26.3 | [Preview](night-signals-26.3-0.4.0-preview.jar) | Preview eight particle designs |
| `v0.3.1` | 26.3 | [0.3.1](night-signals-26.3-0.3.1.jar) | Allow the singleplayer owner to run horror commands |
| `v0.3.0` | 26.3 | [0.3.0](night-signals-26.3-0.3.0.jar) | Port to Minecraft 26.3 |
| `v0.2.0` | 1.20.1 | [0.2.0](night-signals-1.20.1-0.2.0.jar) | Original handoff, with internal Fabric version `5.4.0+local.2` |

Use [SHA256SUMS](SHA256SUMS) to check a JAR before installation. From a release checkout, build with `python build.py` and run `python tools/check_release.py --tagged` to verify every checksum, compare the current archive to the build and check the current tag. Keep only one version in the target instance. To inspect an older version without changing the current working tree, run `git show v0.4.3:README.md` or `git diff v0.4.3 v0.4.4 -- src`.
