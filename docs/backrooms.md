# Backrooms

Night Signals generates six shared dimensions and a boiler floor using built-in terrain code and vanilla blocks. No second mod, resource pack, template JAR or download is needed. [Vanilla Backrooms](https://modrinth.com/mod/vanilla_backrooms) and [The Backrooms](https://modrinth.com/mod/backrooms-server) inspired the layout. The rooms are original. There are no special loot tables, drinks or keys.

## Survival

With automatic events enabled, three successful suffocation hits during one continuous encounter inside an Overworld block trigger a Level 0 entry attempt. Damage still applies. Getting clear resets the count. Entry requires safe nearby footing for the return trip. The mod never digs out the player or replaces a block to make space.

Look for **black floor tiles between golden lights**. Step on them to advance to the next enabled level. The route runs from 0 through 5, down to the boiler room, then back outside. If the boiler is disabled, the hotel exit returns you directly. The last enabled destination always leads back to the first saved outside location.

**Crouch and look straight up for five seconds** to leave without commands. This works even if new entries are disabled. If the saved position is blocked or missing, this gesture uses the emergency spawn exit.

For a quick test in a separate instance, use the [Backrooms test preset](../examples/backrooms-test/serversidehorror.json) as `config/serversidehorror.json` and restart. It keeps manual commands on, enables only Backrooms for automatic events and skips both grace checks for travel. In Survival, enter with `/horror backrooms` and walk east to X 72, Z 22 in a freshly generated lobby. The marked floor leads to the garage. For the remaining levels, look near X 14, Z 8. Test the crouch exit from any floor.

## Generation

Level 0 opens in a 48 × 48 atrium with a clear 20 × 20 center. Outside, each 48 × 48 area has a one-in-three chance of partitioned rooms and open doorways. The others use open halls assembled from 4 × 4 cells with pillars, short walls, turns and occasional repeated patterns. The generator connects walkable floor within each chunk and aligns openings across chunk edges. Each area outside the atrium has a threshold near its center.

The garage, utility halls, station, office, hotel and boiler floor use mirrored 32 × 32 groups with a marked passage in each. The hotel and boiler share a dimension. Terrain generation writes only inside the chunk being built.

## Entry controls

In [v2 settings](settings.md#backrooms), use `events.backrooms.tuning.noclip`, `suffocationHits` and `automaticTransitions` to control survival travel. The event's `oneIn` applies once per qualifying suffocation encounter. A value of zero disables natural travel. Automatic entry and crossings respect the event whitelist, grace settings, source dimension filters and travel policy. Include the level dimensions as well as the Overworld if using an allowlist. Manual-only configurations keep automatic travel off.

`events.backrooms.enabled` controls new visits. Its `tuning.levels` lists destinations from 0 to 5. The `boiler` switch controls the lower floor. The `room` and `next` switches control the respective commands. The next-level command skips unavailable levels. `capabilities.travel` also gates the bedrock and dungeon relocations. Restart after editing.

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

## Upgrading an existing save

The saved dimension IDs remain `serversidehorror:vanilla_backrooms/level_0` through `level_5`. The old data JAR is ignored. Previously generated chunks and player builds stay in place. Only new chunks get the new layout and working thresholds. At boundaries, old walls and floor heights can interrupt new passages. Use `/horror backrooms room` to explore farther out or the crouch gesture to leave. Pre-0.4.53 dimensions remain available for recovery. No world reset is needed.
