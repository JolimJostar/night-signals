# Configuring Night Signals

Night Signals reads `config/serversidehorror.json` once at startup. On a dedicated server, edit the server copy. For singleplayer, edit the copy in that Minecraft instance. **Existing flat files keep working in place.** Restart the game or server after changes. Minecraft's `/reload` does not reload these settings.

[Event directory](events.md) · [Field reference](settings.md) · [Full defaults](../examples/serversidehorror.json) · [Manual-only preset](../examples/manual-only/serversidehorror.json) · [JSON Schema](../examples/serversidehorror.schema.json) · [Command guide](../COMMANDS.md)

## Choose the behavior you want

A v2 file can be short. Unspecified values use the defaults, including automatic events and shared world effects. Each complete example below can stand alone. Merge the keys you want into one object.

### Run only manual tests

```json
{
  "schemaVersion": 2,
  "natural": false
}
```

This suppresses automatic rolls, follow-ups, automatic door changes and world generation by the mod. The full manual-only preset also turns off every individual automatic switch. Re-enable those switches too when leaving that preset. Manual tests can still make permanent changes. Use a disposable world for hazards.

### Keep ambient effects and block world changes

```json
{
  "schemaVersion": 2,
  "capabilities": {
    "worldEdits": false,
    "hazards": false,
    "travel": false,
    "sharedTime": false,
    "structures": false
  },
  "families": { "watchers": false },
  "events": {
    "lightning": { "tuning": { "share": false } },
    "jumpscare": { "enabled": false }
  }
}
```

This denies all apparition variants and all jumpscares, even through commands and the preview. A remaining cosmetic bolt goes only to the target. The vanilla client plays its thunder. `privateSounds` controls private sound packets sent by this mod. It cannot mute a vanilla world sound or the thunder attached to a bolt. Set `events.lightning.enabled` to `false` to eliminate the strike.

### Tune mining without changing footsteps

```json
{
  "schemaVersion": 2,
  "events": {
    "steps": { "enabled": false },
    "mining": {
      "oneIn": 600000,
      "followUp": false,
      "cooldownSeconds": 900,
      "tuning": {
        "endings": [4, 0, 1, 0],
        "interrupt": [1, 0, 0, 0],
        "sprint": { "enabled": false },
        "torchTicks": 0
      }
    }
  }
}
```

The miner can end quietly or retreat on arrival, with relative weights of four to one. Digging toward it ends the encounter quietly. No mining torch or sprint appears. A separate `events.mimic` rule controls echoed steps. To silence all sprint layers while keeping the walk and mining, set `capabilities.sprints` to `false`.

### Give an event a home and a cast

```json
{
  "schemaVersion": 2,
  "naturalDimensions": { "include": ["minecraft:overworld"] },
  "events": {
    "visitor": {
      "excludedDimensions": ["minecraft:the_end"],
      "tuning": {
        "entries": [
          { "name": "Birch", "messages": ["Still here?", "Where is the door?"] },
          { "name": "Pine", "messages": [] }
        ],
        "announceLeave": false
      }
    },
    "backrooms": { "tuning": { "levels": [0, 2, 5], "boiler": false } }
  }
}
```

Automatic events run only in the Overworld. Manual tests remain possible elsewhere, except for this visitor in the End. The fictional visitor chooses from its own messages. An empty message list makes a silent entry. Each visitor type has its own `minMessageTicks` and `maxMessageTicks`. A visitor who leaves before the minimum stays silent. A positive `manualDelayTicks` overrides this range for a scripted self-test. Backrooms travel skips omitted levels. Existing saves and exits remain accessible.

### Visitor dialogue

The first startup creates [config/night-signals-chat.json](../src/main/resources/night-signals-chat.json). Edit that separate UTF-8 file and restart. Russian applies to everyone by default. Use `"language": "en"` for English.

Each time a visitor speaks, it addresses the real players online and the other guests in **your** TAB list. If you and the speaker are alone, the visitor uses `single`. One more real player or another visible TAB guest, even a silent one, switches the visitor to `group`. Guests private to another viewer never count. A join or departure during a reply delay changes the wording. Only you receive the message.

Each category under `ru` or `en` accepts its own pair of lists. You can use the same neutral phrase in both.

