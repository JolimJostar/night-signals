---
name: minecraft-world-generation
description: "Review or change Minecraft 26.3 world generation and data packs in Night Signals. Use for structures, dimensions, registry keys, chunk generation, Vanilla Backrooms integration, locate behavior and save compatibility."
---

# World generation on 26.3

Read the [project rules](../../../AGENTS.md) and [Backrooms notes](../../../docs/backrooms.md). Identify whether the change belongs to data, a registry reference, a generator or a server hook.

1. Inspect matching vanilla data from the 26.3 server and the exact codec or generator implementation. Check pack format and namespace first. Follow references from dimension to dimension type, generator, biome source and settings. Trace structure sets, structures, template pools and processors back to real resources. Keep identifiers stable for saved worlds.
2. Match the target version's data layout. For example, check the files in `data/minecraft/worldgen/feature/` of the extracted 26.3 game before adding a feature. Check actual registry loading in addition to JSON syntax.
3. Separate generation of new terrain from discovery of existing structures, dimension registration and travel. Test blocked generation and locate behavior independently. Existing terrain stays intact. Preserve a safe exit from an existing dimension even if entry is disabled.
4. For optional external data, inspect the pinned dependency check and the pack registration path. Cover missing and mismatched input. Keep external content out of the shipped JAR. Preserve existing saved return positions.
5. Check fresh chunks, a persisted world or save fixture, dimension boundaries, target height, safety and negative coordinates. Confirm ambient work avoids forcing additional chunks. Run the [testing workflow](../minecraft-testing/SKILL.md) and inspect startup for registry errors. Describe any untested migration case.

[Upstream and license](../README.md)
