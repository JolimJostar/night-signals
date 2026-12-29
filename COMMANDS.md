# Night Signals 0.5.10 · singleplayer and server commands for 26.3

[Installation and testing](README.md) · [Mod JAR](releases/night-signals-26.3-0.5.10.jar) · [Manual-only preset](examples/manual-only/serversidehorror.json)

In singleplayer, the world owner can run all `/horror` commands with cheats off. LAN guests and dedicated server players need gamemaster permissions or higher. In game, use `/horror help` or press Tab after `/horror `. The executing player is the target. From the server console, use `execute as PlayerName run horror steps` with a connected player's exact name. The console can run `horror help` and `horror stop` directly. No player needs an operator grant for a console-triggered effect.

Manual tests skip automatic odds, world grace and personal cooldowns. They still respect the [configuration](docs/configuration.md), including hard disables, capabilities, dimensions and per-event manual switches. For events with both forms, `selfCommand` controls the `/horror` form and `operatorCommand` controls its legacy equivalent. The timings, content and ranges below describe the defaults. Personal effects stay with the viewer. Long night and real world changes affect everyone. [Multiplayer events](README.md#multiplayer-events) covers shared visibility.

## Check a rule

- `/horror explain` reports the loaded config format and global switches.
- `/horror explain steps` reports that event's trigger, odds, command routes, follow-up eligibility and recent failure in the current session. Substitute any [event ID](docs/events.md), for example `break_torches` or `tab_join`.
- The diagnostic never attempts an effect. A permitted event can still need a clear view, loaded terrain, an unoccupied name or another physical condition.
- `/horror stop`, `/horror stop all`, dismissals and return commands remain available to authorized users when new events are off.

## Backrooms

After [installing the Vanilla Backrooms data](docs/backrooms.md), use `/horror backrooms` to enter Level 0. Select a level from 0 through 5 directly, for example `/horror backrooms 3` for the electrical station. Use `/horror backrooms boiler` for the boiler floor beneath the Level 5 hotel.

`/horror backrooms next` advances to the next level. `/horror backrooms room` moves within the current level. `/horror backrooms leave` returns to your original location and `/horror backrooms spawn` exits to world spawn. See [all destinations](docs/backrooms.md).

## Jumpscare designs

[Particle handling](README.md#java-and-bedrock-particles) is automatic for Java and locally connected Geyser players. The same commands and rotation work on both editions.

Use `/horror jumpscare` for a random design. The default rotation contains **1 Split mask, 3 Bloodshot, 4 Splinter, 6 The Swarm and 7 The Seam**. Each player draws all the designs in their pool before the next round. If there are two or more choices, the first pick in a new round always differs from the last pick of the previous round. A numbered command always shows that design, even if already seen. It marks the design as seen in any active pool that includes it. Repeating a numbered command does not consume an additional slot in an unfinished cycle. The default cycle is saved per player in the world, shared between automatic and manual scares, and survives restarts.

| Command | Design | Reveal |
|---|---|---|
| `/horror jumpscare 1` | Split mask | The original dark mask appears instantly. |
| `/horror jumpscare 3` | Bloodshot | A single red eye opens around a vertical pupil. |
| `/horror jumpscare 4` | [Splinter](screenshots/04-splinter.png) | A cracked skull opens its jaws between curved spines. |
| `/horror jumpscare 6` | The Swarm | Ten amber eyes open in waves. |
| `/horror jumpscare 7` | [The Seam](screenshots/07-the-seam.png) | A tear opens in the air and five eyes peer through it. |

Use `/horror jumpscare pool 3 4 7` to choose a personal rotation. Choose only IDs enabled on this server. This selection also applies to automatic jumpscares. Use `/horror jumpscare pool all` or `/horror jumpscare pool default` to resume your saved rotation over the server's allowed designs. Reordering the same pool keeps its progress. A server can disable overrides. Changing the pool never enables automatic scares.

## Scares you can try without editing blocks

| Command | What happens |
|---|---|
| `/horror jumpscare` | Draw a design from your shuffle pool. Look into open space. |
| `/horror chest` | Stand within six blocks with an unused ordinary chest behind you. Turn quickly to see its private lid close after 1.5 seconds. |
| `/horror steps` | Seven walking steps approach from behind on flat ground. After 5–10 seconds, six sprinting steps follow your turns. [Footstep behavior](README.md#footsteps) |
| `/horror mimic` | Walk for at least 33 seconds, then stop. Listen for [the mimic](README.md#mimic-footsteps) getting closer as it matches your rhythm, one extra step and a private shriek. |
| `/horror escalation` | Preview steps followed by a jumpscare after at least 12 seconds. Hold still and look into open space. |
| `/horror mining` | Start [phantom mining](README.md#phantom-mining) toward you. Prefers a start seven blocks behind you and bypasses the daylight check. |
| `/horror door` | While out of combat, stand one or two blocks from a closed, unpowered [opaque door](README.md#stuck-doors). Aim briefly and click within 30 seconds. Wait for three heavy blows and click again after 2.1 seconds. |
| `/horror sound` or `/horror sound splash` | Turn away from open water 4-10 blocks away. Only you hear [one splash](README.md#water-splash). No watcher or follow-up. |
| `/horror watcher` | Request a [watcher](README.md#watchers) with the natural 20–50 block search and a hidden name tag. It favors cover near your crosshair and checks up to 15 blocks above and below you. Each failed check explains why in private chat. It retries every 5 seconds until you see **Наблюдатель появился.** (English **Watcher spawned.**) Retries check further candidates. Move or turn to restart near your aim. The success message names the reveal. |
| `/horror watcher step` | Walk out of hiding and stand watching. |
| `/horror watcher pass` | Cross between two hiding places. With only one usable hiding place the request waits for a crossing. |
| `/horror watcher peek` | Show the eyes with one side of the head, shoulder and torso still hidden. |
| `/horror watcher door` | Open a closed wooden or copper door, enter and shut it behind the watcher. Leave a clear path on both sides and opaque cover beside the door. Only the viewer sees and hears it. |
| `/horror watcher random` | Same as `/horror watcher`. The natural roll can substitute a step if a crossing is unavailable. |
| `/horror watcher cancel` | Cancel your pending request. This leaves active watchers and other events alone. |
| `/horror starer` | One immediate attempt at 20–50 blocks with a random skin and visible name. Choose a name with `/horror starer Alex` and optionally a reveal with `/horror starer Alex peek`. Herobrine and MarsThePlanet_ are excluded. An unknown name has no saved gear. |
| `/horror copy` | One immediate attempt at 20–50 blocks with your current skin, armor and both held items. Append a mode, for example `/horror copy step`. |
| `/horror join` | A fake TAB visitor and join message. Defaults to an offline player, falling back to a fictional name. A visitor may stay silent, greet you, ask a question, request sleep, react or say goodbye. Edit [visitor dialogue](docs/configuration.md#visitor-dialogue) to change the lines. |
| `/horror join EchoVale 30` | Test a private 30-second visit from EchoVale. Try public chat for a possible reaction. Use 1 to 3600 seconds or omit the duration for a random stay. Names can include a leading dot and must fit 16 characters. |
| `/horror join EchoVale 120 silent` | Join and leave notices only, with no chatter for the entire stay. |
| `/horror join EchoVale 120 normal` | Skip the full-visit silence roll. Each line can still be skipped. |
| `/horror chain void EchoVale` | Void Loop. Death notices accelerate into a short burst. The guest always leaves. |
| `/horror chain dimension EchoVale` | Wrong Dimension. Private Nether and End notices, a void death and departure. |
| `/horror chain reconnect EchoVale` | Connection Problems. Three joins with brief disconnects. |
| `/horror chain other_you EchoVale` | The Other You. Two messages and a matching figure when nearby cover permits. |
| `/horror chain last_message EchoVale` | The Last Message. The greeting repeats 30 seconds after the guest leaves. |
| `/horror chain stop` | Cancel only your current [visitor sequence](docs/configuration.md#private-visitor-sequences). The name is optional on all five start commands. |
| `/horror leave EchoVale` | End this fake visit early without affecting other entries. A real player joining under the same name silently replaces their fake entry. |
| `/horror visitor` | A configured fake visitor speaks after about three seconds. |
| `/horror stare` | In development builds, freeze at least three nearby mobs within 32 blocks for 6–12 seconds, even in combat. All players see the same mobs. Following Gaze has a 10% chance. |
| `/horror stare watcher` | Force Following Gaze once, even with the manual-only preset. Stand near at least three eligible mobs with trees or walls 20–50 blocks behind either shoulder. Both self commands must be enabled. If placement fails, the issuer receives the reason and the mobs look at an empty spot. |
| `/horror lightning` | Show a harmless bolt at your feet. Nearby players can see and hear it. There is no watcher or follow-up. Under cover the command fails without queuing a strike. |
| `/horror night` | Pauses the shared Overworld clock at midnight for everyone. Ends naturally or with `/horror stop all`. |
| `/horror stop` | Clears your active scares, pending follow-up and personal grace period. Long night continues. From the server console without a player, this clears all effects. |
| `/horror stop all` | Clears everyone’s active scares and releases long night. World edits and future random events remain. |

The operator command `/spawnFakePlayer` requests a watcher for every online player. Its targeted form is `/spawnFakePlayer <targets> <name> <radius> <hideNametag> [step|pass|peek|door|random]`. For example, `/spawnFakePlayer @s Alex 50 true pass` requests a crossing. The final boolean selects the watcher or visible starer rule. These rules have separate retries, gear, name tags and reveal settings. Only the issuer receives the reports. Invalid names and radii outside the allowed range fail immediately.

## Private signs and heads

These previews appear on clear floor about four blocks ahead. Only you see them. Breaking one dismisses it without drops.

| Command | What happens |
|---|---|
| `/horror sign` | Read either side. The sign stays when you turn away or go behind cover. |
| `/horror head [name]` | Show a configured or named head. Look at it for 0.3 seconds, turn away, then look back. It now faces you. Put a solid wall between you and it to make it vanish. |
| `/horror myhead` | Try the same behavior with your own profile. |

### Check sign and head placement

Run these as the single-player owner or an operator in game. Only you see the result. Manual checks work with automatic rolls off and respect the event's manual permissions, privacy and configured distances.

| Command | What to check |
|---|---|
| `/horror check` | Read the ranges, manual and automatic availability, active checks, respawn bed and its closest door, including open or closed status. Nothing appears. |
| `/horror check sign` | Run the normal hidden placement search. By default, stand 10–30 blocks from the target and look away. |
| `/horror check sign general` | Try the general text pool anywhere with a valid hidden floor. |
| `/horror check sign bed` or `/horror check sign logout` | Look within three blocks of your remembered bed (№32) or last logout (№48). |
| `/horror check sign home` | Look under cover within six blocks of your respawn bed (№15 and №26). |
| `/horror check sign entrance` | Check beside the door closest to your bed, open or closed (№29 and №59). |
| `/horror check sign open` | Check beside the same door if it is already open (№14 and №27). The command leaves doors untouched. |
| `/horror check head` | Search behind you or around a walkable corner, by default 4–14 blocks away. |
| `/horror check head behind [name]` or `/horror check head corner [name]` | Test just one route. For example, try `/horror check head behind Alex` on clear ground. For a corner, face down the first leg of a path with a solid wall hiding the bend. |
| `/horror check stop` | Cancel your pending checks and dismiss their visions. Ordinary events and previews stay active. |

The house door is the nearest intact door within 20 blocks of your current respawn bed. Height counts. An interior door can win even with a wall between it and the bed. A requested route never falls back to a different one. Wait for the placement coordinates or a failure hint before moving. Look directly at the vision for six ticks (about 0.3 seconds) within 16 blocks. Chat confirms discovery. For a head, turn away, look back, then move behind solid cover to check rotation and disappearance.

## World edits and hazards

Try these in a disposable world. Falls can kill you. Edits persist when you save.

| Command | What happens |
|---|---|
| `/horror reopen` | Aim at a closed, unpowered hand-operated door within 24 blocks. Stay nearby for two seconds. It opens for everyone and stays open. |
| `/horror dungeon` | Looks for a 5×5×5 empty volume with an extra block of air on all sides at the configured floor height (default Y=-59). Builds a room and moves you inside only if it fits. Overworld only. |
| `/horror bedrock` | Reuses bedrock or adds one isolated block in air at the configured height (default Y=319). Moves you on top if the landing is clear. Overworld only. |
| `/horror back` | Returns you to the first saved location from a manual dungeon or bedrock teleport. Blocked, flooded or unsupported return points stay available for another attempt. Return before leaving the server. Return points live in memory and are lost on restart. |

**Removed to protect player builds.** `/horror torches`, `/horror redstone`, `/horror leaves` and `/horror fire` return zero without changing the world. The same applies to `/breakTorches`, `/replaceTorches`, `/removeLeaves` and `/startRandomFire`. Old settings cannot restore these effects. See the [full list of changes](README.md#protecting-player-builds).

The operator command `/hitPlayerLightning <targets>` queues the cosmetic strike until each target has open sky or the request expires. Operator commands report the number of accepted targets. The `/placeSign` and `/placeHead` commands take maximum then minimum radius. Each target sees only their own vision. Searches take several ticks and recheck the view and terrain before sending. See the [event directory](docs/events.md) for each operator command's rule.

The original [operator commands](BEHAVIOR.md#operator-commands) are also registered. The legacy visitor commands `addFakeJoiner`, `listFakeJoiner` and `removeFakeJoiner` operate on the executing player’s visitors. From the console they cover all connected players. Public chat recording is on by default. Any TAB mimic can repeat suitable new public messages from the shared pool. Use `/resetMessages` to clear recorded chat and learned lines. See [server settings](README.md#server-administration).