| List | Example |
| --- | --- |
| `greetings` | `{"single":["ку"], "group":["привет всем"]}` |
| `questions` | `{"single":["ты где?"], "group":["вы где?"]}` |
| `sleep` | `{"single":["ложись пж"], "group":["ложитесь пж"]}` |
| `goodbyes` | `{"single":["пока"], "group":["всем пока"]}` |
| `reactions` | `{"single":["ого", "ты серьёзно?"], "group":["ого", "вы серьёзно?"]}` |

Omitting a category keeps its bundled defaults. Within a pair, an empty or omitted list mutes that audience for the category. A single array such as `"reactions": ["ахах", "пон"]` still works. For old arrays and custom scripted messages, the mod checks common words such as `ты`, `вы` and `everyone` and treats unrecognized wording as neutral. Use explicit pairs for precise control. Existing files stay untouched.

Use up to 4096 plain single-line strings per list, each 1–256 characters. Commands are never executed. A malformed file disables TAB dialogue and logs a diagnostic without rewriting the file.

### Conversation chances

Set these values under `events.tab_join.tuning`. The mod checks `silentPercent` once on arrival. A silent visitor stays in TAB and keeps the usual arrival and departure notices. Other visitors roll separately for each opportunity, so they can skip a greeting and still reply.

| Setting | Default | When the roll happens |
| --- | --- | --- |
| `silentPercent` | 35 | Once per visit |
| `greetingPercent` | 65 | 2–12 seconds after joining, within the existing message delay bounds |
| `questionPercent` | 25 | Once during daytime, 15–90 seconds after joining |
| `sleepPercent` | 40 | Once if it is already night at question time or night falls later |
| `reactionPercent` | 30 | Once per eligible public chat message, with a 2–8 second reply delay |
| `goodbyePercent` | 20 | 2–8 seconds before a scheduled departure if there is time to speak |

Use 0 to skip an opportunity or 100 to take it whenever possible. Night runs from Overworld tick 13000 through 22999. Each viewer gets one potential responder and a six-second cooldown, including when the responder skips the line. Early reactions wait for the greeting window. A visitor leaves at least two seconds between lines and stops speaking after a goodbye. Manual dismissal skips the goodbye.

Use `events.tab_join.tuning.chat` to silence ordinary TAB dialogue. The wider `capabilities.visitorMessages` switch also controls join and leave announcements and the five sequences below. The separate fictional `/horror visitor` event keeps its own script.

### Private visitor sequences

Each sequence is an independent event in the visitors family. The default chance is one in 4,320,000 per eligible player tick for each event. Each uses its own `enabled`, `natural`, `oneIn`, `manual` and `cooldownSeconds` settings. Set `natural` to false to keep a sequence available only for testing. Use `tuning.speed` from 1 through 4 to speed up its timeline. An example path is `events.void_loop.tuning.speed`.

| Event ID | Test command | Default behavior |
| --- | --- | --- |
| `void_loop` | `/horror chain void Alex` | Optional greeting at 8 seconds (`tuning.greetingPercent`, default 40). The first void death appears after 40–50 seconds. Four more follow at shorter intervals, then a burst of 5–10. The guest always leaves. |
| `wrong_dimension` | `/horror chain dimension Alex` | Nether and End advancements appear, followed by a void death and departure at 16 seconds. |
| `reconnect` | `/horror chain reconnect Alex` | Three joins and three departures. The guest asks if they are connected before leaving for the last time. |
| `other_you` | `/horror chain other_you Alex` | The guest asks where you are, then says they see you. A matching figure can step out of cover 20–50 blocks away. If the search finds no safe entrance, the conversation still finishes. |
| `last_message` | `/horror chain last_message Alex` | After a greeting and a void death the guest leaves TAB. The same greeting arrives 30 seconds later. |

Omit the name to pick an offline player. Manual tests have fictional fallback names. One sequence can run per viewer. It never starts another event or clears chat. Only that viewer receives the packets. No deaths or advancements are recorded. The scripted lines are independent of ordinary visitor chat rolls and history. A real login under that name cancels pending cues, including after a departure. Use `/horror chain stop` to end the sequence without interrupting other visits.

### Learning from public chat

