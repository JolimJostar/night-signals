# Night Signals 0.4.50 · singleplayer and server commands for 26.3

[Installation and testing](README.md) · [Mod JAR](releases/night-signals-26.3-0.4.50.jar) · [Manual-only preset](examples/manual-only/serversidehorror.json)

In singleplayer, the world owner can run all `/horror` commands with cheats off. LAN guests and dedicated server players need gamemaster permissions or higher. In game, use `/horror help` or press Tab after `/horror `. The executing player is the target. From the server console, use `execute as PlayerName run horror steps` with a connected player's exact name. The console can run `horror help` and `horror stop` directly. No player needs an operator grant for a console-triggered effect.

Manual commands bypass random odds, event toggles and the grace period. Scares, sounds, watchers and fake visitors are personal. Long night and real world changes affect everyone. See [multiplayer events](README.md#multiplayer-events).

## Backrooms

Use `/horror backrooms` to enter Level 0. Select a level from 0 through 5 directly, for example `/horror backrooms 3` for the electrical station. Use `/horror backrooms boiler` for the boiler room.

`/horror backrooms next` advances to the next level. `/horror backrooms room` moves within the current level. `/horror backrooms leave` returns to your original location and `/horror backrooms spawn` exits to world spawn. See [all destinations](docs/backrooms.md).

## Jumpscare designs

[Particle handling](README.md#java-and-bedrock-particles) is automatic for Java and locally connected Geyser players. The same commands and rotation work on both editions.

Use `/horror jumpscare` for a random design. The default rotation contains **1 Split mask, 3 Bloodshot, 4 Splinter, 6 The Swarm and 7 The Seam**. Each player draws all the designs in their pool before the next round. If there are two or more choices, the first pick in a new round always differs from the last pick of the previous round. A numbered command always shows that design, even if already seen. It marks the design as seen in any active pool that includes it. Repeating a numbered command does not consume an additional slot in an unfinished cycle. The default cycle is saved per player in the world, shared between automatic and manual scares, and survives restarts.

| Command | Design | Reveal |
|---|---|---|
| `/horror jumpscare 1` | Split mask | The original dark mask appears instantly. |
| `/horror jumpscare 2` | [The Throat](screenshots/02-the-throat.png) | A single black maw opens between long hooked fangs. |
| `/horror jumpscare 3` | Bloodshot | A single red eye opens around a vertical pupil. |
| `/horror jumpscare 4` | [Splinter](screenshots/04-splinter.png) | A cracked skull opens its jaws between curved spines. |
| `/horror jumpscare 5` | [Starless](screenshots/05-starless.png) | Curved tendrils unfurl from the rim of a burning eclipse. |
| `/horror jumpscare 6` | The Swarm | Ten amber eyes open in waves. |
| `/horror jumpscare 7` | [The Seam](screenshots/07-the-seam.png) | A tear opens in the air and five eyes peer through it. |
| `/horror jumpscare 8` | [False Heaven](screenshots/08-false-heaven.png) | Six pale wings unfold around a vertical pupil. |

Use `/horror jumpscare pool 2 4 7` to choose a personal rotation. Replace the numbers with your own picks. This also sets the designs available for automatic jumpscares. Use `/horror jumpscare pool all` to include all eight or `/horror jumpscare pool default` to return to the five favorites. Closing the world or restarting the dedicated server restores the five favorites with their saved progress. Reordering the same pool keeps its progress. The command does not enable automatic scares.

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
| `/horror watcher` | Request a [watcher](README.md#watchers) with the natural 20–50 block search and a hidden name tag. It favors cover near your crosshair and checks up to 15 blocks above and below you. Each failed check explains why in private chat. It retries every 5 seconds until you see **Watcher spawned.** Move or turn to change the search. The success message names the reveal. |
| `/horror watcher step` | Walk out of hiding and stand watching. |
| `/horror watcher pass` | Cross between two hiding places. With only one usable hiding place the request waits for a crossing. |
| `/horror watcher peek` | Stop at the first clear line of sight around the edge. |
| `/horror watcher random` | Same as `/horror watcher`. The natural roll can substitute a step if a crossing is unavailable. |
| `/horror watcher cancel` | Cancel your pending request. This leaves active watchers and other events alone. |
| `/horror starer` | One immediate attempt at 20–50 blocks with a random skin and visible name. Choose a name with `/horror starer Alex` and optionally a reveal with `/horror starer Alex peek`. Herobrine and MarsThePlanet_ are excluded. An unknown name has no saved gear. |
| `/horror copy` | One immediate attempt at 20–50 blocks with your current skin, armor and both held items. Append a mode, for example `/horror copy step`. |
| `/horror join` | A fake TAB visitor and join message. Defaults to an offline player, falling back to a fictional name. No visitor chat. |
| `/horror join EchoVale 30` | Show EchoVale in your TAB list for 30 seconds. Use 1 to 3600 seconds or omit the duration for a random stay. Names can include a leading dot and must fit 16 characters. |
| `/horror leave EchoVale` | End this fake visit early without affecting other entries. A real player joining under the same name silently replaces their fake entry. |
| `/horror visitor` | A configured fake visitor speaks after about three seconds. |
| `/horror lightning` | Show a harmless bolt at your feet. Nearby players can see and hear it. There is no watcher or follow-up. Under cover the command fails without queuing a strike. |
| `/horror night` | Pauses the shared Overworld clock at midnight for everyone. Ends naturally or with `/horror stop all`. |
| `/horror stop` | Clears your active scares, pending follow-up and personal grace period. Long night continues. From the server console without a player, this clears all effects. |
| `/horror stop all` | Clears everyone’s active scares and releases long night. World edits and future random events remain. |

The operator command `/spawnFakePlayer` requests a watcher for every online player. Its targeted form `/spawnFakePlayer <targets> <name> <radius> <hideNametag> [step|pass|peek|random]` keeps the supplied settings. For example, `/spawnFakePlayer @s Alex 50 true pass` requests a crossing. Placement retries are per target, and only the issuer receives the reports. Invalid names and radii below 20 fail immediately.

## World edits and hazards

Try these in a disposable world. Fire, traps and falls can kill you. Edits persist when you save.

| Command | What happens |
|---|---|
| `/horror sign` | Places a message sign on a nearby clear floor. |
| `/horror head` | Places a configured player head. Optionally specify a name. |
| `/horror myhead` | Places your player head. |
| `/horror reopen` | Aim at a closed, unpowered hand-operated door within 24 blocks. Stay nearby for two seconds. It opens for everyone and stays open. |
| `/horror torches` | Breaks up to 12 normal torches within 10 blocks horizontally and 6 vertically. |
| `/horror redstone` | Converts nearby torches to redstone torches, which may power circuits. |
| `/horror leaves` | Removes natural leaves in a cube extending 12 blocks each way. |
| `/horror trap` | Places a random small trap on flat open ground and reports coordinates. Choose with `/horror trap 1` (door cage), `2` (cake cage), `3` (cauldrons) or `4` (explosive barrels). |
| `/horror fire` | Starts a fire if there is a concealed air space next to a flammable block within eight blocks. |
| `/horror dungeon` | Searches for deepslate to place an underground room and move you inside. Overworld only. |
| `/horror bedrock` | Places a bedrock block at Y=319 and moves you on top of it. Overworld only. |
| `/horror back` | Returns you to the first saved location from a manual dungeon or bedrock teleport. Return before leaving the server. Return points live in memory and are lost on restart. |

The operator command `/hitPlayerLightning <targets>` queues the same cosmetic strike until each target has open sky.

The original [operator commands](BEHAVIOR.md#operator-commands) are also registered. The legacy visitor commands `addFakeJoiner`, `listFakeJoiner` and `removeFakeJoiner` operate on the executing player’s visitors. From the console they cover all connected players. Real-chat recording and replay are off by default. See [server settings](README.md#server-administration).
