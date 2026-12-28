# Night Signals 0.2.0 · singleplayer commands

Put the [JAR](build/libs/night-signals-1.20.1-0.2.0.jar) in the mods folder of a **Minecraft Java 1.20.1** profile with **Fabric Loader 0.16.9 or newer**. Remove the previous Night Signals JAR or the original Server-Side Horror from that profile first. This build does not require Fabric API or Deimos.

The local world owner can use the new commands even with cheats off. Other players need permission level 2. Open chat and type `/horror` for help or `/horror ` then press Tab. You are the target. Commands bypass the initial wait, event toggles and random odds. Automatic events still run normally.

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
| `/horror join` | A fake TAB visitor and join message. Defaults to a past player or your name. Accepts a name, e.g. `/horror join Echo`. Can replay stored chat. |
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
| `/horror back` | Returns you to the first saved location from a manual dungeon or bedrock teleport. Use this before closing the world. |

The original [operator commands](BEHAVIOR.md#operator-commands) remain available with cheats. The original chat history behavior is enabled by default. Add `-Dnightsignals.disableChatHistory=true` to your launcher’s JVM arguments to disable recording and replay of real messages.
