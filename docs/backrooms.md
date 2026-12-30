# Vanilla Backrooms on Night Signals 26.3

## Install the room data

Use [Vanilla Backrooms 0.1.2 for Minecraft 1.21.11](https://modrinth.com/mod/vanilla_backrooms/version/3VkwneNB) by Fawnoculus and OrdenEnderman (GPL-3.0). Put the unmodified file `Vanilla-Backrooms-0.1.2+1.21.11.jar` in the Minecraft **config** directory beside `mods`. Keep the 1.21.11 JAR out of `mods`. Only Night Signals runs on 26.3. On a dedicated server, only the server needs this file.

From this checkout, `python tools/vanilla_backrooms.py "<path to Minecraft>/config"` downloads and verifies that release. Restart Minecraft or the server after installation. The startup log should report `Vanilla Backrooms loaded 132 templates from 44 pools`. A missing or changed file disables entry and leaves the exit commands available. Night Signals makes no network requests to install room data at runtime.

## Entry controls

In [v2 settings](settings.md#backrooms), `events.backrooms.enabled` controls new visits. Its `tuning.levels` lists destinations from 0 to 5. The `boiler`, `room` and `next` switches can disable the shortcuts independently. The next-level command skips unavailable levels. `capabilities.travel` also gates the bedrock and dungeon relocations.

The event's `dimensions` and `excludedDimensions` refer to the source of the trip. Use `naturalDimensions.exclude` for quiet rooms where manual tests should still work, for example `serversidehorror:vanilla_backrooms/level_2`. Restart after editing. Existing dimensions remain available for saved players. The leave and emergency spawn commands still work if new visits are disabled or room data is unavailable.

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

Use `/horror backrooms next` to tour 0 through 5, the boiler floor, then 0. The longer selector works too, for example `/horror backrooms level 3`. Use `/horror backrooms room` near the entrance to jump out to segment 16, then continue east one segment per command. Repeated rooms are possible. Each level has a fixed entrance pool.

`/horror backrooms leave` returns to the first saved outside location. If it is blocked, clear the obstruction or use `/horror backrooms spawn` for an emergency exit to world spawn.

## Upgrading an existing save

Each level starts fresh in `serversidehorror:vanilla_backrooms/level_0` through `level_5`. Old dimensions stay on disk. If you log in inside an older layout, run a numbered command to travel directly to the corresponding new level or use `leave`. The previous mixing option is ignored. No save reset is needed.

## How close is the generation?

Night Signals reads the original weighted pools and structure templates directly from the verified archive. The 26.3 generator places 48 by 48 segments with the original distance bands, parking regions, rotation rules and nested rooms. It places the part of each structure inside each chunk as terrain generates. The old custom layouts and extra pool are gone.

This is a generation adapter. The 1.21.11 Java code never runs. Exact random choices, particularly nested rooms, can differ for a given seed. Lights use lit vanilla lamps without flickering, sky panels use light blue concrete, and transition and command markers are inert. The adapter skips entity and block entity data such as sign text and inventories. Travel remains command-only. There are no automatic level changes or survival entry triggers.
