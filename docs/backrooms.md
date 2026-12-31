# Backrooms

## Room data

Place the unmodified [Vanilla Backrooms 0.1.2 archive](https://modrinth.com/mod/vanilla_backrooms/version/3VkwneNB) by Fawnoculus and OrdenEnderman in `config/Vanilla-Backrooms-0.1.2+1.21.11.jar`. Keep it out of `mods`. Only Night Signals runs on 26.3. On a dedicated server only the server needs the archive. From this checkout, `python tools/vanilla_backrooms.py "<Minecraft directory>/config"` fetches and verifies it.

After a restart, look for `Vanilla Backrooms loaded 132 templates from 44 pools`. Missing or changed data disables new visits. Recovery commands remain available. Minecraft never downloads or executes the archive.

## Shared visits

Everyone on the server shares one maze across Levels 0–5 and the boiler room. The first visitor starts a new random layout. Travelling between levels keeps the same visit alive, even if Level 0 is empty. A disconnect counts as leaving. Reconnecting starts you outside, using a safe return point or respawn.

**Take everything you want to keep.** You can build, drop items and store equipment during a visit. When the last player leaves, the server detaches the levels, closes their chunks and deletes that visit's storage, including every block and item left behind. The next visit can start while the old files finish closing. A normal shutdown ends the visit. A crash can leave an unused folder under `night-signals-visits`. The game creates a new folder each time and never reopens an old one.

While you are inside, an autosave writes an outside location to the player file without moving you. Ender pearls thrown inside the visit stay out of the save. You cannot use `/spawnpoint` or `/setworldspawn` to make a temporary level a permanent spawn. If the server stops during death recovery, the next login uses your personal respawn with the mod installed, or world spawn [after removal](../README.md#removing-night-signals).

The server deletes only the directory it created for that visit. It leaves the files in place and logs a warning if a level fails to close, the directory loses its ownership marker or the file tree contains a link.

Four notes from an earlier explorer stand just south of the Level 0 starting point. Read the six boards from left to right. The two longer messages each fill a pair. The notes describe the changing maze and a possible portal beyond the signs.

### Fragments of the Overworld

Look for pieces of other players’ builds and their handwritten signs throughout Level 0. They are more common in the first ring around spawn. They appear in clear space with a walkable border, outside the start room, bed hall and original exit rooms. A player’s message is a memory, so it might give bad directions.

The first visitor starts the draw. The server excludes that visitor’s own work and chooses up to 16 different fragments and 16 messages. Everyone sees the same selection until the last player leaves. The next visit prefers different material from the previous visit on that server. A single available piece or message can recur in new locations. With no eligible contributors, the rooms stay as they were.

* The server keeps up to 8,192 recent decorative Overworld placements per save. It joins neighboring blocks by the same builder into pieces up to 5 × 4 × 5. Breaking or replacing a block removes its attribution. The copy includes no inventories, commands or block entities.
* The server remembers up to 512 distinct accepted Overworld sign edits by author and message. Either face can contribute. Copies repeat plain text on both sides and preserve Minecraft’s filtered version. They keep the writer’s language. Changing or removing the original sign does not erase its history.
* Collection begins with new placements and sign edits. Earlier saves lack the placement author or the sign’s source dimension. Offline contributors can appear. The server reads its own saved records without loading distant builds.
* Turn off `privacy.rememberLocations` for build fragments, `privacy.recordSigns` for messages or `capabilities.worldEdits` for both. Restart after changing settings. These switches stop collection and display without erasing recorded history.

### The bed hall

Look in the first 48 × 48 segment east of the Level 0 entrance, from X 48 to 95 and Z 0 to 47. A visitor with an intact Overworld respawn bed adds a shared copy when they reach Level 0. The first open spot is at X 54, Y 3, Z 6. The hall has 16 spaces. Each player and bed can contribute once per visit. Blocked spaces are skipped and a full hall stays as it is.

Each display samples 9 × 5 × 9 blocks, from the floor below the bed to three blocks above it. The two spaces where the bed stood stay empty. The copy keeps the floor underneath, common building materials, stairs, fences, glass and carpet. Missing floor tiles use birch. It leaves out containers, inventory, player messages, entities, fluids and machinery. Beds in the maze cannot change your spawn. Forced spawn points, missing beds and anchors produce no display. Turn off either `privacy.rememberLocations` or `capabilities.worldEdits` to disable the copies.

## Generation

Existing saves work without regenerating the Overworld. The generator places only the part of a 48 × 48 segment inside the chunk being generated. All six levels use the original start rooms and room templates. The hotel and boiler share Level 5.

Level 1 always starts in a parking garage region. The original arrival room stays at the center, surrounded by 120 rooms drawn from the four parking templates. The region spans X and Z from −240 through 287. To find an exit, explore beyond that square. The outer regions retain their seeded mix of parking areas, nested rooms and exits.

Level 0 has 36 template room types plus the bed hall. When a pool draws Common 07, 11 or 20, the generator draws a different common room from that pool. Both original exit rooms remain in the pools.

Level 0 multirooms change only the interior wall columns. Inside the four original shells, [Server Backrooms](https://modrinth.com/mod/backrooms-server) patterns combine empty space, pillars, solid sections and partitions in 4 × 4 cells. Occasionally a whole chunk repeats one pattern. Stripped bamboo walls meet the original birch surfaces and lamp grid. The planner opens paths between isolated areas and all eight doorways before placing blocks.

The 26.3 adapter uses vanilla client blocks and literal sign text. It represents active lights with lit lamps, flickering lights with their saved lamp state and sky panels with light blue concrete. It skips template entities, inventory contents and executable data. It does not run the original mod's item, inventory or lamp-tick code. Seeded room choices can differ from the 1.21.11 mod. The garage, utility and office arrivals stand on the floor one block above the nominal coordinates.

## Sign language

New rooms use the server language in `config/night-signals-chat.json`. Choose `ru` for Russian or `en` for English and restart. Both faces use the same language for every viewer. Previously generated signs and player text stay untouched.

The gallery IDs refer to the original review. Common 05 and Epic 03/05 use the revised lines on S02, S08, S15–S17, S20, S21 and S26. New rooms omit the sign blocks for S04, S12–S14 and S23–S25.

## Finding a way out

In Level 0, each generated **EXIT** or **ВЫХОД** arrow points straight at the nearest exit drop. A wall may be in the way. Use the arrow as a bearing while you look for a way around. A standing sign shows opposite arrows on its two faces so both readers get the same direction. Wall signs appear only where the wall runs parallel to that direction.

Wall torches tell you how close you are. More torches usually mean a closer exit. Each 8 × 8 patch with a suitable wall gets one chance to place a guide torch. The server measures horizontal distance from that spot to the nearest open drop.

| Distance in blocks | Torch chance |
|---|---:|
| Up to 25 | 50% |
| Over 25 through 50 | 25% |
| Over 50 through 75 | 12% |
| Over 75 through 100 | 6% |
| Over 100 | 0% |

Target sign spacing stays at 10–15 blocks under 50, 20–30 under 100, 25–45 under 250, 35–55 under 400, and 45–70 farther away. Gaps can be longer where none of the 16 sign angles intersects the closest drop. The server checks rotated templates using the visit seed, skips uncertain bearings and never loads distant chunks to search.

New rooms replace the fixed sideways arrows in Epic 03 and 05 with these markers. The original downward signs over the Epic 01 drops remain. Spawn, the bed hall, existing chunks and players’ own signs and torches stay untouched.

## Encounters

Across all six levels, ordinary scares start after at least one quiet minute. Two independent delays of up to four minutes each give a five-minute average between opportunities, including that quiet minute. The clock follows each visitor through level changes. An unavailable site costs a short retry. Successful ordinary encounters avoid immediate repeats when alternatives are available. Scares never hold up a noclip exit. The world-age grace period applies outside the maze.

| Ordinary scare | Selection weight |
|---|---:|
| Echoed steps (`mimic`) | 23 |
| Familiar player crossing (`starer`) | 18 |
| Hidden miner | 18 |
| Footsteps | 15 |
| Passing Player | 12 |
| Sprint | 7 |
| Watcher | 4 |
| Mask flash | 3 |

Set `pacing.backroomsOnly` to true to restrict automatic scares to the maze while retaining automatic entry and manual tests elsewhere. Enable the desired events and their natural triggers. The global switch, event whitelist, families, capabilities and dimension filters still apply. Inside the maze, zero odds disable an ordinary scare. Positive odds use the weights above. Hazard events, including the archer, staged attacks and the disconnecting mimic, are blocked here even by command.

`/horror passing` shows a nameless adventurer with a random default skin and matching copper, iron, gold, diamond or netherite gear. Half wear helmets. A pickaxe goes with a torch and a sword goes with a shield. They walk 55% of the time, run 30% and stop to look for the other 15%. A player coming within 12 blocks sends them running for cover immediately.

### Staying too long in Level 0

Each 48 × 48 room has a personal timer. The ceiling lights flicker after 30 seconds and go out at 60. During the blackout only distant masks can appear. A blocked view skips the flash. At 90 seconds ordinary rolls pause and increasingly frequent mask flashes ignore personal grace. Spend ten consecutive seconds outside the room to reset it. Other players keep their own lighting. Torches keep working.

At 120 seconds a cave sound announces the Forgotten, a 2.5-block-tall black silhouette with three pale, ring-shaped eyes. One large eye sits beside two smaller ones. Its rigid limbs slide past each other while its head stays level and tracks you. If you stay put, it tries to emerge onto the open floor ahead of you before closing in. Nearby players see it, but it follows only the visitor who summoned it, even into another room. It starts at 2.5 blocks per second, then speeds up to 4, 5.5, 7 and 8 at 15-second intervals. If it cannot find a route it waits at the barrier, makes a low sound after five seconds, watches for three, simulates four seconds of mining, then goes silent for two seconds before passing through. Repeated barriers or a full minute of pursuit let it phase freely. The cracks are temporary and no blocks change.

The figure disappears harmlessly on contact. Only the player it caught receives a chat message, “The Forgotten caught you.” or “Забытый поймал тебя.” Lighting returns and the room timer rests for a minute. Leaving Level 0, disconnecting or stopping the event clears the pursuit. No destination dimension is required.

## Inventory and recovery

Travel between levels, entry and exit preserve inventory and XP. Breaking blocks in any Backrooms level yields no items or XP. Empty a container before breaking it. You can still drop items by hand.

* At Y 48 or higher, or below Y −64, the game tries your saved Overworld entry point. A suffocation entry uses nearby safe footing. A missing, non-Overworld or obstructed return point sends you to your personal respawn point instead.
* Fatal damage inside the Backrooms triggers recovery on the next server tick. You return to your personal respawn point with your inventory, equipment and XP. There is no death screen. If your spawn is unavailable or inside the Backrooms, you return to world spawn.
* Both forms of recovery work with automatic travel turned off. Other dimensions retain their normal death and block drop rules.

## Survival and exits

With automatic events enabled, three successful suffocation hits during one continuous encounter inside an Overworld block trigger a Level 0 entry attempt. Damage still applies. Getting clear resets the count. Entry requires safe nearby footing for the return trip. The mod never digs out the player or replaces a block to make space.

Explore beyond the entrance. The first Level 0 pool with exits starts at a segment distance of 300 blocks. Both original Level 0 exit rooms include signs. Touching an invisible noclip block in an exit room triggers travel, including during a fall. Every level uses the original exit templates and the default destination draw from Vanilla Backrooms 0.1.2.

| From | Usual destination | Other possible destinations |
| --- | --- | --- |
| 0 | 1 | 2 |
| 1 | 2 | |
| 2 | 3 | 0, 1, 4 |
| 3 | 4 | |
| 4 | 5 | 3 |
| 5 | Outside respawn point or world spawn | 0, 1, 2, 3, 4 |

For a separate test instance, use the [Backrooms test preset](../examples/backrooms-test/serversidehorror.json) as `config/serversidehorror.json` and restart. It keeps manual commands on, enables only Backrooms for automatic events and skips both grace checks for travel. Use `/horror backrooms room` to sample distant rooms.

## Entry controls

In [v2 settings](settings.md#backrooms), use `events.backrooms.tuning.noclip`, `suffocationHits` and `automaticTransitions` to control survival travel. The event's `oneIn` applies once per qualifying suffocation encounter. A value of zero disables natural travel. Automatic entry and crossings respect the event whitelist, grace settings, source dimension filters and travel policy. Include the level dimensions as well as the Overworld if using an allowlist. Manual-only configurations keep automatic travel off.

`events.backrooms.enabled` controls new visits. Its `tuning.levels` limits destinations. Disabled levels drop out of the draw. An exit with no remaining destination returns outside. The `boiler`, `room` and `next` switches control the manual tour. If travel is disabled, filtered or restricted, crouch and look straight up for five seconds for emergency recovery. This tries your first safe outside location and falls back to world spawn.

## Travel

Singleplayer owners can use these commands in Survival with cheats off. Guests and dedicated players must be operators with gamemaster permissions or higher. Rooms are shared. Travel moves the caller or the one player selected by `/horror target <player> backrooms`. Use `/horror target <player> backrooms leave` to bring a guest back.

| Command | Destination |
| --- | --- |
| `/horror backrooms` or `/horror backrooms 0` | Tutorial Level |
| `/horror backrooms 1` | Habitable Zone, including parking areas |
| `/horror backrooms 2` | Abandoned Utility Halls |
| `/horror backrooms 3` | Electrical Station |
| `/horror backrooms 4` | Abandoned Office |
| `/horror backrooms 5` | Terror Hotel |
| `/horror backrooms boiler` | Boiler floor beneath the Level 5 hotel |

Use `/horror backrooms next` to tour 0 through 5, the boiler floor, then 0. The longer selector works too, for example `/horror backrooms level 3`. Use `/horror backrooms room` near the entrance to jump out to segment 16, then continue east one segment per command. Repeated rooms are possible.

`/horror backrooms leave` returns to the first saved outside location. If it is blocked, clear the obstruction or use `/horror backrooms spawn` for an emergency exit to world spawn.
