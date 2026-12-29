---
name: minecraft-modding
description: "Implement or debug Minecraft 26.3 Fabric Loader server code in Night Signals. Use for Mojang names, registries, mixins, packet visibility, lifecycle hooks and compatibility with vanilla clients."
---

# Minecraft modding on 26.3

Read [AGENTS.md](../../../AGENTS.md) and the [event workflow](../../../skills/night-signals-event/SKILL.md) first. Check the loader metadata in `src/main/resources/fabric.mod.json` against `build.py`. Use Java 25 and the names from the pinned server. Compile with the repository's Python builder. Fabric API is optional.

1. Identify where the change runs. A physical dedicated server cannot load rendering or client classes, even behind a logical-side check. An integrated server still needs per-server state cleanup when the owner leaves a save.
2. Inspect the real owner, descriptor, call sites and side effects in the target server JAR. Use `javap -p -c -classpath <extracted-server-jar> <class>`. The distribution JAR bundles the game under `META-INF/versions/`. A successful compile alone cannot verify a mixin injection.
3. For built-in sounds, items and blocks, resolve identifiers against `BuiltInRegistries`. Prefer existing keys, validate configured identifiers and handle missing entries explicitly. Use the level's registry access for data-driven entries. Check the exact 26.3 signature before borrowing examples.
4. Distinguish private illusion packets, real shared world writes and shared time. Send private packets only to the viewer's current connection, allocate unique entity IDs and undo temporary visuals on cancellation. Never broadcast a personal effect. Keep simulation and writes on the server thread. Bound scans and avoid loading chunks for ambient effects.
5. Route event work via the [development guide](../../../docs/event-development.md). Test the mixin's real path, blocked conditions and cleanup with the [testing skill](../minecraft-testing/SKILL.md).

[Upstream and license](../README.md)
