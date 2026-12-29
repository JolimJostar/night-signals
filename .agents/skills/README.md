# Minecraft skills for Night Signals

These are project adaptations of three MIT-licensed skills by Jahrome907 at [24db50c199f6](https://github.com/Jahrome907/minecraft-agent-skills/tree/24db50c199f6fb88c538c5685c514d5925ab3d13/.agents/skills). See the [license](LICENSE.Jahrome907). The license covers the upstream material. The project's license continues to apply to the mod.

| Installed skill | Source | Changes for this repository |
| --- | --- | --- |
| [Modding](minecraft-modding/SKILL.md) | [minecraft-modding](https://github.com/Jahrome907/minecraft-agent-skills/tree/24db50c199f6fb88c538c5685c514d5925ab3d13/.agents/skills/minecraft-modding) | Official 26.3 names, Fabric Loader, vanilla clients, mixins and packet ownership |
| [Testing](minecraft-testing/SKILL.md) | [minecraft-testing](https://github.com/Jahrome907/minecraft-agent-skills/tree/24db50c199f6fb88c538c5685c514d5925ab3d13/.agents/skills/minecraft-testing) | The two local dedicated-server runs, privacy assertions, lifecycle and negative tests |
| [World generation](minecraft-world-generation/SKILL.md) | [minecraft-world-generation](https://github.com/Jahrome907/minecraft-agent-skills/tree/24db50c199f6fb88c538c5685c514d5925ab3d13/.agents/skills/minecraft-world-generation) | Registry references, structure hooks, optional dimensions and old saves |

Upstream covers multiple game versions and toolchains. These editions keep the relevant guidance, substitute the local build and test workflow, and omit scripts, external validators, other loaders, unrelated server administration and legacy examples. They need no installation into the user's profile. For updates, compare the three source files at a reviewed commit, recheck the license and target game, then adapt the instructions and update the pin. Keep the [project rules](../../AGENTS.md) and the Night Signals workflows authoritative for this repository.
