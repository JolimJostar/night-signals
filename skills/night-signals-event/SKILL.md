---
name: night-signals-event
description: Implement, debug or test a Night Signals 26.3 horror event, per-player packet delivery, shared world effect, escalation, /horror command or Java and Geyser behavior.
---

# Change a Night Signals event

Work in the assigned checkout. Read `AGENTS.md` and the relevant section of `docs/agent-context.md`. Confirm active ownership with `python tools/agents.py list`. Coordinate shared files through `skills/night-signals-parallel/SKILL.md` when others are editing.

## Trace and implement

- Follow one natural trigger and the manual command to the actual effect. Distinguish independent odds and timers from who receives packets or sees a real block. Match the requested scope before changing shared code.
- Give personal state an owner and dimension. Send sounds via `PlayerEvents.sound` and client illusions through the target connection. Provide teardown on stop, death, logout and dimension change. For temporary block illusions restore current world state. Keep actual world edits explicit.
- New automatic events need a successful-start signal for `Escalation`. Respect enabled flags, world age, busy state, follow-up eligibility and personal grace. A failed placement consumes no event. Manual testing can bypass natural odds while still enforcing physical prerequisites and permissions.
- Keep searches bounded on the server thread, use loaded chunks and check physical support, headroom and visibility for the effect. Match timing to server ticks. Revalidate changing terrain when the delayed action runs.
- When adding a config field, check `ServersideHorrorConfig` and the reflective `ConfigFile` loader, both example JSON files and existing saves. For a command check registration, help, success/failure feedback, ownership and `COMMANDS.md`. Hand shared edits to their assigned writer.
- Check the actual 26.3 method signatures using the verified server bundle under `build/META-INF/versions/26.3/` and `javap` when needed. Keep test doubles in `src/test`.

## Prove the behavior

Add a reproducible success case and a meaningful failure or interruption case. For a private effect exercise two co-located players and ensure stopping one leaves the other intact. For shared changes check actual world state. Restore altered blocks, flags and random state in test cleanup. Ensure the smoke driver calls the new check.

Run `python build.py --test` and inspect `build/test-loader.log` for the new assertions and `NIGHTCHECK PASS`. Also run the API pass for compatibility changes. A simulated Geyser session verifies the outgoing pattern. Real Bedrock rendering requires a connected client. If a demonstration is requested, use a disposable world for an actual game capture and identify the build and edition.

Report what changed, tests run, remaining integration needs and anything unverified. A parallel worker follows the handoff procedure, leaving the release to the integration owner.
