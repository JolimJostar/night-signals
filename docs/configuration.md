# Configuring Night Signals

Night Signals reads `config/serversidehorror.json` once at startup. On a dedicated server, edit the server copy. For singleplayer, edit the copy in that Minecraft instance. **Include `"schemaVersion": 2` in every file.** Restart the game or server after changes. Minecraft's `/reload` does not reload these settings.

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

Add `eventWhitelist` at the top level of the settings file. Match each online profile name exactly, including capitalization and any leading dot. Omit the field or use `[]` to let everyone trigger automatic events. Restart after editing. This setting leaves server admission, command permissions, world grace and existing event switches unchanged.

Only listed players can trigger automatic personal events or collect rolls during grace. With a nonempty list, automatic long night requires a listed player in the Overworld. Chunk unload has no identifiable player, so it cannot reopen doors while the list is restricted. Shared time, real doors, bed signs, mobs and nearby lightning remain visible to others. Operators can [target an online player](../COMMANDS.md#target-one-online-player) regardless of the list.

### Limit operator copies of command feedback

On a dedicated server, put one exact operator profile name in `config/night-signals-admin.txt` and restart. Only that online operator can receive copies sent through Minecraft's admin broadcast. The sender keeps their normal reply. Command permissions, gamerules, console logs, ordinary chat and messages sent directly by mods are unchanged. The file is independent of the event whitelist and applies even with automatic events off.

A missing file preserves vanilla behavior. A blank, invalid or unreadable file suppresses all operator copies. No other operator receives a copy when the named player is absent or lacks operator status.

### Staged attack

Use `/horror attack` or `/horror target <player> attack`. In Survival outside Peaceful, the horde can start even in daylight, at low health or beside a cliff. Both horde and archer attacks exclude the End and check for lava and lava cauldrons within four blocks horizontally, from five blocks below to four above. The horde needs open spawn sites behind or beside you. The automatic event rolls once per eligible tick with a default chance of 1 in 720,000. It uses the usual five-minute personal queue.

- **Horde damage.** Zombies, husks, drowned and Endermen carry nothing. Skeleton archers keep their plain bows and wither skeletons keep their stone swords. Each melee hit or arrow against the chased player deals the greater of its normal damage and the damage against full unenchanted gold armor. Even Protection IV netherite takes that minimum. Difficulty, shield blocking, hurt immunity, Resistance and absorption still apply. The last half-heart is always protected from the horde during pursuit. Ordinary monsters and survivors that resume normal targeting after disconnect use normal damage.
- **Fight or flee.** The attack aims to spawn four to ten real monsters roughly 3–8 blocks away. It tries your left and right flanks first, then fills the arc behind you. Spawn centers stay at least two blocks apart. A blocked flank shifts attackers to open spots beside or behind you. Tight spaces can limit the group. Everyone can see and fight them. Only the intended player draws their aggression, including the full anger response of an Enderman. The mod chooses from local spawn types and nearby monsters, with zombies and skeletons as a fallback. Armor, protection, resistance, absorption, weapon damage and speed, a shield, food and saturation affect the group size. Nearby monsters reduce the number of extra attackers. The mobs cannot alter blocks or drop loot or XP. Their hits can cost health and armor durability. Skeleton shots are private to the target. Attackers use ordinary melee or bow attacks and follow you behind cover. Their hits can take you down to half a heart. They stay close and attack again if you regain health or absorption. Healing above three hearts resets the mimic timer. The fight ends when the mimic takes over, after 30 seconds, when you defeat the horde or when you move more than 35 blocks from every living member. Survivors lose their targets and anger. Escaping ends the encounter without a poison shot. Other dangers can still hurt you.
- **Death and witnesses.** When the mimic appears, surviving attackers watch it move. Those in front have 0.8 seconds to step aside and clear a space six blocks ahead and three to either side. The rest hold position. Monsters that obstruct the view are temporarily hidden from the victim alone. The mimic starts running after 0.3 seconds, picks up nearby items and turns to face you for the last second. They stay through the death screen. After disconnect, or respawn after an ordinary death, each survivor disappears unless another player within 32 blocks of that mob can see it. Visible survivors resume normal targeting and can attack those players. They keep their block protections and drop restrictions. A survivor disappears once all nearby players have turned away or lost sight behind opaque cover. Unloaded survivors disappear when their AI resumes.

### Archer

Use `/horror archer` or `/horror target <player> archer` to trigger a single shot without a horde. The same lava, End and difficulty restrictions apply. Mobs within 32 blocks turn to watch a visible shooter while keeping their own targets. It copies another known player’s skin when available and draws a bow behind cover 20–32 blocks away. It steps out at full draw and aims at you. It fires once when you spot it or after three seconds in position, whichever comes first. Looking directly at it with a clear line of sight for six consecutive ticks (0.3 seconds within 15 degrees) counts as spotting it. Once spotted, it sprints for cover after firing. Otherwise it stays for four to five seconds after the shot and despawns in place. If no site is available, an unseen archer shoots from an open direction. The arrow curves toward your current position even if you sidestep. Solid cover in its path or a shield can still stop it. A hit gives Poison II for five seconds (100 ticks).

### Ending either encounter

The [killing mimic](#enable-the-low-health-mimic) requires three continuous seconds (60 full ticks) at or below three hearts including absorption. Healing above that threshold resets the timer. The timer can continue after poison wears off. The shooter must leave before the scene begins. Seeing the shooter alone cannot trigger the scene. The mimic needs safe ground and room to run beside you. The mimic checks each tick for you to land and lower your shield. If lava or an obstacle blocks the scene, it checks the terrain again every five ticks until pursuit ends or the archer encounter expires. Drops beside the route are fine. The player and the mimic still need footing. Escaping or defeating the horde ends all pending attempts.

The events have independent controls under `events.staged_attack` and `events.archer`. Both require the hazards and travel capabilities. Automatic archers are off by default. Set `events.archer.natural` to `true` to include them in the five-minute queue with a default chance of 1 in 720,000 per eligible tick. The standalone Watcher and low-health mimic settings control their own events. Use `/horror stop` to interrupt either encounter.

### Enable the low-health mimic

Automatic starts are on by default. At three hearts or less, the player has one 5% chance per low-health episode. The event disconnects the player. These are the default settings for the trigger.

```json
{
  "schemaVersion": 2,
  "events": {
    "mimic_death": {
      "natural": true,
      "oneIn": 20,
      "tuning": { "maxHealth": 6 }
    }
  }
}
```

Health includes absorption. Any cause qualifies. The first roll comes after more than three seconds at or below the threshold (tick 61). Healing within that range keeps the timer running. Healing above it clears the timer, even before a roll, and shortens the next wait to two seconds, then one second. Further waits stay at one second until a successful mimic death restores the three-second wait. A missed roll gives no more chances until the player recovers and drops back into range. Airborne players must land before the roll. Returning from a mimic death requires recovery before another attempt. The automatic whitelist, world and personal grace, hazards and travel switches still apply.

Use `/horror mimicdeath` to test it in survival on an open, level patch of ground. Stand away from lava, ledges and the world floor, with room to run beside you and in front of you. Keep the crafting grid and cursor empty. The command skips the delay and chance but retains the health and terrain checks. An operator can use `/horror target <player> stop` to dismiss the scene before disconnection.

The mimic strikes from behind or beside the player. It ignores ordinary bows when choosing a weapon. Crossbows remain eligible. If the player carries no eligible weapon, the mimic uses a sword or axe. If all approaches are blocked, the event skips the attempt. On Java, copies of the player's items scatter in every direction using the vanilla death toss. The mimic runs into view even with an empty inventory. As it moves, the mimic can collect items as soon as they land in front of the player. It takes only visible items within normal pickup reach, including any that slide into reach after it stops. It leaves the rest where they fell. During the final second it turns to look directly at the player. The player sees their own name on both sides of a vanilla death message. Only the viewer sees the double and the apparent drops and hears the chosen weapon strike. The server saves the living player and freezes normal player ticks, damage and actions. The Java respawn button becomes clickable but cannot respawn a living player. After 60 server ticks, the server sends Minecraft's duplicate-login disconnect reason. The client translates it into the player's language. In English it reads "You logged in from another location". Detected Geyser players disconnect immediately because their death screen is translated separately.

The first login after a mimic kill restores hunger and saturation to 20 each. Health stays at its saved value until normal healing takes effect. Only at login does the mod look for a clear, supported spot about ten blocks away. If it finds one, it moves the player there and turns them around. Otherwise, the player stays at the vanilla login position. A missing return spot never blocks the mimic attack. This return takes precedence over ordinary join events. No blocks are changed.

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

In this example, automatic events run only in the Overworld. Manual tests remain possible elsewhere, except for this visitor in the End. The fictional visitor chooses from its own messages. An empty message list makes a silent entry. Each visitor type has its own `minMessageTicks` and `maxMessageTicks`. A visitor who leaves before the minimum stays silent. A positive `manualDelayTicks` overrides this range for a scripted self-test. Backrooms routes skip omitted levels. Existing saves and exits remain accessible.

[Backrooms](backrooms.md) requires the verified Vanilla Backrooms archive in `config`. Under `events.backrooms.tuning`, `noclip` enables Overworld entry after `suffocationHits` accepted hits (default 3). Set `automaticTransitions` to false to disable noclip exits. A global Overworld-only filter also prevents automatic crossings inside the levels. Crouching while looking straight up for five seconds still works for recovery.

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

Omitting a category keeps its bundled defaults. Within a pair, an empty or omitted list mutes that audience for the category. Provide both audience lists for each custom category.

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
- Set `privacy.recordChat` to `false` or use `-Dnightsignals.disableChatHistory=true` to stop both recording and reuse. Stored lines remain available if recording resumes.

## Roaming and return settings

Ordinary `tab_join` visits can show one named double around a remembered logout or respawn point. Set `events.tab_join.tuning.roam` to `false` to disable the shared body, or set just `events.tab_join.tuning.locatorBar` to `false` to hide its marker. The marker respects the vanilla locator bar rule and receiver range. The chat switches do not affect movement. Fictional scripted visits and private chains keep their own behavior.

Each [return event](../README.md#returning-after-an-hour-away) has its own `enabled`, `natural` and `oneIn` settings. For example, set `events.login_cave.enabled` to `false` to prevent mining trips, or `events.login_shuffle.oneIn` to `20` for a 5% shuffle chance when reached. The travel capability controls `shift`, `cave` and `chest`. Chest arrivals select a random unblocked ordinary chest within 32 blocks in loaded chunks visible to the client. Each double chest counts once. The player faces the chest as its private lid closes. If the landing becomes unsafe or someone opens the chest, the trip is canceled. The four rolls require `privacy.rememberLogins` and a recorded disconnect at least one hour earlier. For a manual test, use `/horror away` or specify `shift`, `shuffle`, `chest` or `cave`. This uses your current position, bypasses the absence and probability checks and leaves login history alone. The event’s `manual` switch, safety checks and normal command permissions still apply. Results are real. Use `/horror back` for position only.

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
| Prevent manual starts for one event | Set its `manual` to `false` |
| Keep every automatic event out of a dimension | Add the dimension ID to `naturalDimensions.exclude` |
| Restrict one event, including commands | Set its `dimensions` or `excludedDimensions`. Exclusions win |
| Mute visitor arrival, departure and speech | `capabilities.visitorMessages: false` |

A veto at any applicable layer wins. Commands still require the original permissions and a valid physical site. They skip automatic odds, world grace, personal grace and automatic reuse timers.

Dimension lists use source dimension IDs. For example, Level 2 uses `serversidehorror:vanilla_backrooms/level_2`. An empty include list allows all dimensions. Filtering an event never grants permission to use it in an unsupported world. Join hazards and the clock still require the Overworld. Use `backrooms.tuning.levels` under `events` for destination policy.

## Block protection

Set `capabilities.worldEdits` to `false` to block bed signs, real door openings and the dungeon and bedrock placements. Private illusions leave blocks intact. The Overworld uses vanilla generation and `/locate`. Backrooms terrain generates only in its own dimensions. See [placement checks](../README.md#protecting-player-builds).

## Odds, time and shared effects

- `oneIn` is a denominator per eligible trigger. A value of `1` forces an attempt. A zero skips the natural roll. A roll can still fail when no suitable location or target exists. See [automatic defaults](events.md#automatic-defaults) for trigger units and order.
- `graceDays` counts 24,000-tick days of world age. At the default of 3, affected rolls begin after tick 72,000. Use `-1` for no world grace. Each automatic event can opt out with `worldGrace`.
- Automatic rolls are independent. Following Gaze gives The Stare one Watcher attempt when `pacing.gazeWatcher` allows it. Mining endings and the four private visitor stories have their own scripts.
- Personal grace begins when an automatic event starts. Set `pacing.graceSeconds` to change its 300-second duration, `pacing.graceEnabled` to switch it off globally, or `personalGrace` to opt one event out. `cooldownSeconds` instead limits reuse of one event. Session timers clear on personal stop or session end. The stuck-door reuse timer persists in the world. Chest lids, stuck doors, The Stare and visitor stories pause the timer while active.
- Successful random tick rolls enter a private queue in roll order. Each event type holds at most one place. Rolls continue during grace, active encounters and retries. World grace, event switches, the whitelist and reuse timers still control eligibility. Login, low health, door interactions, Backrooms crossings, shared time, Following Gaze and commands stay tied to their original triggers.
- The oldest entry tries immediately once the player has no active or pending encounter and personal grace has ended. Its 6,000-tick window (five minutes at 20 TPS) starts on that first attempt, independent of the configured grace length. Failed attempts retry at 100-tick intervals. A pending search keeps its place and its own internal timing, including chest delays and steady-view checks. It cannot start at or after the deadline.
- A successful start consumes one entry and applies normal personal grace. An expired or disabled entry gives way to the next one without starting grace. Leaving the session, changing dimensions, dying or using `/horror stop` clears the queue. Use `/horror explain <id>` to check the position of a waiting event.
- A queued scan, pending scare or waiting bolt has not committed its effect. Failed attempts spend no mask or reuse delay. Once a real edit succeeds it stays in the world. `limits` bounds terrain searches, queues and retries. `scanBlocksPerTick` and `scanRaysPerTick` cap block visits and visibility tests across one viewer's deferred searches. The matching `PerServerTick` fields share a budget across viewers. Final placement checks run separately. A lower budget can make a search reach `scanTimeoutTicks` before it finishes. Template placement respects `limits.maxRadius`. Watcher and sound-effect geometry have separate bounds.
- Allowlist values constrain commands too. A zero entry in a weight list removes that branch. Positions matter, especially the different orders in the mining `interrupt` and `endings` lists. Setting all weights to zero gives a quiet fallback where available. A disabled design or reveal cannot be forced by number or name.

## Validation

With Python 3.10+ and JDK 25, run these from the project root. Substitute the actual input and a new output path. The standalone checker reuses the verified Gson library from a build or downloads that pinned library from Maven Central.

```powershell
python tools/test_config.py --validate "config/serversidehorror.json"
python tools/test_config.py --export "config/serversidehorror.json" "serversidehorror.v2.json"
python tools/test_config.py --validate "serversidehorror.v2.json"
```

Export resolves missing settings and writes a new file. It leaves the input unchanged and refuses to overwrite an existing output.

- [Player memory](../README.md#player-memory) records personal spawn, bed and logout locations with `privacy.rememberLocations` and aggregate session statistics with `privacy.rememberLogins`. Both default to true. The master switch disables all new observations.

Use valid UTF-8 JSON with `"schemaVersion": 2` for nested settings. Avoid duplicate keys, comments, trailing commas, and unknown options. Point your editor at the schema externally. The Java checker also validates cross-field rules such as minimums, maximums and stride lengths.

## Diagnose and recover

1. Run `/horror explain` for the loaded format and master switches. Try `/horror explain mining` for route decisions, odds and recent failure information in your current session. The command does not roll or start the event.
2. A missing file creates full defaults. An existing file must declare the schema version. An unreadable, malformed, unsupported or over-4-MiB file disables new activity and stays untouched. Look for the field path or parse error in the server log, validate a correction and restart. Deleting a broken file would restore automatic defaults.
3. `/horror stop` clears your session. `/horror stop all` clears everyone and releases a clock pause owned by Night Signals. A console `horror stop` is global. These commands do not roll back edits or reset saved design history.
4. Keep the usual permissions for recovery. `/horror back` uses the manual Overworld return point. `/horror backrooms leave` and `/horror backrooms spawn` handle a normal return and emergency exit. When automatic travel is unavailable, players inside can also crouch and look straight up for five seconds to leave, even when entry is disabled.
