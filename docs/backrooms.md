# Backrooms

## Room data

Place the unmodified [Vanilla Backrooms 0.1.2 archive](https://modrinth.com/mod/vanilla_backrooms/version/3VkwneNB) by Fawnoculus and OrdenEnderman in `config/Vanilla-Backrooms-0.1.2+1.21.11.jar`. Keep it out of `mods`. Only Night Signals runs on 26.3. On a dedicated server only the server needs the archive. From this checkout, `python tools/vanilla_backrooms.py "<Minecraft directory>/config"` fetches and verifies it.

After a restart, look for `Vanilla Backrooms loaded 132 templates from 44 pools`. Missing or changed data disables new visits. Recovery commands remain available. Minecraft never downloads or executes the archive.

## Generation

Use a fresh world to see the original Level 0 spawn. Existing chunks and player builds stay intact. The generator places only the part of a 48 × 48 segment inside the chunk being generated. All six levels use the original start rooms, weighted distance bands, room templates and exit locations. Level 1 includes parking regions and nested rooms. The hotel and boiler share Level 5.

Level 0 has 36 room types. When a pool draws Common 07, 11 or 20, the generator draws a different common room from that pool. Other seeded room choices stay in place, including both exit rooms.

Level 0 multirooms change only the interior wall columns. Inside the four original shells, [Server Backrooms](https://modrinth.com/mod/backrooms-server) patterns combine empty space, pillars, solid sections and partitions in 4 × 4 cells. Occasionally a whole chunk repeats one pattern. Stripped bamboo walls meet the original birch surfaces and lamp grid. The planner opens paths between isolated areas and all eight doorways before placing blocks.

The 26.3 adapter uses vanilla client blocks and literal sign text. It represents active lights with lit lamps, flickering lights with their saved lamp state and sky panels with light blue concrete. It skips template entities, inventory contents and executable data. It does not run the original mod's item, inventory or lamp-tick code. Seeded room choices can differ from the 1.21.11 mod. The garage, utility and office arrivals stand on the floor one block above the nominal coordinates.

## Sign language

New rooms use the server language in `config/night-signals-chat.json`. Choose `ru` for Russian or `en` for English and restart. Both faces use the same language for every viewer. The arrows, symbols and blank signs stay in place. Previously generated signs and player text stay untouched.

The gallery IDs refer to the original review. Common 05 and Epic 03/05 use the revised lines on S02, S08, S15–S17, S20, S21 and S26. New rooms omit the sign blocks for S04, S12–S14 and S23–S25.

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