Starting with 0.5.5, a new ordinary public line recorded in this world can be spoken by **any TAB mimic**. Tell players that a mimic may repeat their words under another name. The sender and the mimic's name have no effect on selection.

- Each player's newest 50 public messages form the source, limited further by `privacy.historyLimit`. A marker in the world save identifies the new portion of each history. Earlier messages and server logs never enter the pool. The editable chat file stays untouched.
- The mod looks for greetings, questions (including common forms without a question mark), requests to sleep and short reactions. It considers plain lines up to 80 characters in the active language. Numbers, typical links, waypoints, mixed alphabets and unrecognized conversation stay out of mimic speech. Word matching is approximate and cannot catch all sensitive text.
- At delivery the mimic checks the category and the visible audience. Exact repeats count once while at least one copy remains in the retained histories. The learned reaction pool skips the message that triggered the reply. If there is no suitable match the configured list supplies the line. An empty configured list still silences that category for the selected audience.
- Set `events.tab_join.tuning.learnedOneIn` to `2` (default) to try a learned line half the time, `1` to try every time, or `0` to use only configured dialogue while recording continues. Larger values mean a one-in-N chance.
- Set `privacy.recordChat` to `false` or use `-Dnightsignals.disableChatHistory=true` to stop both recording and reuse. Stored lines remain available if recording resumes. Use `/resetMessages` to clear all saved chat and the shared pool, including during a pending visit. This preserves locations, login statistics and authored lines.

## Which switch wins?

| Desired outcome | Setting |
| --- | --- |
| Block all new activity, including commands | `enabled: false` at the root |
| Block all variants of one family | For example, `families.watchers: false` |
| Block one event on every route | `events.<id>.enabled: false` |
| Allow commands only for this event | Set its `natural` and, if present, `followUp` to `false` |
| Prevent self tests and legacy commands for one event | Set its `manual` to `false` |
| Keep the self test and block the old operator command | For events with both spellings, set `operatorCommand` to `false` |
| Keep the operator command and block the self test | For events with both spellings, set `selfCommand` to `false`. This also blocks that step of the manual preview |
| Disable only the old operator event commands | `legacyCommands: false` at the root |
| Keep one event from initiating a pair | Set its `startsEscalation` to `false` |
| Disable all automatic pairs and keep personal breaks | `escalation.enabled: false` and `escalation.graceEnabled: true` |
| Keep every automatic event out of a dimension | Add the dimension ID to `naturalDimensions.exclude` |
| Restrict one event, including commands | Set its `dimensions` or `excludedDimensions`. Exclusions win |
| Mute visitor arrival, departure and speech | `capabilities.visitorMessages: false` |

A veto at any applicable layer wins. Commands still require the original permissions and a valid physical site. They skip automatic odds, world grace, personal grace and automatic reuse timers. Legacy target commands can use different physical checks or queue behavior from self tests. For example, `/horror lightning` fails indoors while `/hitPlayerLightning` can wait for the sky to clear. `/horror escalation` also requires both manual steps and manual jumpscares.

Dimension lists use source dimension IDs. For example, Level 2 uses `serversidehorror:vanilla_backrooms/level_2`. An empty include list allows all dimensions. Filtering an event never grants permission to use it in an unsupported world. Join hazards and the clock still require the Overworld. Use `backrooms.tuning.levels` under `events` for destination policy.

## Block protection

No setting can enable `break_torches`, `replace_torches`, `leaves`, `fire` or `structure_markers`. The parser accepts the old fields, including `limits.maxQueuedEdits`, for compatibility. The old commands return zero and `/horror explain break_torches` reports the removal.

Night Signals ignores both old trap sections and the flat trap keys. Export drops them without modifying the input file. Existing traps in saved chunks remain in place and can still activate.

## Odds, time and shared effects

