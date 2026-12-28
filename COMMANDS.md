# Night Signals 0.3.1 Р’В· singleplayer and server commands for 26.3

[Installation and testing](README.md) Р’В· [Mod JAR](build/libs/night-signals-26.3-0.3.1.jar) Р’В· [Manual-only preset](examples/manual-only/serversidehorror.json)

In singleplayer, the world owner can run all `/horror` commands with cheats off. LAN guests and dedicated server players need gamemaster permissions or higher. In game, use `/horror help` or press Tab after `/horror `. The executing player is the target. From the server console, use `execute as PlayerName run horror steps` with a connected player's exact name. The console can run `horror help` and `horror stop` directly. No player needs an operator grant for a console-triggered effect.

Manual commands bypass random odds, event toggles and the grace period. Fake joins and messages, clock changes, and stop affect the server. Other players may see watchers and nearby world effects.

## Scares you can try without editing blocks

| Command | What happens |
|---|---|
| `/horror jumpscare` | Immediate particle mask and cave sound. Look straight ahead. |
| `/horror steps` | Footsteps approach from behind. Stand on solid ground. |
| `/horror mining` | A sequence of nearby block-breaking sounds. |
| `/horror sound` | A random ambient scare within five blocks on each axis. |
| `/horror watcher` | A silent, nameless watcher. Try an open area. |
| `/horror starer` | A watcher from the configured list. You can specify a name, e.g. `/horror starer Alex`. |
| `/horror copy` | A watcher with your own appearance. |
| `/horror join` | A fake TAB visitor and join message. Defaults to a past player or your name. Accepts a name, e.g. `/horror join Echo`. Can replay stored chat only when enabled. |
| `/horror visitor` | A configured fake visitor speaks after about three seconds. |
| `/horror night` | Sets the Overworld to midnight and pauses daylight until the event ends or you use stop. |
| `/horror stop` | Clears current watchers, visitors and queued effects globally, and releases a long night. It does not reverse world edits, restore the original time, or disable future random events. |

## World edits and hazards

Try these in a disposable world. Lightning, fire, traps and falls can kill you. Edits persist when you save.

| Command | What happens |
|---|---|
| `/horror sign` | Places a message sign on a nearby clear floor. |
| `/horror head` | Places a configured player head. Optionally specify a name. |
| `/horror myhead` | Places your player head. |
| `/horror torches` | Breaks up to 12 normal torches within 10 blocks horizontally and 6 vertically. |
| `/horror redstone` | Converts nearby torches to redstone torches, which may power circuits. |
| `/horror leaves` | Removes natural leaves in a cube extending 12 blocks each way. |
| `/horror trap` | Places a random small trap on flat open ground and reports coordinates. Choose with `/horror trap 1` (door cage), `2` (cake cage), `3` (cauldrons) or `4` (explosive barrels). |
| `/horror lightning` | A real strike if you have open sky. |
| `/horror fire` | Starts a fire if there is a concealed air space next to a flammable block within eight blocks. |
| `/horror dungeon` | Searches for deepslate to place an underground room and move you inside. Overworld only. |
| `/horror bedrock` | Places a bedrock block at Y=319 and moves you on top of it. Overworld only. |
| `/horror back` | Returns you to the first saved location from a manual dungeon or bedrock teleport. Return before leaving the server. Return points live in memory and are lost on restart. |

The original [operator commands](BEHAVIOR.md#operator-commands) are also registered. Real-chat recording and replay are off by default. See [server settings](README.md#server-administration).
