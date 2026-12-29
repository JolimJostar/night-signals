---
name: minecraft-testing
description: "Design and verify Minecraft 26.3 server tests for Night Signals. Use for deterministic event checks, real mixin paths, multiplayer packet isolation, configuration compatibility, and dedicated Fabric Loader and Fabric API runs."
---

# Testing Night Signals

Read the [project rules](../../../AGENTS.md). Choose the smallest fixture that can reproduce the bug, then exercise its actual server entry point.

- Put pure parsing, ordering and arithmetic tests next to the relevant code in `src/test/java`. Register checks with the existing smoke harness. A class compiled into the separate test JAR only runs if the harness invokes it.
- Arrange real blocks and players in a disposable world. Force deterministic chances and delays in the fixture. Assert the precondition, transition, observed packet or block, terminal state and cleanup. Restore altered state even if assertions fail. Avoid relying on lucky rolls or the wall clock.
- For private effects, collect both viewers' packets and assert what the second viewer did **not** receive. For shared effects, verify the actual block, damage or clock. Test independent subjects, logout, dimension change, death, cancellation and timeout where applicable.
- Exercise both allowed and denied paths through Brigadier or the actual mixin. Include legacy configuration and disabled behavior. Count pending work, messages and world writes when testing suppression.
- Verify [module ownership and config compatibility](../../../docs/event-development.md#verification-checklist). `python tools/test_modules.py -v` compiles good and bad dependency examples. `python tools/test_config.py` checks controls, migration and generated docs. Use `--profile v2-filtered` for a dimension test and `--profile legacy-upgrade` for a disk round trip from the archived server.
- Run `python build.py --test` from the assigned checkout with Java 25. For integration, run `python build.py --test --fabric-api "<matching 26.3 API jar>" --profiles`. The builder creates temporary game directories, separate test metadata and the smoke mod. Leave normal saves and installed mods alone.
- Read `build/test-loader.log` and, after the second run, `build/test-api.log`. Check for `NIGHTCHECK PASS` and `All 1 required tests passed` in each fresh log. Trace failures from the first exception or failed assertion. Re-run both after fixes. Report dedicated-server coverage separately from any in-client visual checks.

[Upstream and license](../README.md)
