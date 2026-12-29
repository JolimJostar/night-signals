# Level 0 playtest

Night Signals provides the shared `serversidehorror:backrooms` dimension on Minecraft Java 26.3. Use a disposable world for the first playthrough. No additional mod or data pack is needed. The normal `/horror` permission checks apply. Entry is manual.

| Command | Result |
| --- | --- |
| `/horror backrooms` | Enter through a four-block doorway. The command saves your position, dimension and facing in this world. |
| `/horror backrooms leave` | Return to your own saved location. An obstructed return fails and keeps the saved location for another try. |
| `/horror backrooms spawn` | Exit to world spawn if a return point is missing or unsafe. This clears the saved return point. |

Other players stay where they are. Travel ends your personal scares. The world and any block edits inside it are shared. `/horror back` remains for the existing dungeon and bedrock tests.

## Compare generation

Each 48 × 48 room occupies nine chunks. Its four 23 × 23 interiors draw independently from one pool. Eight base layouts have weight two each. Sixteen layouts from the generation experiment have weight one each. The choice between families is 50/50 per interior. Both sets are original Night Signals layouts. The base set uses broad partitions and alcoves, while the extra set uses short runs of walls and clusters of pillars.

To disable the extra set, change or add `"backrooms_extra_layouts": false` in `config/serversidehorror.json` and restart Minecraft or the dedicated server. The default is true, including for an existing config with no key. When disabled, only the eight base layouts load. All locations that originally drew a base layout keep the same selection and rotation.

The switch affects newly generated chunks. Existing rooms keep their blocks. A partly generated room can straddle a setting change. For an exact comparison, use two fresh worlds with the same seed, one per setting. For a clean rollback, discard the test copy or restore a pre-test backup. Have everyone leave Level 0 before reverting to a version without this dimension.

## Test coverage

`BackroomsCheck` checks all rotated layouts for reachable floor and aligned doorways, compares both pool settings, examines real blocks in two rooms across negative and positive chunk coordinates and exercises player travel through the registered commands. The emergency exit and saved return data are covered. Lighting and atmosphere still need a visual playthrough.
