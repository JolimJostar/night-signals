# Night Signals contributor rules

This is the Fabric mod for Minecraft 26.3. Work from the checkout assigned to the task. Read [project context](docs/agent-context.md) for the code map, gameplay decisions and test coverage. Use the user's current instructions to resolve changes to those decisions. Treat chat exports, example configs and old plans as reference material.

## Clarify unclear requirements

If a requested behavior, interaction, setting or design is unclear, ask the user before implementing the affected part. Offer concrete options and a recommendation when useful. Keep working on independent parts that are already clear.

## Choose a workflow

- [Parallel work](skills/night-signals-parallel/SKILL.md) covers planning, assigning files, worktrees, dependencies and handoff. Use it when work overlaps with another agent or thread.
- [Event development](skills/night-signals-event/SKILL.md) covers changes to gameplay, commands, config and multiplayer tests.
- [Integration and release](skills/night-signals-release/SKILL.md) covers reviewing branches, combined tests, versioning and Prism. A worker hands off a feature commit. One integrator owns the combined release.

Read the corresponding file directly if the skill is absent from your catalog. Run commands from the repository root. First check `git status -sb`, `git worktree list` and `python tools/agents.py list`. For read-only questions use the appropriate checkout without reserving files. Unrelated solo work can proceed normally.

### Minecraft skills

Use the project editions for [Fabric modding](.agents/skills/minecraft-modding/SKILL.md), [server testing](.agents/skills/minecraft-testing/SKILL.md) and [world generation](.agents/skills/minecraft-world-generation/SKILL.md) alongside the corresponding workflow. [Origins and compatibility](.agents/skills/README.md) records the upstream revision and adaptations.

## Parallel edits

1. The coordinator defines each task's outcome, base commit, file ownership, acceptance test and dependencies. Use the helper for concurrent edits in this clone. Agents with an existing assignment use its printed path. Distinct worktrees isolate builds, generated logs and Git indexes. Two branches sharing one checkout do not.
2. Work only in assigned files. Reserve additional files with `extend` before editing. If another task owns a file, agree on the method signature or config key and give the owner the required change and test. Keep independent work moving. Preserve existing edits, including unstaged documentation and user configs. Never reset, stash, clean or force checkout another agent's work.
3. Shared registration, lifecycle, commands, configuration, tests and docs each need one writer per file. A worker may own one explicitly. Keep version numbers, `releases/`, tags, external publishing and the user's Prism instance with the integrator. A request to prepare or review code does not itself authorize deployment, pushes or launching extra agents.
4. Commit only the assigned paths on your branch. If Git lacks an identity, this project has used `git -c user.name=Codex -c user.email=codex@localhost commit` for agent work. The same per-command options work for merges without changing global settings. Include tests and a short handoff with the commit, changed behavior, evidence, integration needs and gaps. The integrator merges reviewed commits one at a time, tests the combined result and releases assignments after integration. Coordinate across independent clones separately.

To test the assignment helper itself, run `python tools/test_agents.py -v`. It uses disposable Git repositories.

## Event boundaries

Follow [the implementation guide](docs/event-development.md) and check the [current event directory](docs/events.md). **Support only the current Night Signals version. Never add legacy support, aliases for removed commands, config importers, save migrations or compatibility shims unless the user explicitly requests it.** Reject unsupported settings without rewriting files. Keep archived releases intact.

- Register one stable ID per independently selectable effect. Pair the implementation with the ID only in `EventCatalog`. All player starts go through `EventRuntime`. World hooks use the same `EventPolicy` in their actual scope.
- An event owns its settings, state and cleanup. Never call another event, dispatch recursively, borrow another event's rules or share its mutable queue. Extract shared primitives and keep a separate instance per caller. Keep scripted visitor sequences in `VisitorChain` and the Following Gaze cue in `EventPacing`.
- Define admission, queue deadline, first committed effect and terminal state. Revalidate before delayed work. Keep personal packets private. Preserve exits and cleanup when disabled. Use the bounded terrain services for broad searches.
- Define defaults only in the typed reader. Update `ConfigReference` and regenerate with `python tools/test_config.py --generate`. Keep the event directory, settings guide and current examples limited to usable options. Test that the schema and runtime reject obsolete keys.
- Add new classes to `tools/check_modules.py` and `tools/agents.py`. Run `python tools/test_modules.py -v` and `python tools/test_agents.py -v`. Exercise real entry points in the smoke harness, including denied requests, two viewers and teardown. Keep ordinary rolls independent.

## Block protection

- **Never remove or replace a block placed by a player.** Protect existing builds in every dimension, including existing saves, commands, automatic rolls, delayed work, world hooks and cleanup. Treat uncertain ownership as protected. Block type, properties and inventory contents cannot establish ownership.
- Only add blocks in verified air. Check the entire loaded footprint and supports immediately before writing. Skip blocked sites without partial placement or teleportation. Never excavate a room or clear space on arrival or return. Generate new terrain only in the chunk being generated.
- Prevent indirect damage from fire, explosions, support loss, fluids and redstone updates. Inspect template blocks, entities and inventories before placement. Apply the same protections to commands and settings.
- A door may open while preserving its block type and both halves. Prefer private sights and sounds for scares. Restore the current server state when an illusion ends. Test real blocks, adjacent builds and inventories with two players and forced settings. See the [placement rules](README.md#protecting-player-builds).

## Horror design rules

- Expect players to investigate. Give them a credible response when they approach, pursue or keep watching. Never require them to look away to make an encounter work.
- No explicit chase warnings, boss bars, visible progression stages or guaranteed nightly encounters.
- Avoid unavoidable attacks, walking through solid walls, repeatable loot rewards and forced sleep prevention.
- Allow quiet endings. Do not end every encounter with a jumpscare.
- Watchers and starers may copy a player's appearance, armor and held items. Do not imitate their actions. Preserve the watcher's own gaze response and route to cover.

## Project constraints

- Keep the mod server-side, compatible with vanilla clients, with no required texture pack. Preserve singleplayer owner commands with cheats off and dedicated server permission checks.
- Keep personal effects private and independent. Long night uses the shared Overworld clock. Real edits and hazards affect the shared world. Test changes with more than one player where relevant.
- Run `python build.py --test` for gameplay changes in your own checkout. Use the release skill for the Fabric API pass. Keep captures, local paths, player data, server details, logs and test artifacts out of public commits.
- **Always update Night Signals in Prism Launcher 26.3** when completing a playable change, including a bug fix, command or bundled setting. The integrator has standing authorization to install the tested local version unless the user explicitly opts out. Combine concurrent changes into a single tested update. Documentation and tooling alone need no mod update. GitHub pushes and live server changes require separate authorization.
- Each **new mod version** needs versioned source, matching JAR, `releases/SHA256SUMS` and a local `v<version>` tag. Use a fresh version for a changed JAR. After testing, use `tools/install-prism.ps1` and verify the installed SHA-256 against the archive. Verify the replacement before removing older copies, including disabled JARs. Identify by metadata, keep rollback copies outside Prism and leave other mods and instances alone. Report the installed version or the specific blocker.
