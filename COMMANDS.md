# Night Signals 0.5.61 · singleplayer and server commands for 26.3

[Installation and testing](README.md) · [Mod JAR](releases/night-signals-26.3-0.5.61.jar) · [Manual-only preset](examples/manual-only/serversidehorror.json)

The singleplayer owner can use `/horror` with cheats off. LAN guests and dedicated server players must be operators with gamemaster permissions or higher. The event whitelist never grants command access. Use `/horror help` or press Tab after `/horror ` to see the available commands.

## Target one online player

Use `/horror target <player> <event> [arguments]` in game or omit the slash at the server console. The target can be outside the [automatic event whitelist](docs/configuration.md#limit-automatic-events-to-specific-players) and needs no permissions. Without `target`, personal commands apply to the caller.

- `/horror target Alex steps` starts footsteps for Alex.
- `/horror target .Nickname door` arms a stuck door for that online player. Use the exact name shown in TAB.
- `/horror target Alex jumpscare 7` selects design 7.
- `/horror target Alex watcher peek` checks cover around Alex. Reports go to the issuer. Use `/horror target Alex watcher cancel` to cancel your pending attempt.
- `/horror target Alex stop` clears only Alex's session. Use `/horror target Alex back` for hazard returns or `/horror target Alex backrooms leave` for Backrooms returns.

Use the same event arguments and manual switches as the personal commands below. The jumpscare pool is a personal preference. Long night uses one clock for everyone and has no targeted form.

Manual tests skip automatic odds, world grace and personal cooldowns. They still respect the [configuration](docs/configuration.md), including hard disables, capabilities, dimensions and per-event manual switches. The timings, content and ranges below describe the defaults. Personal effects stay with the viewer. Long night and real world changes affect everyone. [Multiplayer events](README.md#multiplayer-events) covers shared visibility.

## Check a rule

- `/horror explain` reports the loaded config format and global switches.
- `/horror explain steps` reports that event's trigger, odds, command routes, personal queue position if waiting and recent failure in the current session. Substitute any [event ID](docs/events.md), for example `bed_sign` or `tab_join`.
- The diagnostic never attempts an effect. A permitted event can still need a clear view, loaded terrain, an unoccupied name or another physical condition.
- `/horror stop`, `/horror stop all`, dismissals and return commands remain available to authorized users when new events are off.

## Backrooms

[Backrooms](docs/backrooms.md) requires the Vanilla Backrooms room archive in `config`. Use `/horror backrooms` to enter Level 0. Select a level from 0 through 5 directly, for example `/horror backrooms 3` for the electrical station. Use `/horror backrooms boiler` for the boiler floor beneath the Level 5 hotel.

`/horror backrooms next` advances to the next level. `/horror backrooms room` moves within the current level. `/horror backrooms leave` returns to your original location and `/horror backrooms spawn` exits to world spawn. See [all destinations](docs/backrooms.md).

## Jumpscare designs

Try these in open space. Each [private flash](README.md#private-mask-displays) disappears all at once and stays fixed if you turn. Add a design number after either mode or omit it to draw from your pool.

| Command | What to watch for |
| --- | --- |
| `/horror jumpscare peripheral 3` | Bloodshot at a random height and angle along the left or right edge for two full ticks. |
| `/horror jumpscare distant 4` | Splinter at the darkest visible spot sampled 12 to 40 blocks away for three full ticks. |
| `/horror target Alex jumpscare distant` | Only Alex sees the distant flash. |

Use `/horror jumpscare` for a random design and placement. A number alone still randomizes placement. Peripheral flashes can try the opposite side or a different height. Distant flashes compare sky and block light in the direction you face. An explicit mode fails if the server cannot find a clear spot for the whole mask. The default rotation contains **1 Split mask, 3 Bloodshot, 4 Splinter, 6 The Swarm and 7 The Seam**. Each player draws all the designs in their pool before the next round. If there are two or more choices, the first pick in a new round always differs from the last pick of the previous round. A numbered command can repeat a design. It marks the design as seen in any active pool that includes it. Repeating a numbered command does not consume an additional slot in an unfinished cycle. The default cycle is saved per player in the world, shared between automatic and manual scares, and survives restarts.

| Command | Design | Reveal |
|---|---|---|
| `/horror jumpscare 1` | Split mask | The original dark mask appears instantly. |
| `/horror jumpscare 3` | Bloodshot | A single red eye with a vertical pupil. |
| `/horror jumpscare 4` | [Splinter](screenshots/04-splinter.png) | A cracked skull between curved spines. |
| `/horror jumpscare 6` | The Swarm | Ten amber eyes. |
| `/horror jumpscare 7` | [The Seam](screenshots/07-the-seam.png) | Five eyes peer through a tear in the air. |

Use `/horror jumpscare pool 3 4 7` to choose a personal rotation. Choose only IDs enabled on this server. This selection also applies to automatic jumpscares. Use `/horror jumpscare pool all` or `/horror jumpscare pool default` to resume your saved rotation over the server's allowed designs. Reordering the same pool keeps its progress. A server can disable overrides. Changing the pool never enables automatic scares.

## Scares you can try without editing blocks

| Command | What happens |
|---|---|
| `/horror jumpscare` | Draw a design from your shuffle pool. Look into open space. |
| `/horror bedsign` | Write a nonblank sign and set your spawn at a bed. Leave the next block past its foot clear over a solid floor. Place a real, shared oak sign with a random message from your own history. Operators can use `/horror target <player> bedsign` for that player's bed and writing. |
| `/horror knock [door\|window]` | Knock at a closed wooden door or a head-height window 4–12 blocks away. Within 20 seconds, approach within three blocks, aim for 0.75 seconds or open the door to guarantee a private response. Try `/horror target Alex knock window` for another player. |
| `/horror chest` | Stand within six blocks with an unused ordinary chest behind you. Turn quickly to see its private lid close after 1.5 seconds. |
| `/horror steps` | Seven [walking steps](README.md#footsteps) approach along a fixed line on flat ground. |
| `/horror sprint` | Six fast steps approach from eight to three blocks behind you. Turn or move to hear them follow. Use `/horror target <player> sprint` for other players. |
| `/horror mimic` | Walk for at least 33 seconds, then stop. Listen for [the mimic](README.md#mimic-footsteps) getting closer as it matches your rhythm, one extra step and a private shriek. |
| `/horror mining` | Start [phantom mining](README.md#phantom-mining) toward you. Also works as `/horror target Alex mining`. Checks below raised floors and bypasses daylight. The selected player hears the first hit immediately on the Blocks channel. If there is no concealed tunnel, try solid ground or a hillside. |
| `/horror door` | While out of combat, stand one or two blocks from a closed, unpowered [opaque door](README.md#stuck-doors). Use it within 30 seconds. Aim briefly first on Java. Tap directly on Bedrock. Wait for three heavy blows and click again after 2.1 seconds. |
| `/horror sound` or `/horror sound splash` | Turn away from open water 4-10 blocks away. Only the target hears [one splash](README.md#water-splash) on the Ambient channel in Java or the Players channel through Geyser. |
| `/horror watcher` | Request a [watcher](README.md#watchers) with the natural 20–50 block search and a hidden name tag. It favors cover near your crosshair and checks up to 15 blocks above and below you. Each failed check explains why in private chat. It retries every 5 seconds until you see **Наблюдатель появился.** (English **Watcher spawned.**) Retries check further candidates. Move or turn to restart near your aim. The success message names the reveal. |
| `/horror watcher step` | Walk out of hiding and stand watching. |
| `/horror watcher pass` | Cross between two hiding places. With only one usable hiding place the request waits for a crossing. |
| `/horror watcher peek` | Show the eyes with one side of the head, shoulder and torso still hidden. |
| `/horror watcher door` | Open a closed wooden or copper door, enter and shut it behind the watcher. Leave a clear path on both sides and opaque cover beside the door. Only the viewer sees and hears it. |
| `/horror watcher random` | Same as `/horror watcher`. The natural roll can substitute a step if a crossing is unavailable. |
| `/horror watcher cancel` | Cancel your pending request. This leaves active watchers and other events alone. |
| `/horror starer` | One immediate attempt at 20–50 blocks with a random skin and visible name. Choose a name with `/horror starer Alex` and optionally a reveal with `/horror starer Alex peek`. Herobrine and MarsThePlanet_ are excluded. An unknown name has no saved gear. |
| `/horror passing` | An anonymous adventurer walks or runs across a visible gap 12–30 blocks ahead. Stand facing a corridor with cover on both sides. The figure flees immediately within 12 blocks. |
| `/horror copy` | One immediate attempt at 20–50 blocks with your current skin, armor and both held items. Append a mode, for example `/horror copy step`. |
| `/horror join` | A fake TAB visitor and join message. A known offline player can also [roam in view of nearby players](README.md#fake-joins-in-tab). Defaults to an offline player, falling back to a fictional name. A visitor may stay silent, greet you, ask a question, request sleep, react or say goodbye. Edit [visitor dialogue](docs/configuration.md#visitor-dialogue) to change the lines. |
| `/horror join EchoVale 30` | Test a 30-second visit from EchoVale. TAB and chat stay private. Try public chat for a possible reaction. Use 1 to 3600 seconds or omit the duration for a random stay. Names can include a leading dot and must fit 16 characters. |
| `/horror join EchoVale 120 silent` | Silence chatter for the entire stay. Notices and roaming still work. |
| `/horror join EchoVale 120 normal` | Skip the full-visit silence roll. Each line can still be skipped. |
| `/horror chain void EchoVale` | Void Loop. Death notices accelerate into a short burst. The guest always leaves. |
| `/horror chain dimension EchoVale` | Wrong Dimension. Private Nether and End notices, a void death and departure. |
| `/horror chain other_you EchoVale` | The Other You. Two messages and a matching figure when nearby cover permits. |
| `/horror chain last_message EchoVale` | The Last Message. The greeting repeats 30 seconds after the guest leaves. |
| `/horror chain stop` | Cancel only your current [visitor sequence](docs/configuration.md#private-visitor-sequences). The name is optional on all four start commands. |
| `/horror leave EchoVale` | End this fake visit early without affecting other entries. A real player joining under the same name silently replaces their fake entry. |
| `/horror visitor` | A configured fake visitor speaks after about three seconds. |
| `/horror stare` | Freeze at least three nearby mobs within 32 blocks for 6–12 seconds, even in combat. All players see the same mobs. Following Gaze has a 10% chance. |
| `/horror stare watcher` | Force Following Gaze once, even with the manual-only preset. Stand near at least three eligible mobs with trees or walls 20–50 blocks behind either shoulder. Both manual commands must be enabled. If placement fails, the issuer receives the reason and the mobs look at an empty spot. |
| `/horror lightning` | Show a harmless bolt at your feet. Nearby players can see and hear it. Under cover the command fails without queuing a strike. |
| `/horror night` | Pauses the shared Overworld clock at midnight for everyone. Ends naturally or with `/horror stop all`. |
| `/horror stop` | Clears your active scares and personal grace period. Long night continues. From the server console without a player, this clears all effects. |
| `/horror stop all` | Clears everyone’s active scares and releases long night. World edits and future random events remain. |

## Simulate a return without logging out

Run `/horror away` in the Overworld to try a random enabled login effect. You can also pick one directly.

| Command | What happens |
| --- | --- |
| `/horror away shift` | Move to a safe spot 3–8 blocks from here. |
| `/horror away shuffle` | Move existing stacks around the hotbar, sometimes swapping one with the main inventory. |
| `/horror away chest` | Appear beside a random free chest within 32 blocks, facing it as the lid closes. Use `/horror back` to return. |
| `/horror away cave` | Move to a suitable loaded cave within 300 blocks and get the mining supplies. |

Stand still while the mod checks the area. Use Survival or Creative with no menu open. Travel can fail if there is no safe destination or the supplies will not fit. The test skips the hour offline and leaves your login history alone. It uses real positions and inventory. **`/horror back` restores position only.** A targeted test works the same way, for example `/horror target Alex away shift` followed by `/horror target Alex back`.

## World edits and hazards

Try these in a disposable world. Falls can kill you. Edits persist when you save.

| Command | What happens |
|---|---|
| `/horror reopen` | Aim at a closed, unpowered hand-operated door within 24 blocks. Stay nearby for two seconds. It opens for everyone and stays open. |
| `/horror dungeon` | Looks for a 5×5×5 empty volume with an extra block of air on all sides at the configured floor height (default Y=-59). Builds a room and moves you inside only if it fits. Overworld only. |
| `/horror attack` | Start a [staged attack](docs/configuration.md#staged-attack) above five hearts in darkness or near three monsters. The horde spreads out to your left, right and rear. Horde hits deal at least as much damage as they would against plain gold armor. The horde follows behind cover for up to 30 seconds. Get more than 35 blocks from every attacker to escape. Its hits spare your last half-heart. Staying at or below three hearts for three seconds can trigger a mimic death. Survivors step out of your view and watch the mimic until disconnect. Use `/horror target <player> attack` for another player. |
| `/horror archer` | Start the [archer](docs/configuration.md#archer) alone on dry ground above five hearts. It fires a guided arrow when spotted or after three seconds in position. A hit gives five seconds of Poison II. Use `/horror target <player> archer` for another player. |
| `/horror mimicdeath` | At three hearts or less in survival, bypass the natural delay and 5% chance to stage a private death and **disconnect** after three seconds on Java. Stand on clear ground away from lava and drops. Reconnect to return about ten blocks away with your original items and XP. See [low-health mimic](docs/configuration.md#enable-the-low-health-mimic). |
| `/horror bedrock` | Reuses bedrock or adds one isolated block in air at the configured height (default Y=319). Moves you on top if the landing is clear. Overworld only. |
| `/horror back` | Returns you to the first saved location from a manual dungeon, bedrock, away shift, away chest or away cave teleport. Blocked, flooded or unsupported return points stay available for another attempt. Return before leaving the server. Return points live in memory and are lost on restart. |