- `oneIn` is a denominator per eligible trigger. A value of `1` forces an attempt. A zero skips the natural roll. Follow-up permission is independent. A roll can still fail when no suitable location or target exists. See [automatic defaults](events.md#automatic-defaults) for trigger units and order.
- `graceDays` counts 24,000-tick days of world age. At the default of 3, affected rolls begin after tick 72,000. Use `-1` for no world grace. Each automatic event can opt out with `worldGrace`.
- A natural opener can schedule **one** different follower. The available follower kinds are watcher, mining, steps, mimic and jumpscare. Set `followUpWeight` on a follower to change its share of eligible draws. The default is 1. A weight of 3 gives three times the first-draw probability of a weight of 1, and zero excludes it. Failed attempts can fall through to another candidate. The director avoids repeating the opener or another watcher variant. Time spent waiting for a follower is bounded. The old two-event behavior and its manual preview remain the only sequences.
- Personal grace is a break between automatic encounters. `cooldownSeconds` instead limits reuse of one event. Session timers clear on personal stop or session end. The stuck-door reuse timer persists in the world. Chest lids and stuck doors pause the personal director while active.
- A queued scan, pending scare or waiting bolt has not committed its effect. Failed attempts spend no mask or reuse delay. Once a real edit succeeds it stays in the world. `limits` bounds terrain searches, queues and retries. `scanBlocksPerTick` and `scanRaysPerTick` cap block visits and visibility tests across one viewer's deferred searches. The matching `PerServerTick` fields share a budget across viewers. Final placement checks run separately. A lower budget can make a search reach `scanTimeoutTicks` before it finishes. Decoration and operator sound searches reject a radius over `limits.maxRadius`. Template placement clamps its radius to that limit. Watcher and sound-effect geometry have separate bounds.
- Allowlist values constrain commands too. A zero entry in a weight list removes that branch. Positions matter, especially the different orders in the mining `interrupt` and `endings` lists. Setting all weights to zero gives a quiet fallback where available. A disabled design, template or reveal cannot be forced by number or name.

## Migration and validation

With Python 3.10+ and JDK 25, run these from the project root. Substitute the actual input and a new output path. The standalone checker reuses the verified Gson library from a build or downloads that pinned library from Maven Central.

```powershell
python tools/test_config.py --validate "config/serversidehorror.json"
python tools/test_config.py --export "config/serversidehorror.json" "serversidehorror.v2.json"
python tools/test_config.py --validate "serversidehorror.v2.json"
```

Export creates a complete v2 copy. It refuses to overwrite the output or change the input. Review the copy, preserve the original outside the instance and replace the active file only when ready. Keep the original for any downgrade. The previous binary understands only the original format. As with any upgrade, back up your save first. Version 0.5.0 reads the original three saved-data files on Minecraft 26.3. It cannot recover a missing or previously overwritten record.

- A nonempty unversioned object with recognized flat keys uses the old reader. Missing mimic, stuck door, haunted doors and haunted chests switches inherit `fake_steps_enable` once during translation. The door switch populates two independent rules. Explicit values win.
- Flat enable flags map to automatic activity and applicable follow-ups. They keep manual tests available. The flat escalation switch controls both the pair and the personal break. An all-off flat preset also closes the global automatic gate.
- Flat and v2 files can still contain removed settings. [Block protection](../README.md#protecting-player-builds) takes precedence. Bedrock joins default to no natural rolls. Negative flat chance denominators become zero. Old timers are clamped to the supported range. [The mapping table](events.md#flat-config-keys) lists the chance and enable keys.
- Flat signs, heads, visitor lines and sound lists migrate into the corresponding tuning sections. Visitor names also seed an independent TAB fallback list. Retired `starer_list` and `backrooms_extra_layouts` remain inert. The reader reports unrecognized legacy keys and filtered malformed names without logging message bodies.
- Public chat recording defaults to on. Tell players about recording. Existing v2 files with `privacy.recordChat` set to `false` keep recording disabled. Old `privacy.replayChat` and `events.tab_join.tuning.replayOneIn` values are accepted and ignored. Flat files inherit the same recording default. The JVM option `-Dnightsignals.disableChatHistory=true` disables recording in all formats.
- `privacy.historyLimit` defaults to 50 public lines per UUID. Existing values above 50 are accepted and capped at 50. A lower limit narrows the shared pool on the next lookup and trims that speaker's history on the next write. Repeated messages count separately. Anonymous pre-upgrade lines remain separate. `/resetMessages` clears both collections without changing locations or login statistics. Server logs are separate.
- [Player memory](../README.md#player-memory) records personal spawn, bed and logout locations with `privacy.rememberLocations` and aggregate session statistics with `privacy.rememberLogins`. Both default to true. The master switch disables all new observations.

Use valid UTF-8 JSON with `"schemaVersion": 2` for nested settings. Avoid duplicate keys, comments, trailing commas, unknown options and mixing flat keys with v2 groups. Point your editor at the schema externally. The Java checker also validates cross-field rules such as minimums, maximums and stride lengths.

## Diagnose and recover

1. Run `/horror explain` for the loaded format and master switches. Try `/horror explain mining` for route decisions, odds and recent failure information in your current session. The command does not roll or start the event.
2. A missing file creates full defaults. An empty object `{}` also selects defaults. An unreadable, malformed, unsupported or over-4-MiB file disables new activity and stays untouched. Look for the field path or parse error in the server log, validate a correction and restart. Deleting a broken file would restore automatic defaults.
3. `/horror stop` clears your session. `/horror stop all` clears everyone and releases a clock pause owned by Night Signals. A console `horror stop` is global. These commands do not roll back edits or reset saved design history.
4. Keep the usual permissions for recovery. `/horror back` uses the manual Overworld return point. `/horror backrooms leave` and `/horror backrooms spawn` handle a normal return and emergency exit. Disabling new entries preserves recovery for players who logged out inside.

## Sign locations

Under `events.sign.tuning`, `texts` is the general list and the source for `/horror sign`. Each string holds up to four lines separated by `\n`. The complete stock list follows the server language. For compatibility the 14 stock entries here still include six home messages. The other eight, including a blank four-line sign, are eligible for ordinary placements and the manual preview. The six home messages can only appear through an automatic or ranged location search. Long stock lines use the built-in uniform font to keep all the words on the intended row.

The viewer is included in the current online count. The group sign is available only for two or three real players. It lists the viewer first, then the other players on separate lines. For two people the fourth line stays blank. The audience is checked when the sign appears, even if the search took several ticks. Private TAB visitors and offline players never count. The “I thought you were alone” sign addresses the viewer with company. “Only you remain” addresses a solo viewer. “Tell … I waited” names a different online player.

The full old 25-message default upgrades in memory in both flat and v2 files, including the old Windows encoding variant. An edited general list stays literal and does not inherit new location messages. Empty lists stay empty. Explicit custom location messages are preserved.

The bed question and logout message have independent lists. The additional custom home list starts empty. Automatic and ranged sign searches can use these lists when `privacy.rememberLocations` is enabled. They only use the target player's own memories in the current dimension.

| List | Required location |
|---|---|
| `bedTexts` | The bed question appears within three blocks of the last verified bed, still present |
| `homeTexts` | Under cover on the same floor within six blocks of the respawn bed, with a door in range |
| `logoutTexts` | The disappearance message appears within three blocks of the last recorded logout |

### House entrances

Home signs use your **current respawn bed** in this dimension. The bed must still exist and be loaded. Respawn anchors, forced points, world spawn and previous beds do not qualify. The location privacy setting also applies.

The closest intact door in loaded terrain within 20 blocks of the bed counts as the house door. Distance is measured in three dimensions from the bed to the lower door block. Ties use the lowest Y, then Z, then X. Interior, powered and iron doors count. Walls, roofs, door frames and paths have no effect on door selection. The same door is used for all six messages. A closed door or a poor sign location never redirects the search to a farther door.

| Review numbers | Text | Required site |
|---|---|---|
| 14, 27 | Дверь была открыта · Ты оставил дверь открытой | Beside the selected door, only while open |
| 15, 26 | Я внутри · Мне здесь нравится | Under a solid block 2–8 blocks above the sign, on the same floor within six blocks of the bed |
| 29, 59 | С возвращением · Ты вернулся. Я ждал. | Beside the selected door, open or closed |

Door signs sit one block beyond the door on the side away from the bed and one block to the left or right. When both sides are equally far from the bed, the door facing breaks the tie. These are independent sign placements. The sign event checks the site again before sending its private packets. It never opens a door, checks who opened it or schedules a sign on chunk load.

With eligible context and general messages, each pool type gets half the attempts. A contextual attempt picks one eligible location type uniformly. It still respects the search radius and the viewer's field of view. If the site fails validation, that message is skipped. An empty general list allows only contextual searches. Previous `startsEscalation` values for signs and heads are ignored.
