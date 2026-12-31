# Night Signals 0.5.70 for Minecraft Java 26.3

Night Signals runs in singleplayer and on dedicated Fabric servers. A dedicated server can accept vanilla Java clients. The release targets Java 25 and Fabric Loader 0.20.1. It works with or without Fabric API. Install [the mod JAR](releases/night-signals-26.3-0.5.70.jar). It shares the mod ID `serversidehorror` with its predecessor.

## Configure events

[Configuration](docs/configuration.md) · [Event directory](docs/events.md) · [All settings](docs/settings.md) · [Commands](COMMANDS.md) · [Behavior](BEHAVIOR.md) · [Development guide](docs/event-development.md)

Night Signals reads `config/serversidehorror.json` on startup. Only schema version 2 with current settings is supported. You can start with a [manual-only preset](examples/manual-only/serversidehorror.json) or keep a short file containing only your overrides. A malformed file stays untouched and disables new activity until fixed.

Use the [event whitelist](docs/configuration.md#limit-automatic-events-to-specific-players) to select who can trigger automatic scares. With `"eventWhitelist": []`, everyone is eligible. Operators can target any online player with `/horror target Alex steps` and clear that player's session with `/horror target Alex stop`.

Use `/horror explain` to check the active format. For example, `/horror explain mining` shows automatic and manual starts for mining. Setting `events.mining.enabled` to `false` blocks both. Setting just `events.mining.natural` to `false` still allows manual starts. Family switches and shared capability limits apply to every entry point.

A [staged attack](docs/configuration.md#staged-attack) aims to spawn four to ten real monsters where there is room outside the End and away from lava. Daylight, low health and nearby cliffs are allowed. They spread out on both sides and behind you wherever space allows. Horde attacks deal at least as much damage as the same hit against a full set of unenchanted gold armor. Players with weaker armor still take the usual damage. The horde pursues its target behind cover for up to 30 seconds. Get more than 35 blocks from every surviving attacker to escape. Their attacks spare your last half-heart. Stay at three hearts or less for three continuous seconds and a mimic can stage your death. If the route is blocked or you are airborne, the mimic keeps trying for the rest of the pursuit. It needs footing along its own path. A drop beside the path is fine. Monsters in front step aside so you can see the mimic collect items. The survivors watch it move until you disconnect. Then they return to normal targeting while another nearby player can see them. Each disappears as soon as nobody nearby sees it. Test with `/horror attack`.

Use `/horror archer` for the separate [archer event](docs/configuration.md#archer). Nearby mobs turn toward the shooter. It fires a guided arrow when spotted or after three seconds in position. A hit inflicts five seconds of Poison II. The archer runs for cover when spotted and otherwise despawns four to five seconds after firing. Automatic archer encounters are off by default.

The [low-health mimic](docs/configuration.md#enable-the-low-health-mimic) saves the player and stages a private death before disconnecting them. Automatic starts are enabled by default. At three hearts or less the mimic has one 5% chance after three seconds. Each recovery above three hearts shortens the next wait to two seconds, then one. A mimic kill resets the wait. On Java, the double runs into view as the items scatter, picks up nearby drops in front of the player along the way and turns to watch them during the final second. Use `/horror mimicdeath` at three hearts or less for an immediate test.

The descriptions below use the shipped defaults. Settings cover individual phases, chances, timeouts, sound layers, equipment, visuals, terrain limits, visitor text and destinations. Real edits persist. Test hazards on a disposable world.

## Protecting player builds

**Existing blocks are protected.** Automatic events and commands use the same placement checks. If the site is unsafe, the event skips it.

| Effect | What changes in the shared world |
| --- | --- |
| Dungeon | Builds a 5×5×5 room in empty space with a one-block air gap on every side |
| Bedrock | Reuses existing bedrock or adds one isolated block in air with a clear landing |
| Bed sign | Places a real sign beyond the foot of an intact respawn bed, in loaded air with support and no player in the way |
| Door reopening and chunk unload | Opens an intact door while preserving both halves and suppressing neighbor updates |

A replacement dungeon template must keep the closed 5×5×5 shell and a clear landing. Night Signals checks every palette before placement. It refuses fluids, block entities, explosive blocks and active mobs. The `entities` switch only permits simple marker or armor stand decorations. The bundled room needs no custom blocks or enabled data pack.

Phantom mining, its temporary redstone torch, watcher door animations, stuck-door effects, chest lids and cosmetic lightning leave the real blocks alone. The mining torch appears only in air and cannot power a circuit. When the illusion ends, the viewer sees the current block, including anything just placed there. Travel never clears an obstructed return point.

Set `capabilities.worldEdits` to `false` to prevent shared placements and door openings. Existing world changes persist. See [block protection](docs/configuration.md#block-protection) and [commands that affect the world](COMMANDS.md#world-edits-and-hazards).

## Backrooms

[Backrooms scares](docs/backrooms.md#encounters) are harmless. In Level 0, arrows point straight at the nearest exit drop, even through walls. Guide torches appear within 100 blocks and get more frequent closer to the drop. Move on when the ceiling lights start flickering. The Forgotten, a tall figure with three pale eyes, can follow you through barricades and disappears on contact. Try `/horror passing` near an intersection to see an anonymous adventurer cross between hiding places.

[Backrooms](docs/backrooms.md) reads the verified Vanilla Backrooms 0.1.2 archive in `config`. All six levels keep the original spawn rooms and noclip exits. Level 1 always surrounds its arrival room with a 528 x 528 parking garage region. Exits can appear beyond it. Everyone shares one temporary maze until the last player leaves. Take your gear with you. Each new visit resets all six levels and everything left behind. Level 0 has 36 template room types, four explorer notes across six boards and a [hall east of spawn](docs/backrooms.md#the-bed-hall) that copies the area around visitors' respawn beds and leaves both bed spaces empty. Each visit scatters [pieces of other players' Overworld builds and their messages](docs/backrooms.md#fragments-of-the-overworld) in Level 0. Breaking blocks gives no items or XP. Fatal damage returns you to your respawn point with your inventory and XP. Level 0 multirooms use Server Backrooms wall patterns. Authored guide and room signs use the [server language](docs/backrooms.md#sign-language) on both sides of signs. With automatic travel enabled, sustained suffocation can send you to Level 0. Try it with `/horror backrooms`, `/horror backrooms room` and `/horror backrooms leave`.

## Multiplayer events

**Long night affects the whole server.** It still uses one Overworld clock and one chance roll at midnight. More players online do not make it more likely.

Each player gets separate rolls for personal events, including fake visitors. Only the targeted player sees their fake joins, visitor messages, watchers and jumpscares or hears their phantom footsteps, mining and scare sounds. Only the intended viewer can scare a watcher away. Two players standing together can have different scares at the same time.

Each player’s pending events clear on death, disconnect or dimension change. Constructed destinations remain in the shared world.

**Overworld generation** stays unchanged. The dungeon event places a template in verified air. Backrooms terrain generates only in its own dimensions.

**The Stare** starts with `/horror stare` or a natural roll. At least three eligible mobs within 32 blocks stop moving and silently track the player for 6–12 seconds. Other players see the same behavior. Combat can already be underway. You can hit or kill the mobs without changing the timer for the survivors. Bosses, wardens, sleeping mobs, riders, mounts, mobs with AI disabled and primed creepers stay out of the group.

**Following Gaze** happens in 10% of encounters. During the final half of The Stare, up to five seconds, the mobs turn together. Follow their gaze over your shoulder. If there is suitable cover, a private Watcher steps out or peeks around the edge 20–50 blocks away. The mobs track it until they resume normal behavior. The Watcher can stay longer and will flee if you approach or look directly at it. Other players see the mobs turn, but only you see the Watcher.

The group looks at an empty spot if the Watcher is unavailable. The ending stays silent either way. The Watcher gets one attempt during the stare. Turn off `pacing.gazeWatcher` to keep the empty ending. The explicit `/horror stare watcher` test still attempts the reveal. Manual tests use the Watcher self-command permissions. Adjust the [stare settings](docs/settings.md#stare) to change the radius, minimum group size, duration or ending chance.

**Night Signals lightning is cosmetic.** A bolt strikes at your feet under open sky. Nearby players can see the flash and hear the thunder. The strike cannot hurt players or mobs, start fires, activate lightning rods or change copper. Natural lightning still behaves normally.

Use `/horror stop` in game to clear your own events. Use `/horror stop all` or the console command `horror stop` to clear everyone's events and release long night. Neither command rolls back world edits or resets jumpscare rotations.

## Knocking

A closed wooden door or a window 4–12 blocks away can sound as if someone is outside. Run `/horror knock door` or `/horror knock window` to try it. Use a window at head height with dry standing room on the other side. Natural knocks roll once in 120,000 eligible ticks and have a 30-minute personal cooldown.

You have 20 seconds from the first knock. Come within three blocks, aim at the source for 0.75 seconds, or open the door. Investigation guarantees one private response 1–4 seconds later, even if the source disappears during that delay. If you ignore it, the knocking dies away.

An unseen chest may open for 3–7 seconds, a different door may swing, footsteps may cross the room, mining may sound below you, or another window or door may answer. Turn quickly to catch a lid or a door moving. The server never changes blocks, redstone or inventories. When the room offers no other option, you still hear footsteps. Stopping the event or leaving the session cancels pending effects. See [knocking settings](docs/settings.md#knocking).

## Stuck doors

After world grace, opening a closed, unpowered spruce, birch, dark oak, mangrove, pale oak, crimson or warped door has a 1 in 200 chance to fail. Combat and other active scares suppress the roll. Both leaves of a double door must qualify.

Only the player who tried the door hears three heavy blows at 1.00, 1.35 and 1.75 seconds. Both leaves stay shut for that player until 2.10 seconds. Click again to open normally. Extra clicks never extend the delay. For Java players the server sends invisible interaction targets before the click. They cover both faces, so the Java client keeps the door closed. A click from beyond entity reach or before the targets arrive opens the door normally and skips the scare. Another player can open it immediately, ending the effect. Leaving the area, entering combat, breaking or powering the door also cancels it.

On Bedrock, tap the door directly. Night Signals recognizes a local Geyser session or a player name with the server’s leading dot. It checks the door that was tapped, keeps it closed on the server and sends the current state of both halves to that player. Double doors receive the same correction on both sides. No invisible targets or crosshair delay are needed on this path.

Use `/horror door`, stand a block or two away and use an eligible door within 30 seconds. On Java aim briefly before clicking. An operator can use `/horror target .Nickname door` for a Bedrock player with that exact online name. This skips random odds, grace and cooldown. [Stuck door settings](docs/settings.md#stuck_door) default to one in 200 eligible attempts and a saved 1,800-second cooldown per player. You can tune lock length, knock times, sounds and opaque materials independently of real door openings.

## A sign at your bed

Night Signals remembers each nonblank message you write on either side of a sign, including hanging signs. A successful edit saves the four lines under your UUID in this world. The original can be edited or broken later. Existing signs are not scanned. The mod ignores unchanged text, rejected edits and its own placements.

The `bed_sign` event rolls once per eligible player tick with a default chance of 1 in 720,000. It picks one of your own saved edits at random and places a real oak sign one block past the foot of your current respawn bed, facing the pillow. Both halves and the spot must be loaded in your dimension. Anyone nearby can read, edit or break the sign. It lasts through logout and `/horror stop`.

Test it with `/horror bedsign`. Set `privacy.recordSigns` to `false` to stop recording and reuse. See [sign history](docs/configuration.md#sign-history).

## Doors and chests

A hand-operated door can open on its own and **stay open for everyone**. Closed iron doors and powered or incomplete doors are excluded. This is a real opening. Mobs can get through. A watcher passing through a door still uses its separate private animation.

- When you close a door, it has a 1 in 250 chance to reopen 12–40 seconds later. Stay within 24 blocks to hear it. Leaving that range, using the door again or closing another eligible door cancels the earlier opportunity.
- A chunk leaving server memory gets one independent 1 in 500 roll. On success, at most one eligible door is saved open. You may discover it when you return. Walking out of view alone does not unload a chunk.
- An ordinary single or double chest behind you can briefly open. A 1 in 72,000 roll per eligible tick starts a five-second wait. Stay within six blocks and keep the lid clear. Both halves must be behind you at the start and when the lid opens. Turn quickly to catch it before it shuts 1.5 seconds later. Only you see and hear it. Nobody accesses the inventory, changes its real open count or activates redstone.

Natural hauntings respect world age. Nearby openings use your personal break. The unload roll is shared. The separate [door reopen](docs/settings.md#door_reopen), [unload](docs/settings.md#door_unload) and [chest](docs/settings.md#chest) rules have independent odds and controls.

## Returning after an hour away

Try [`/horror away`](COMMANDS.md#simulate-a-return-without-logging-out) without disconnecting. Add `shift`, `shuffle`, `chest` or `cave` to pick the effect. The command uses your current location. Inventory changes persist even after `/horror back` returns you to your starting position.

The mod records the last disconnect time when `privacy.rememberLogins` is enabled. A Survival player returning to the Overworld after at least **one real hour offline** can notice one change. First joins and quick reconnects skip these rolls. Existing mimic returns and enabled login hazards take priority. The default three-day world grace and event whitelist apply.

| Event | Chance when reached | What you notice |
| --- | --- | --- |
| `login_cave` | 1 in 100 | You return to a dry cave in loaded terrain within 300 blocks of logout. |
| `login_shift` | 1 in 12 | You return 3–8 blocks from where you left. |
| `login_shuffle` | 1 in 10 | Hotbar stacks move. Sometimes a backpack stack trades places with one on the hotbar. All items keep their counts and data. |
| `login_chest` | 1 in 8 | You appear beside a randomly chosen ordinary chest within 32 blocks of logout, facing it as the lid closes. Only you see the animation. |

Rolls stop at the first accepted event. Moving away cancels pending searches. The mod never digs a destination. If no safe spot is available or the complete mining kit will not fit, the cave visit is skipped.

In a cave you hold your own pickaxe or sword. If you lack both, you get an iron pickaxe or sword with 25–60% damage. A light goes in the offhand on Java. Bedrock players keep their offhand. Players without a light get 10–25 torches. The haul includes 32–54 cobblestone, 2–6 raw iron or raw copper and 4–12 coal. These are real additions to your inventory.

## Fake joins in TAB

Use `/horror join EchoVale 30` to show a yellow join message and a private player-list entry for 30 seconds. Hold Tab to check it. Use `/horror leave EchoVale` to end that visit early. Other visitors remain. A fictional name with no remembered location stays in TAB only.

**To see a roaming visitor**, use the name of an offline player who has disconnected from this world. Stand near their last logout or respawn point and run `/horror join Alex 120 silent` with their name. Everyone tracking the chunk sees the same named figure, even on a silent visit. Only the original viewer gets the TAB listing, notices and dialogue.

The double walks on clear, level ground, opens chest lids visually and pauses at nearby workstations. A hit makes it face the attacker for one or two seconds before departing. It never joins the server as an account, picks up drops, edits blocks or accesses chest contents. Unloading the area removes the figure. The visit can resume in loaded terrain. A real login ends it immediately.

Set `events.tab_join.tuning.locatorBar` to `false` to hide the marker. It defaults to visible for tracking players when the vanilla locator bar is enabled. Set `events.tab_join.tuning.roam` to `false` to keep only the private TAB and chat behavior.

**Fake visitor notices follow each viewer's Minecraft language.** Joins, departures, advancements and deaths use the game's translations. Wrong Dimension has a custom void fight line for English and Russian. Other languages use the localized void death with the same name in both roles. Visitor dialogue and command text default to Russian. To change the server language, edit `language` in [config/night-signals-chat.json](src/main/resources/night-signals-chat.json) and restart. The mod creates the file on first startup. Choose `ru` or `en` for visitor speech, command help, feedback and errors. Commands and event IDs stay the same. Custom lines are sent as written.

A visitor has a 35% chance to stay silent for the entire visit. Other visitors roll separately for greetings, questions, sleep requests, replies and goodbyes. Try `/horror join EchoVale 120 silent` or `/horror join EchoVale 120 normal`. Normal mode skips the full-visit silence roll and keeps the individual chances.

Use `/horror chain void EchoVale` to test the Void Loop. The guest joins, repeatedly falls out of the world and always leaves. The [four private sequences](docs/configuration.md#private-visitor-sequences) run independently. Only the chosen player sees them. They preserve chat and never award advancements or kill a real player. Use `/horror chain stop` to end just your sequence.

Add your own phrases to the [five lists](docs/configuration.md#visitor-dialogue) in the chat file. Every TAB mimic can also learn from new public chat in this world. Goodbyes come from the configured list. By default, each other line has a 50% chance to try a learned phrase that fits the language, occasion and visible audience. If there is no match, the mimic uses your configured list. Use `events.tab_join.tuning.learnedOneIn` to change this chance. The separate `/horror visitor` command still uses its configured character and script.

A name already online or already visiting you cannot join a second time. A real login silently clears that name's fake entries before the real join. Names may start with a Bedrock dot and must fit the 16-character Java profile limit.

## Watchers

Each watcher or starer draws a random eligible player from this world. Other players take priority over the viewer, including offline players. If you are the only eligible player, you see your own appearance. The mod excludes the Herobrine and MarsThePlanet_ profiles, including dot-prefixed Bedrock names and manual requests. If nobody qualifies, the event skips that spawn. A watcher hides the name tag. A starer shows it. Each variant has its own enable switch and odds.

The figure copies a skin, armor and both hands once at spawn. It uses current gear for online players and the selected hotbar slot and equipment from the last player save for offline players. A gear change after spawning has no effect. The figure follows its own gaze and escape behavior. It never copies player actions.

The world remembers names and skin texture properties from joins. The mod can use the server name cache to identify returning players. A missing skin can show a default appearance. Missing or unreadable gear leaves the figure unequipped. The server sends only visual item details to the viewer. It does not send container contents or book pages.

Every watcher, starer and copy starts behind opaque cover. A single pillar two blocks high can work. The watcher starts walking on its first tick. The whole planned entrance stays at least 20 blocks from your position at spawn.

The watcher starts moving immediately and accelerates over its first four ticks. It favors entrances about 18° from your crosshair, just outside the 15° gaze trigger. Cover directly ahead also works. If you turn to look at an exposed watcher mid-walk, it can stop to watch you. These checks use your server-side eye position and facing direction. Third-person and independent cameras can show a different view.

When there is a usable closed door, a natural encounter has a 20% chance to use it. The remaining encounters use the mix below. The watcher can also take the doorway if there is no other suitable entrance.

| Reveal | Chance without a door | What you see |
|---|---:|---|
| Step out | 50% | It walks around the edge at up to 2.5 blocks/s and stands watching you. |
| Passing figure | 30% | It crosses a gap at up to 3.4 blocks/s and disappears behind different cover. It prefers a straight line and allows one turn of up to 45°. It checks up to 48 routes before falling back to a step. |
| Partial reveal | 20% | It moves at up to 1.65 blocks/s and stops when its eyes are visible with one side of its head, shoulder and torso still hidden. It can step out if no peek fits. |

The default search looks for a visible point 20–50 blocks away, up to 15 blocks above or below the player. It ranks positions by viewing angle, distance and light. Each viewer’s last four entrance locations receive lower priority for two minutes. Failed searches move on to further batches of candidates while you stand still. Moving or turning restarts the search near your aim. Natural encounters roll a reveal style on each attempt. Each approach or crossing can extend up to four blocks from that point behind cover. Short approaches can turn up to twice. Each tile needs a floor and enough headroom. Watchers can step up or down one block at a time along straight paths. They need a short escape route. Deep drops remain valid escapes. Each natural search can retry a missing route three times at four-second intervals. If the search fails, the personal queue can try again within its five-minute window. Automatic encounters stay silent in chat.

The watcher stands still and silently turns its head as you move in sight. Its shoulders follow when you move beyond its neck's range. Focus within 15° of its eyes for six consecutive ticks (0.30 seconds at 20 TPS) to scare it away. Looking away or losing sight resets an unfinished look.

If you come within 12 blocks, the watcher immediately runs for cover at eight blocks per second on level ground. This interrupts both the entrance and the half-second pause after a sustained look. Sprinting alone does not trigger flight. It searches up to 192 positions at a time, avoids cutting through corners and steps up one block without jumping. It needs enough space to stand on the higher floor. Only the intended viewer sees it move. On foot, it disappears once opaque terrain hides its head, torso and feet for three consecutive ticks (0.15 seconds). If you catch another glimpse before then, it resumes running. Glass and low walls that leave its head exposed do not count as cover.

To test a door entrance, stand about 25 blocks from a closed wooden or copper door in an opaque wall and run `/horror watcher door`. Leave two blocks of headroom, solid flooring on both sides and space behind the wall next to the door. The watcher starts behind the wall, walks to the door, opens it, steps through at up to 2.25 blocks/s and closes it behind itself. If you approach mid-crossing, it speeds up to clear the threshold before fleeing.

A watcher can escape through a door when there is room to run straight through and reach cover on the other side. It opens doors that players can open by hand, including wooden and copper doors. It shuts them behind itself after crossing. It leaves open doors alone and can pass an iron door only while it is open. Only the target sees and hears the door move. The server keeps the actual door, collision for players and redstone unchanged. Stopping the event restores the current door state on the viewer's screen.

The watcher will run off a cliff or into lava if the edge hides it. It ignores hazards and fall depth, even when there is no floor. It can disappear mid-fall after five hidden ticks. Look straight down the shaft and it keeps falling while you can see it. Solid blocks still stop its movement.

The watcher checks the route again when it starts running. If you moved or someone removed its cover, it can run into open ground and keep searching. If cornered, it waits. When there is no route to cover, turning your back gives it a chance to disappear. An unnoticed watcher times out after 30–60 seconds or when you leave the area.

`/horror watcher` checks immediately using the natural 50-block search. It skips the natural spawn chance and grace period. If placement fails, it reports the obstacle in private chat and checks again every five seconds (100 server ticks) from your current position and viewing direction. One request stays pending until the watcher spawns, you use `/horror watcher cancel` or `/horror stop`, die, disconnect or change dimensions. Repeating the command keeps the original timer. The green **Наблюдатель появился.** (English **Watcher spawned.**) message follows the actual spawn behind cover and tells you which reveal was chosen.

To compare reveals, build two opaque pillars two blocks high with three empty blocks between them. Leave a flat, clear path behind them. Stand 24 blocks away facing the gap and keep the camera still. Try `/horror watcher step`, `/horror watcher peek` and `/horror watcher pass` separately. The requested mode stays fixed across retries. A forced pass waits for a crossing. A new turn toward the watcher or moving within 12 blocks can still interrupt the walk.

Use `/horror watcher random` for the normal mix. For one immediate attempt, try `/horror starer Alex peek` or `/horror copy step`. Command and natural watcher searches use the same visibility checks.

## Water splash

Stand on a shore or pier and turn away from the water. Run `/horror sound` or `/horror sound splash` to hear one splash on the Ambient channel in Java or the Players channel through Geyser. Only the target hears it. The generic splash keeps the vanilla player splash recordings while avoiding the movement sound filter in Presence Footsteps. Nothing spawns, moves or changes in the water.

The server looks behind you and to either side for a clear path to an exposed surface 4-10 blocks from your ears. It needs two adjacent water source blocks and space above the splash. An isolated irrigation hole, a frozen surface, a solid wall or a submerged listener rules it out. Without a suitable spot the command explains where to stand and a natural attempt consumes no event.

Use [splash settings](docs/settings.md#splash) to adjust distance, depth and direction.

## Personal breaks

Each player has a separate queue. Successful random tick rolls wait in order, including rolls made while an event is running, looking for a suitable location or waiting for personal grace to end. Each event type can hold one place. Simultaneous rolls follow [event order](docs/events.md#automatic-defaults).

The oldest event tries immediately when the player is free. Its five-minute window starts on that attempt. Failed attempts retry at five-second intervals while ongoing searches keep their own timing. At expiry the next event gets its turn without an extra break. A successful start consumes the entry and normally begins five minutes of personal grace. The next event waits for both the active encounter and grace to end. Check a place with `/horror explain steps` or another event ID. Use `/horror stop` to clear your effects, queue and break. See [pacing and odds](docs/configuration.md#odds-time-and-shared-effects).

Following Gaze, the miner’s endings and the four private visitor stories keep their own timing and reactions. Walking footsteps, sprinting and mimic steps each have independent rolls.

## Phantom mining

Natural mining starts 6–12 blocks away. It skips outdoor daylight in the Overworld. Roofs and caves provide shelter, tree leaves alone do not. Use `/horror mining` to test in daylight. It tries seven blocks behind you first, then looks for another valid start. If the shallow search fails, the command checks for hidden terrain down to 11 blocks below the player. The first strike must be within 13 blocks of the listener’s eyes. Both `/horror mining` and `/horror target Alex mining` send a stronger opening hit immediately on the Blocks channel, respecting configured volume and mutes. Only the selected player hears it. The command reports an existing miner separately from missing cover.

Both blocks in each two-block-high section must be solid, breakable, dry and concealed behind opaque blocks. The miner rechecks cover, favors natural terrain and can take short detours around gaps and obstacles as it approaches. It stops if it runs out of routes, you move more than 14 blocks away, or it completes 18 sections. No blocks are removed.

The miner uses an Efficiency V diamond axe for logs and planks, an unenchanted diamond shovel for dirt, gravel, sand and clay, shears for wool and an Efficiency V diamond pickaxe elsewhere. On dry ground without status effects, stone and logs take 2 ticks, deepslate takes 3 and obsidian takes 45. Pitch varies by up to 5% at fixed volume. The gap between blocks is 2–4 ticks.

Face the mining sound for 10 consecutive ticks (half a second at 20 TPS) to silence the miner for as long as you keep looking. You can aim at the hidden tunnel or look roughly level within 30° of its direction. You do not need to see through the wall or guess the depth. Looking away lets the miner continue if it has no other reason to pause. Looking back works again, even after an earlier reaction.

Moving 1.5 blocks toward the miner can still make it stop (35%), pause for 4–9 seconds (30%), wait until you look away (25%) or shorten its gaps (10%). A sustained look overrides the faster pace. Digging toward an active miner, even during a pause, ends the digging with silence (50%), a retreat (25%), a torch (15%) or a sprint (10%).

On a normal close approach, the miner falls silent (55%), places a private redstone torch behind you (25%), retreats (15%) or sprints from behind (5%). Both torch endings wait 8–16 ticks and require empty space and support. Only you see and hear the torch. It cannot power redstone and disappears after 30 seconds or when you stop the event.

## Footsteps

Run `/horror steps` on solid ground. The walk starts seven blocks behind you and follows a fixed line, one step every eight ticks. Automatic walks use a random nearby path of 4–9 steps, with at least two steps within eight blocks of the listener when planned. The walk ends on its final step.

Run `/horror sprint` or `/horror target <player> sprint` for six fast steps. They start eight blocks behind the listener and close to three blocks at [normal sprint speed](https://minecraft.wiki/w/Sprint). Each stride follows the listener’s current position and facing, with a slight change in pitch.

Both events use the Blocks channel so Presence Footsteps can stay enabled. They search from two blocks above foot level down to six below, skipping columns without a solid surface. Walks use 135% of the surface’s base volume and sprints use 150%. Only the target hears the sounds. Run `/horror stop` to cancel either event. Leaving the world, dying or changing dimensions also ends it.

### Mimic footsteps

Run `/horror mimic` and walk or sprint. The server listens for your Minecraft STEP events and copies the time between them. As it learns, each echo comes from closer behind you. The server uses the direction of travel recorded at the step and measures the distance at playback. The ground at that spot determines the sound. Sneaking, flying, riding, swimming and airborne movement produce no new echoes. Client sound mods and network latency can affect the rhythm you hear.

| Time at 20 TPS | Distance behind you | Behavior |
|---|---|---|
| First 15 seconds | 7 to 5 blocks | The initial delay averages 3.5–6 ticks per walk. A step can be mistimed (4%) or missed (2%). |
| Next 7.5–10 seconds | 5 to 2.5 blocks | The delay shrinks toward half a tick. Mistakes gradually disappear. |
| Next 5–7.5 seconds | 2.5 to 1.5 blocks | The mimic alternates between matching your step and following one tick later. |
| After 27.5–32.5 seconds | 1.5 blocks | The mimic copies your steps on the same server tick until you stop. |

**Investigating always scares the mimic away.** Within four seconds of hearing an echo, look directly at its source or move 1.5 blocks closer. You need a clear line of sight. New footsteps won't move the spot while you investigate. This works even after the mimic matches your rhythm. It ends quietly, cancels any pending step or shriek and never resumes that encounter.

Keep the sound within about 32 degrees of your aim for six consecutive ticks (0.30 seconds at 20 TPS). Turn at least 30 degrees toward it in one tick and settle on it within two ticks to reduce that to three ticks (0.15 seconds). Aim slightly down at close range. Turning away or losing sight resets an unfinished look.

Before synchronization, simply stopping makes the mimic pause for 1 to 2.5 seconds and can leave one trailing footfall.

If you are already still when synchronization completes, walk and stop again. If you stop without investigating, the mimic takes one extra step 2–5 ticks later, closing to one block behind you. At a ledge it tries a nearer spot, the previous sound location or the ground under you. Two or three ticks after that, only you hear a sculk shriek from the same spot. It places no block and summons nothing. Moving again before that last footfall delays the ending until the next stop. The event stays active while it waits. Use `/horror stop` to cancel it.

The [mimic](docs/settings.md#mimic) has its own odds, timing and investigation settings. A viewer can hear only one of the walk, sprint and mimic at a time. A miner's sprint belongs to mining. Disable all sprint layers with `capabilities.sprints`.

## Jumpscare rotation

All four designs appear **12 to 40 blocks away**. The server samples up to 117 directions across the view, reaching 46° to either side. It checks loaded terrain for a clear view of the whole mask and favors the darkest available spot. At equal light, each flash favors a randomly chosen left, middle or right sector, then a nearby backdrop. A direct sightline remains available in narrow corridors. Client field of view, shaders and network timing affect what you see.

Automatic scares wait for six steady ticks of position and camera direction. If the view is blocked, the cue and visual wait together for up to 1,200 ticks per attempt by default, within the five-minute queue limit. Manual commands try immediately and report a blocked view. Failed attempts and sound-only cues leave the rotation intact.

Run `/horror jumpscare` to shuffle **1 Split mask, 4 Splinter, 12 Only one and 17 Bellows**. Automatic scares and commands share the same rotation. You see each design once per cycle, and a new cycle avoids an immediate repeat. A successful numbered command counts the requested design toward each pool that includes it.

The world saves each player’s default cycle by UUID, including the last design shown. Progress survives reconnects and restarts. Use `/horror jumpscare pool 4 12 17` for a smaller selection during this session. Both `/horror jumpscare pool all` and `/horror jumpscare pool default` resume your saved cycle. The server can restrict design IDs or disable custom pools. See the [command guide](COMMANDS.md#jumpscare-designs).

## Private mask displays

Java players receive private text displays fixed in the world for three full ticks (about 150 ms). Commands also allow the current partial tick to finish. A replacement or `/horror stop` clears every display immediately. Java particle settings have no effect.

For Bedrock players identified by the local Geyser API or a leading dot in their name, the server sends one private burst of up to 512 colored dust points at the same site. Geyser translates their positions and colors. The client controls particle visibility and fade time. Neither path creates server entities or changes blocks.

Flashes are silent by default. Under `events.jumpscare.tuning`, set `cueWithMask` to `true` to include the private cave sound when `sound` is enabled. The existing `particles` key controls the visual. Set it to `false` for audio-only scares.

## Singleplayer

For the local Prism Launcher 26.3 instance, close Minecraft and run `./tools/install-prism.ps1` from PowerShell. Add `-WhatIf` to preview the change. The script checks the release metadata and SHA-256, installs the current JAR, and removes superseded Night Signals JARs from the same instance, including disabled copies. Matching [archived versions](releases/README.md) remain available outside Prism. The script saves unarchived copies under `build/prism-backups/`.

Place the JAR in the Fabric instance's mods folder, remove earlier copies of Night Signals and Server-Side Horror from that instance, then fully restart Minecraft. In your own world, run `/horror help` and `/horror jumpscare`. The world owner can run the available subcommands with cheats off. Other players must be operators with gamemaster permissions or higher.

## Dedicated server

Back up the world and stop the server before changing its mods. Keep a single Night Signals JAR in `mods/` and remove any earlier Server-Side Horror JAR from that folder. Restart the server after installation or configuration changes.

**To test manually**, copy [the manual-only configuration](examples/manual-only/serversidehorror.json) to `config/serversidehorror.json` before starting. Save any existing configuration first. The preset disables random events and join hazards. Manual commands can still permanently change the world. See [the command guide](COMMANDS.md).

**To play with automatic events**, use [the default configuration](examples/serversidehorror.json) or allow the mod to create it on first start. The grace period uses the age of the world. An existing world older than 72,000 game ticks can see immediate events. Automatic effects include cosmetic lightning and dungeon teleports to clear sites. Stop does not undo edits.

## Removing Night Signals

1. Take everything you want to keep out of the [Backrooms](docs/backrooms.md#shared-visits). Use `/horror backrooms leave` or, if the return point is blocked, `/horror backrooms spawn`. Use `/horror back` for a manual Overworld trip before ending that session.
2. Run `/horror stop all` as the owner or an operator (or `horror stop all` in the server console). Save and quit, or shut the server down normally. Wait for the process to exit.
3. Back up the complete world, including player data, and the server configuration. Remove only the Night Signals JAR from `mods/`. Keep the same Minecraft version and other mods. Start the world and check player locations, inventories and time before discarding your backup.

A save during a visit stores the player outside the temporary dimensions. A pending Backrooms death uses world spawn on removal. Personal spawn stays intact. Long Night records its pause in Night Signals' own saved data so vanilla time can advance without the mod. An administrator's own pause stays in effect.

Removal leaves real doors, signs, dungeons, platforms and surviving vanilla mobs in the world. Items and builds left in a temporary visit disappear when the visit ends. Night Signals' config files and `serversidehorror` saved records can remain on disk. Those records can include player history. You do not need to edit `level.dat`, player files or region files.

## Server administration

Run `horror help` from the server console or `/horror help` as an in-game operator with gamemaster permissions. For a first sound test from the console, use `horror target PlayerName steps` with a connected player standing on solid ground. Run `horror stop all` to clear active effects server-wide. A command permission check protects the entire command tree.

### Player memory

Night Signals saves four kinds of information by player UUID in the world's `serversidehorror/player_memory.dat` saved data. There is no continuous movement sampling.

- **Public chat recording is on by default.** Tell players that Night Signals keeps each player's newest 50 public lines, including repeats. Commands, whispers, team chat and filtered messages are excluded. Set `privacy.recordChat` to `false` to stop recording. Existing files with an explicit `false` keep that setting. Tell players that any mimic can repeat eligible lines regardless of who wrote them. Turning recording off also stops use of learned phrases.
- **Bed and respawn** track the last verified bed separately from the current personal respawn setting. Clearing that setting leaves the bed memory intact. The mod checks only loaded terrain and never assumes a remembered bed still exists.
- **Login habits** count joins by weekday and hour in the server's local time and summarize completed session lengths. One disconnect timestamp gates the next login and is consumed on return.
- **Last logout** stores one dimension, exact position and facing, replaced on the next disconnect.

The two location observations use `privacy.rememberLocations`. Login statistics use `privacy.rememberLogins`. Both default to on. Disabling collection preserves previously saved observations. The JVM setting `-Dnightsignals.disableChatHistory=true` disables recording and use of learned lines. See [validation](docs/configuration.md#validation). Minecraft's normal logs and configured fictional lines are separate.

## Build and test

Use Python 3.10 or later with JDK 25 tools on PATH. The build verifies the 26.3 server bundle and pinned Fabric libraries, reusing local Prism libraries where available. No Minecraft code is packaged in the mod.

```sh
python tools/test_config.py
python tools/test_modules.py -v
python tools/test_release.py -v
python tools/test_agents.py -v
python build.py --test
python build.py --test --fabric-api "/path/to/matching-fabric-api+26.3.jar" --profiles
```

The build puts the mod in `build/libs/`. Test builds inspect the compiled JAR for module dependencies, validate the presets and settings reference, then run a separate smoke JAR in isolated GameTest worlds. The server tests exercise concurrent viewers, command permissions, denial paths, movement, weather, real edits, temporary overlays, terrain budgets, persistence, Overworld registry checks, the dungeon template and Backrooms travel. Main logs are `build/test-loader.log` and `build/test-api.log`.

Use `--profiles` to boot separate servers for the current defaults, a manual-only preset, a dimension filter, disabled and invalid files, restricted Backrooms routes and missing or mismatched Backrooms room data. Supplying `--fabric-api` also runs those profiles with that API. Select one fixture with `--profile v2-filtered`. The `save` profile writes current data and reopens it from disk. Existing config files must remain byte-identical. The tests need verified dependencies on first use.

Run `python build.py --profile removal` to save two visitors and an unrelated player during Long Night. Independent server processes reopen that save with events enabled, disabled, with Night Signals removed, and with only the vanilla server libraries and test driver. The test checks world generation, time, spawns, inventory, XP, ender pearls, builds, filtered signs, a surviving mob, the scoreboard, all six private records and a vanilla resave. With `--fabric-api`, removing Fabric API too can produce a missing `fabric-convention-tags-v2` warning. Removing only Night Signals must produce no missing pack warning.

The server tests check both packet paths with a simulated Geyser session, including the event budget, timing, Java fallback and recovery. Test-only classes stay out of the release.

These tests cannot establish what a connected client sees or hears, Bedrock translation through Geyser or compatibility with a complete third-party modpack. Skin resolution runs asynchronously. A watcher may initially use a default appearance. Large block scans can still affect tick time.

## Credits

This port continues the supplied Night Signals 0.2.0 project. It includes work adapted from [Server-Side Horror 5.4 by Mars](https://github.com/Mars-The-Planet/server-side-horror/tree/6d22ba6eb4e4dca272bb03d157e5748237d7d171) under the [MIT license](LICENSE.txt).
