# Backrooms playtest

Use the Night Signals JAR on Minecraft Java 26.3. No other Backrooms mod or data pack is required. Access is command-only. Night Signals adds no automatic entry, level transitions, keys or portals. Each destination is a separate shared dimension built from vanilla blocks. Only the command user travels. A singleplayer owner can run these commands in Survival with cheats off. LAN guests and dedicated players need gamemaster permission.

## Destinations

| Command | Destination | What to look for |
| --- | --- | --- |
| `/horror backrooms 0` | The Lobby | Yellow spaces, bamboo partitions and fluorescent lighting |
| `/horror backrooms 1` | Habitable Zone | Painted parking bays, concrete columns, glass booths and loading areas |
| `/horror backrooms 2` | Abandoned Utility Halls | Low brick arches, oxidized pipes, valves and service rooms |
| `/horror backrooms 3` | Electrical Station | Transformer banks, illuminated switchboards, cable runs and hazard stripes |
| `/horror backrooms 4` | Abandoned Office | Fabric dividers, desks, false windows and glass conference rooms |
| `/horror backrooms 5` | Terror Hotel | Red runners, chandeliers, reception, library and guest suites |
| `/horror backrooms boiler` | Hotel boiler annex | Twelve-block ceiling, copper pressure vessels, glowing fireboxes, pipes and overhead grating |

These are original Night Signals interpretations of the six level themes. The boiler room is a separate stop on the tour. The numbered commands also accept `/horror backrooms level 3` style syntax. You can go directly to any destination, including from outside the Backrooms.

## Travel

- `/horror backrooms` takes you to the original Level 0 entrance.
- `/horror backrooms next` goes from 0 through 5, then to the boiler room and back to 0.
- `/horror backrooms room` explores the current level. This is the previous behavior of `next`. Near the entrance it skips to room X = 16 in the same row. Farther out it advances one room east.
- `/horror backrooms leave` returns you to your original position, dimension and facing even after several stops. A blocked return preserves that location for another attempt.
- `/horror backrooms spawn` exits to world spawn from any of the destinations and clears your saved return point.

Travel ends your personal scares. Block edits are shared. Use the same save to keep existing Level 0 terrain. Have everyone leave before reverting to a version that lacks their current destination.

## Level 0 generation

Starting with 0.4.45, the generator keeps both signed room coordinates when choosing layouts. This fixes duplicate plans at opposite coordinates. The same layouts can still recur by chance. The materials and shell are shared throughout Level 0. Existing chunks keep the old geometry, including any repeats. Use `/horror backrooms room` to reach a different part of the level without resetting the world.

Each 48 × 48 room occupies nine chunks. Its four 23 × 23 interiors draw independently from one pool. Eight base layouts have weight two each. Sixteen layouts from the generation experiment have weight one each. The choice between families is 50/50 per interior. Both sets are original Night Signals layouts. The base set uses broad partitions and alcoves, while the extra set uses short runs of walls and clusters of pillars.

To disable the extra set, change or add `"backrooms_extra_layouts": false` in `config/serversidehorror.json` and restart Minecraft or the dedicated server. The default is true, including for an existing config with no key. When disabled, only the eight base layouts load. All locations that originally drew a base layout keep the same selection and rotation.

The switch affects newly generated chunks. Existing rooms keep their blocks. A partly generated room can straddle a setting change. For an exact comparison, use two fresh worlds with the same seed, one per setting. For a clean rollback, discard the test copy or restore a pre-test backup. Have everyone leave Level 0 before reverting to a version without this dimension.

## Test coverage

`BackroomsCheck` checks the Level 0 pool, distinct room plans, rotated layouts and seams. For each other destination it scans blocks in two generated rooms, checks overhead clearance and routes to all four edges and compares the entrance floor plans. Two simulated players exercise the tour, direct selection, blocked travel, saved returns and emergency exit. Server tests do not verify the client view.
