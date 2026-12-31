# Night Signals behavior

[Event directory](docs/events.md) · [Commands](COMMANDS.md) · [Settings](docs/settings.md)

## Who sees what?

| Audience | Effects | What lasts |
| --- | --- | --- |
| One player | Watchers, starers, TAB listings and chat, visitor stories, footsteps, mining, splashes, jumpscares, stuck doors and chest lids | Private sounds, messages and animations. The server restores the current block view when a temporary illusion ends. |
| Players tracking a visitor | [Roaming TAB double](README.md#fake-joins-in-tab) | Shared movement, name tag, optional locator marker and chest animations end with the visit. |
| Returning player | [Login changes](README.md#returning-after-an-hour-away) | Positions and item arrangements persist. Cave supplies are real. The closing lid is temporary. |
| Nearby players | Cosmetic lightning and The Stare | A visible bolt and thunder, or a group of mobs turning together. The Watcher in Following Gaze is private. |
| Everyone in the world | Real door openings, bed signs, dungeon rooms and bedrock platforms | Open doors and placed blocks persist. Only the selected player travels. |
| Everyone in the Overworld | Long night | A single shared clock pause. It ends on release or a global stop. |
| Visitors to a Backrooms level | [Shared terrain and marked crossings](docs/backrooms.md) | Each player keeps an individual return point. Crouch and look straight up for five seconds to leave. |

## Timing and cancellation

The default world grace period lasts three Minecraft days. A natural start normally gives the player a five-minute break. Successful random tick rolls wait in order, with one entry per event type. Rolls continue during encounters, searches and breaks. The first entry tries as soon as the player is free, then retries failed attempts every five seconds for up to five minutes. [Timing settings](docs/configuration.md#odds-time-and-shared-effects) explain the exceptions.

Use `/horror explain <id>` to check eligibility and pending work. Use `/horror stop` to end your session or `/horror stop all` to end all sessions and release long night. Placed blocks, saved history and jumpscare rotation progress survive these commands.

## Player writing

With the default settings, TAB mimics can repeat eligible [public chat](README.md#player-memory) under a different name. A [bed sign](README.md#a-sign-at-your-bed) can repeat text that its target previously wrote. Anyone can read the placed sign. Tell players about both features. The recording switches are `privacy.recordChat` and `privacy.recordSigns`.

## Operator commands

See [operator syntax and targets](COMMANDS.md#operator-commands) and [permissions](COMMANDS.md). Use the [manual-only preset](examples/manual-only/serversidehorror.json) for isolated tests.
