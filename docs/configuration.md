# Configuring Night Signals

Night Signals reads `config/serversidehorror.json` once at startup. On a dedicated server, edit the server copy. For singleplayer, edit the copy in that Minecraft instance. **Existing flat files keep working in place.** Restart the game or server after changes. Minecraft's `/reload` does not reload these settings.

[Event directory](events.md) · [Field reference](settings.md) · [Default settings](../examples/serversidehorror.json) · [Manual-only preset](../examples/manual-only/serversidehorror.json) · [JSON Schema](../examples/serversidehorror.schema.json) · [Command guide](../COMMANDS.md)

## Choose the behavior you want

A v2 file can be short. Unspecified values use the defaults, including automatic events and shared world effects. Each complete example below can stand alone. Merge the keys you want into one object.

### Limit automatic events to specific players

```json
{
  "schemaVersion": 2,
  "eventWhitelist": ["Alex"]
}
```

Add `eventWhitelist` at the top level of a v2 or legacy file. Match each online profile name exactly, including capitalization and any leading dot. Omit the field or use `[]` to let everyone trigger automatic events. Restart after editing. This setting leaves server admission, command permissions, world grace and existing event switches unchanged.

Only listed players can trigger automatic personal events or collect rolls during grace. With a nonempty list, automatic long night requires a listed player in the Overworld. Chunk unload has no identifiable player, so it cannot reopen doors while the list is restricted. Shared time, real doors, bed signs, mobs and nearby lightning remain visible to others. Operators can [target an online player](../COMMANDS.md#target-one-online-player) regardless of the list.

### Enable the low-health mimic

This hazard disconnects the player. Automatic starts are off by default. To enable them, merge this into the v2 configuration.

```json
{
  "schemaVersion": 2,
  "events": {
    "mimic_death": {
      "natural": true,
      "oneIn": 1,
      "tuning": { "maxHealth": 4 }
    }
  }
}
```

The example attempts the event once when health including absorption drops to two hearts or less. After knockback, the check waits for the player to land. Logging in with low health never triggers another attempt. Heal above the threshold to rearm it. The automatic whitelist, world and personal grace, hazards and travel switches still apply.

Use `/horror mimicdeath` to test it in survival on an open, level patch of ground. Stand away from lava, ledges and the world floor, with a clear path in front. Keep the crafting grid and cursor empty. The command uses the same health and terrain checks. An operator can use `/horror target <player> stop` to dismiss the scene before disconnection.

The player sees their own name on both sides of a vanilla death message. Only the viewer sees the double and the apparent drops. The server saves the living player and freezes normal player ticks, damage and actions. The Java respawn button becomes clickable but cannot respawn a living player. After 60 server ticks, the connection closes with a duplicate-login message. Detected Geyser players disconnect immediately because their death screen is translated separately.

At the next login the mod checks for a clear, supported spot about ten blocks away and turns the player around. If no safe spot remains, the vanilla login position is kept. This return takes precedence over ordinary join events. No blocks are changed.

### Run only manual tests

```json
{
  "schemaVersion": 2,
  "natural": false
}
```

This suppresses automatic rolls and automatic door changes. The full manual-only preset also turns off every individual automatic switch. Re-enable those switches too when leaving that preset. Manual tests can still make permanent changes. Use a disposable world for hazards.

### Keep ambient effects and block world changes

```json
{
  "schemaVersion": 2,
  "capabilities": {
    "worldEdits": false,
    "hazards": false,
    "travel": false,
    "sharedTime": false
  },
  "families": { "watchers": false },
  "events": {
    "lightning": { "tuning": { "share": false } },
    "jumpscare": { "enabled": false }
  }
}
```

This denies all apparition variants and all jumpscares, including command requests. A remaining cosmetic bolt goes only to the target. The vanilla client plays its thunder. `privateSounds` controls private sound packets sent by this mod. It cannot mute a vanilla world sound or the thunder attached to a bolt. Set `events.lightning.enabled` to `false` to eliminate the strike.

### Configure walking and sprinting separately

`events.steps` controls walking. `events.sprint` controls fast footsteps behind the listener. Each has its own commands, cooldown and automatic chance of 1 in 500,000 per eligible tick.

When importing older v2 footsteps settings, the reader builds independent walking and sprint rules in memory. An explicit `events.sprint` rule takes precedence. The original file stays untouched.

### Tune mining without changing footsteps

```json
{
  "schemaVersion": 2,
  "events": {
    "steps": { "enabled": false },
    "mining": {
      "oneIn": 600000,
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

In this example, automatic events run only in the Overworld. Manual tests remain possible elsewhere, except for this visitor in the End. The fictional visitor chooses from its own messages. An empty message list makes a silent entry. Each visitor type has its own `minMessageTicks` and `maxMessageTicks`. A visitor who leaves before the minimum stays silent. A positive `manualDelayTicks` overrides this range for a scripted self-test. Backrooms travel skips omitted levels. Existing saves and exits remain accessible.

[Backrooms](backrooms.md) needs no separate data file. Under `events.backrooms.tuning`, `noclip` enables Overworld entry after `suffocationHits` accepted hits (default 3). Set `automaticTransitions` to false to disable marked floors. A global Overworld-only filter also prevents automatic crossings inside the levels. Crouching while looking straight up for five seconds still works for recovery.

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

Use `events.tab_join.tuning.chat` to silence ordinary TAB dialogue. The wider `capabilities.visitorMessages` switch also controls join and leave announcements and the four sequences below. The separate fictional `/horror visitor` event keeps its own script.

### Private visitor sequences

Each sequence is an independent event in the visitors family. The default chance is one in 4,320,000 per eligible player tick for each event. Each uses its own `enabled`, `natural`, `oneIn`, `manual` and `cooldownSeconds` settings. Set `natural` to false to keep a sequence available only for testing. Use `tuning.speed` from 1 through 4 to speed up its timeline. An example path is `events.void_loop.tuning.speed`.

| Event ID | Test command | Default behavior |
| --- | --- | --- |
| `void_loop` | `/horror chain void Alex` | Optional greeting at 8 seconds (`tuning.greetingPercent`, default 40). The first void death appears after 40–50 seconds. Four more follow at shorter intervals, then a burst of 5–10. Only the last notice names the guest twice. The guest always leaves. |
| `wrong_dimension` | `/horror chain dimension Alex` | Nether and End advancements appear, then “Alex fell out of the world while fighting Alex”. The guest leaves at 16 seconds. |
| `other_you` | `/horror chain other_you Alex` | The guest asks where you are, then says they see you. A matching figure can step out of cover 20–50 blocks away. If the search finds no safe entrance, the conversation still finishes. |
| `last_message` | `/horror chain last_message Alex` | After a greeting, one of five death notices names the guest as both victim and attacker. The guest leaves TAB and repeats the greeting 30 seconds later. |

Omit the name to pick an offline player. Manual tests have fictional fallback names. One sequence can run per viewer. It never starts another event or clears chat. Only that viewer receives the packets. No deaths or advancements are recorded. The scripted lines are independent of ordinary visitor chat rolls and history. A real login under that name cancels pending cues, including after a departure. Use `/horror chain stop` to end the sequence without interrupting other visits.

### Learning from public chat

A new ordinary public line recorded in this world can be spoken by **any TAB mimic**. Tell players that a mimic may repeat their words under another name. The sender and the mimic's name have no effect on selection.

- Each player's newest 50 public messages form the source, limited further by `privacy.historyLimit`. A marker in the world save identifies the new portion of each history. Earlier messages and server logs never enter the pool. The editable chat file stays untouched.
- The mod looks for greetings, questions (including common forms without a question mark), requests to sleep and short reactions. It considers plain lines up to 80 characters in the active language. Numbers, typical links, waypoints, mixed alphabets and unrecognized conversation stay out of mimic speech. Word matching is approximate and cannot catch all sensitive text.
- At delivery the mimic checks the category and the visible audience. Exact repeats count once while at least one copy remains in the retained histories. The learned reaction pool skips the message that triggered the reply. If there is no suitable match the configured list supplies the line. An empty configured list still silences that category for the selected audience.
- Set `events.tab_join.tuning.learnedOneIn` to `2` (default) to try a learned line half the time, `1` to try every time, or `0` to use only configured dialogue while recording continues. Larger values mean a one-in-N chance.
- Set `privacy.recordChat` to `false` or use `-Dnightsignals.disableChatHistory=true` to stop both recording and reuse. Stored lines remain available if recording resumes. Use `/resetMessages` to clear all saved chat and the shared pool, including during a pending visit. This preserves locations, login statistics and authored lines.

## Sign history

`privacy.recordSigns` defaults to `true`. Tell players that written sign text can reappear on a real sign anyone can read. Night Signals saves every nonblank changed side by author UUID in the world's `serversidehorror/sign_history.dat`. It keeps the four lines and their vanilla filtered versions, without formatting or actions. Each saved edit has equal weight. There is no automatic expiry. Removing a sign or clearing chat leaves the stored writing intact.

Set `privacy.recordSigns` to `false` to suspend recording and reuse while retaining the saved history. To keep recording but prevent placement, disable `events.bed_sign.enabled`. Set `events.bed_sign.natural` to `false` for manual placement only. The event respects `capabilities.worldEdits`. The automatic whitelist controls rolls independently of recording. The current respawn point comes from Minecraft. The event never uses a previous bed after a respawn change.

## Which switch wins?

| Desired outcome | Setting |
| --- | --- |
| Block all new activity, including commands | `enabled: false` at the root |
| Block all variants of one family | For example, `families.watchers: false` |
| Block one event on every route | `events.<id>.enabled: false` |
| Allow commands only for this event | Set its `natural` to `false`. For Watchers also disable `pacing.gazeWatcher` to disable the reveal during The Stare |
| Prevent self tests and legacy commands for one event | Set its `manual` to `false` |
| Keep the self test and block the old operator command | For events with both spellings, set `operatorCommand` to `false` |
| Keep the operator command and block the self test | For events with both spellings, set `selfCommand` to `false` |
| Disable only the old operator event commands | `legacyCommands: false` at the root |
| Keep every automatic event out of a dimension | Add the dimension ID to `naturalDimensions.exclude` |
| Restrict one event, including commands | Set its `dimensions` or `excludedDimensions`. Exclusions win |
| Mute visitor arrival, departure and speech | `capabilities.visitorMessages: false` |

A veto at any applicable layer wins. Commands still require the original permissions and a valid physical site. They skip automatic odds, world grace, personal grace and automatic reuse timers. Legacy target commands can use different physical checks or queue behavior from self tests. For example, `/horror lightning` fails indoors while `/hitPlayerLightning` can wait for the sky to clear.

Dimension lists use source dimension IDs. For example, Level 2 uses `serversidehorror:vanilla_backrooms/level_2`. An empty include list allows all dimensions. Filtering an event never grants permission to use it in an unsupported world. Join hazards and the clock still require the Overworld. Use `backrooms.tuning.levels` under `events` for destination policy.

## Block protection

Set `capabilities.worldEdits` to `false` to block bed signs, real door openings and the dungeon and bedrock placements. Private illusions leave blocks intact. The Overworld uses vanilla generation and `/locate`. Backrooms terrain generates only in its own dimensions. See [placement checks](../README.md#protecting-player-builds).

## Odds, time and shared effects

- `oneIn` is a denominator per eligible trigger. A value of `1` forces an attempt. A zero skips the natural roll. A roll can still fail when no suitable location or target exists. See [automatic defaults](events.md#automatic-defaults) for trigger units and order.
- `graceDays` counts 24,000-tick days of world age. At the default of 3, affected rolls begin after tick 72,000. Use `-1` for no world grace. Each automatic event can opt out with `worldGrace`.
- Automatic rolls are independent. Following Gaze gives The Stare one Watcher attempt when `pacing.gazeWatcher` allows it. Mining endings and the four private visitor stories have their own scripts.
- Personal grace begins when an automatic event starts. Set `pacing.graceSeconds` to change its 300-second duration, `pacing.graceEnabled` to switch it off globally, or `personalGrace` to opt one event out. `cooldownSeconds` instead limits reuse of one event. Session timers clear on personal stop or session end. The stuck-door reuse timer persists in the world. Chest lids, stuck doors, The Stare and visitor stories pause the timer while active.
- During personal grace, successful random tick rolls enter a private queue in roll order. A type already waiting keeps its place. World grace still blocks affected rolls. Disabled events, active reuse timers and pending requests of the same type cannot add entries. Door interactions, login triggers, Backrooms crossings, shared clock events and commands bypass this queue.
- The front entry gets a fresh suitability check on the last tick of the break. It has up to 72,000 server ticks (one hour at 20 TPS), with retries every 100 ticks. Fresh random rolls wait while the front entry is retrying. An in-progress search or reveal keeps its place until it starts or fails. Each event keeps its own timing rules, such as the chest delay and steady view for a jumpscare.
- A successful start consumes that entry and applies normal personal grace. Expired or disabled entries give way to the next entry. Its retry hour starts when it gets its own turn. Leaving the session, changing dimensions, dying or using `/horror stop` clears the queue. Use `/horror explain <id>` to see a waiting event’s position.
- A queued scan, pending scare or waiting bolt has not committed its effect. Failed attempts spend no mask or reuse delay. Once a real edit succeeds it stays in the world. `limits` bounds terrain searches, queues and retries. `scanBlocksPerTick` and `scanRaysPerTick` cap block visits and visibility tests across one viewer's deferred searches. The matching `PerServerTick` fields share a budget across viewers. Final placement checks run separately. A lower budget can make a search reach `scanTimeoutTicks` before it finishes. Operator sound searches reject a radius over `limits.maxRadius`. Template placement clamps its radius to that limit. Watcher and sound-effect geometry have separate bounds.
- Allowlist values constrain commands too. A zero entry in a weight list removes that branch. Positions matter, especially the different orders in the mining `interrupt` and `endings` lists. Setting all weights to zero gives a quiet fallback where available. A disabled design or reveal cannot be forced by number or name.

## Migration and validation

With Python 3.10+ and JDK 25, run these from the project root. Substitute the actual input and a new output path. The standalone checker reuses the verified Gson library from a build or downloads that pinned library from Maven Central.

```powershell
python tools/test_config.py --validate "config/serversidehorror.json"
python tools/test_config.py --export "config/serversidehorror.json" "serversidehorror.v2.json"
python tools/test_config.py --validate "serversidehorror.v2.json"
```

Export resolves missing settings and writes a new file. It leaves the input unchanged and refuses to overwrite an existing output. Back up the original file and world before switching. The examples show usable settings. A full export or first-run file also includes compatibility fields marked deprecated in the schema.

- A nonempty unversioned object with recognized flat keys uses the old reader. Missing mimic, stuck door, haunted doors and haunted chests switches inherit `fake_steps_enable` once during translation. Walking and sprinting both inherit the old step switch and chance. The door switch populates two independent rules. Explicit values win.
- Flat enable flags control automatic activity. Manual tests stay available. An all-off flat preset closes the global automatic gate. See the [mapping table](events.md#flat-config-keys).
- Check `pacing.graceEnabled`, `pacing.graceSeconds` and `pacing.gazeWatcher` after migration. Explicit v2 pacing values take precedence. The reader clamps timers to supported ranges and treats negative flat odds as zero.
- Flat visitor lines and sound lists migrate into their tuning sections. Visitor names also seed the TAB fallback list. The reader reports unrecognized keys and filtered names without logging message bodies.
- Public chat recording defaults to on. Tell players about recording. Existing v2 files with `privacy.recordChat` set to `false` keep recording disabled. Flat files inherit the same recording default. The JVM option `-Dnightsignals.disableChatHistory=true` disables recording in all formats.
- `privacy.historyLimit` defaults to 50 public lines per UUID. Existing values above 50 are accepted and capped at 50. A lower limit narrows the shared pool on the next lookup and trims that speaker's history on the next write. Repeated messages count separately. Anonymous pre-upgrade lines remain separate. `/resetMessages` clears both collections without changing locations or login statistics. Server logs are separate.
- [Player memory](../README.md#player-memory) records personal spawn, bed and logout locations with `privacy.rememberLocations` and aggregate session statistics with `privacy.rememberLogins`. Both default to true. The master switch disables all new observations.

Use valid UTF-8 JSON with `"schemaVersion": 2` for nested settings. Avoid duplicate keys, comments, trailing commas, unknown options and mixing flat keys with v2 groups. Point your editor at the schema externally. The Java checker also validates cross-field rules such as minimums, maximums and stride lengths.

## Diagnose and recover

1. Run `/horror explain` for the loaded format and master switches. Try `/horror explain mining` for route decisions, odds and recent failure information in your current session. The command does not roll or start the event.
2. A missing file creates full defaults. An empty object `{}` also selects defaults. An unreadable, malformed, unsupported or over-4-MiB file disables new activity and stays untouched. Look for the field path or parse error in the server log, validate a correction and restart. Deleting a broken file would restore automatic defaults.
3. `/horror stop` clears your session. `/horror stop all` clears everyone and releases a clock pause owned by Night Signals. A console `horror stop` is global. These commands do not roll back edits or reset saved design history.
4. Keep the usual permissions for recovery. `/horror back` uses the manual Overworld return point. `/horror backrooms leave` and `/horror backrooms spawn` handle a normal return and emergency exit. Players inside can also crouch and look straight up for five seconds to leave, even when entry is disabled.
