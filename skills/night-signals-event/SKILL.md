---
name: night-signals-event
description: Implement, refactor, debug or test a Night Signals 26.3 event, trigger, command, configuration, per-viewer effect or world hook. Use for event ownership, scheduling, cleanup and game tests.
---

# Change a Night Signals event

Read [AGENTS.md](../../AGENTS.md), [project context](../../docs/agent-context.md) and [the implementation guide](../../docs/event-development.md) in the assigned checkout. Follow the [parallel workflow](../night-signals-parallel/SKILL.md) when work overlaps. Confirm paths with `python tools/agents.py list` and `python tools/agents.py areas`.

## Trace one effect

- Reproduce the behavior. Identify the stable ID, trigger, family, recipient, lifetime, first committed effect and all public command spellings in the [directory](../../docs/events.md).
- Trace the real path through `EventRuntime.request`, `EventPolicy` and `EventCatalog`. Preserve source permissions and physical requirements. Check the natural and manual routes separately. Following Gaze also has a Watcher-specific gate. World hooks use the shared policy directly.
- Give each event its own state. Share small services such as `PrivateSound`, `StepAudio` or `BlockSearch`. Never call a sibling, look up its rules or dispatch recursively. Keep visitor timing in `VisitorChain` and the Following Gaze cue in `EventPacing`.
- Use `EventRun` for acceptance, progress and one terminal outcome. Observe value-only `EventOutcome` notices. Check session identity before using a deferred notice. Bound pending work and revalidate before writing. Use `SessionKey` with an owner and level for lasting effects. Restore temporary packets on stop, death, transfer or disconnect where appropriate. Never undo completed world edits.
- Put typed settings in `Tuning` and `Settings`. Support only the current format. Add legacy support only on explicit user request. Update `ConfigReference` and run `python tools/test_config.py --generate`. List only playable events and usable controls in the generated guides and presets. Verify that the presets round-trip through the reader and the schema rejects unsupported fields. Keep recovery commands available while disabled.
- Add classes to `tools/check_modules.py` and `tools/agents.py`. Confirm real 26.3 signatures against the extracted pinned server using `javap`. Keep test doubles and Geyser stubs out of production.

## Prove the behavior

Register a deterministic test in a suite reached by `src/test/java/smoke/Check.java`. Verify a successful request, a blocked one, an interruption and cleanup. Disable the event alone and exercise every applicable command and hook. Test both personal and targeted forms when available. Then use `TestSettings.isolate(id)` to prove it can start with every sibling off. For persistent state use `ModSavedData.type` and run the current save round trip. Check simultaneous players, negative packet assertions, loaded chunks and committed world state as relevant. Restore fixture settings, sessions, blocks and random state.

Run `python tools/test_modules.py -v`, `python tools/test_agents.py -v` and `python build.py --test`. Confirm the new assertion ran and `build/test-loader.log` contains `NIGHTCHECK PASS` and `All 1 required tests passed`. Use the [integration workflow](../night-signals-release/SKILL.md) for the Fabric API and startup matrix. Report the commit, observed behavior, tests and any gaps. Server packet assertions do not establish connected client rendering or audio.
