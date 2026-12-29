# Implementing an independent Night Signals event

This guide is for the next person or AI agent changing gameplay. Read [AGENTS.md](../AGENTS.md) and [project context](agent-context.md) in the assigned checkout first. The [event workflow](../skills/night-signals-event/SKILL.md) is the short checklist. The [event directory](events.md) and [settings reference](settings.md) describe the current contract.

## Before editing

1. Confirm the Minecraft version and mod ID in [fabric.mod.json](../src/main/resources/fabric.mod.json). Check `git status -sb`, `git worktree list` and `python tools/agents.py list`. Preserve user edits. For overlapping work, use the [assignment workflow](../skills/night-signals-parallel/SKILL.md) and one owner for each shared file.
2. Write down the stable ID, family, trigger unit, audience, world impact, physical preconditions, first committed effect, terminal conditions and cleanup. Identify what should happen when the player investigates. Decide which controls affect natural rolls, manual entry and follow-up eligibility.
3. Reproduce the problem in an isolated test before changing it. Locate the real 26.3 method with `javap` if a mixin is involved. Keep the dedicated server free of client imports, required Fabric API classes and mandatory Geyser links.

## Where a request goes

```text
player hook or command -> EventCatalog.Binding -> EventRuntime.request
                                                   |
                                       EventPolicy and conflicts
                                                   |
                                        module with EventRun
                                                   |
                                      ordered EventOutcome values
                                                   |
                                   fixed escalation and observers
```

[EventId](../src/main/java/com/mars/serversidehorror/EventId.java) is the stable metadata table. [EventCatalog](../src/main/java/com/mars/serversidehorror/EventCatalog.java) is the only place that binds code to an ID. [EventRuntime](../src/main/java/com/mars/serversidehorror/EventRuntime.java) owns one viewer's admission, live requests, cooldowns and notifications. The raw action overload exists for test probes. Production callers use an ID or an already paired binding.

A module may read its own `run.id`, immutable tuning and capability limits. It may use a shared service. **Never start another event, call the director, borrow a sibling's configuration, inspect its queue or create its session state.** If two events need one behavior, extract a small service and pass it the caller's data. For example, `StepAudio.Sprint` has a separate instance for a walk and for a miner. Switching off footsteps leaves a mining sprint intact.

Variants can share implementation code. Give each a stable ID, a complete settings object and independent mutable state. Examples include the different head sources, separate watcher retry slots and the two sources of TAB visitors. Explicit shared resources such as real blocks, the maximum scan quota and a viewer's occupied TAB names still need coordination.

## Add one event

Use [WaterSplash](../src/main/java/com/mars/serversidehorror/WaterSplash.java) as the small instant example, [CosmeticLightning](../src/main/java/com/mars/serversidehorror/CosmeticLightning.java) for delayed multi-viewer delivery, and [DungeonEntry](../src/main/java/com/mars/serversidehorror/DungeonEntry.java) for verified air-only additions.

Follow [block protection](../AGENTS.md#block-protection) before designing any world effect. Treat every existing block as potentially player-placed. Prefer private packets. Check for indirect damage from neighbors, template contents and cleanup. Exercise legacy settings and operator commands as well as natural triggers. The [effect audit](../README.md#protecting-player-builds) lists retired effects and safe placement rules.

1. **Declare the ID.** Add one `EventId` row. Its lower-case enum spelling is a public JSON and diagnostic key. Keep prior spellings stable. Choose `Trigger`, `Family`, `Scope`, `Flow`, a self command or null, a flat alias only if one actually existed, odds and an optional operator alias. Preserve tick roll order. For a new hazardous effect, default its natural roll off. Consider existing worlds when adding any automatic trigger. Check `edits()`, `travels()`, `needsIdle()`, `delaysFollowUp()`, `pausesPacing()`, `reservesRoll()` and the family conflict rules.
2. **Declare settings.** Put typed options in [Tuning](../src/main/java/com/mars/serversidehorror/Tuning.java) and wire the exhaustive `read` switch. Use `ConfigReader` for defaults, finite bounds, unique IDs and relationships. Make content lists immutable. Define an empty or muted outcome with `unavailable`. A zero chance skips only a natural roll. A zero weight removes a branch. Keep collision checks, valid packet sizes, identity exclusions, permissions and escape routes enforced in code.
3. **Implement the effect.** Accept `EventRun` and return a boolean. Use `run.random` for personal randomness and `PrivateSound` for private cues. Use `run.id.options(MyOptions.class)` for the caller's values. Prefer local data for instant effects. A lasting effect owns its `SessionKey` and extends `SessionPart`. Check `KEY.find` before observing a session so passive hooks do not create one.
4. **Register the handler.** Add the case to `EventCatalog.handler`. An ordinary command needs only its metadata and a help entry. A parameterized command gets an explicit typed binding in the catalog and a thin Brigadier adapter in `ManualCommands` or `CommandRegistry`. Validate arguments before mutation. Preserve result counts and private issuer feedback. Keep recovery and diagnosis available when new triggers are disabled.
5. **Connect the trigger.** `NaturalEvents.Plan` caches tick, join and wake candidates for the session, settings and world grace state. Do not roll the same chance again inside the handler. Interaction-specific preconditions can require a late roll. Use the existing door adapters as examples of physical checks before commitment. Keep mixins short and register any new mixin in `serversidehorror.mixins.json`.
6. **Classify and document.** Add the implementation to `MODULES` in [check_modules.py](../tools/check_modules.py), its source and test paths to [agents.py](../tools/agents.py), and its purpose and option explanations to `ConfigReference`. Update `COMMANDS.md`, help and the context map when behavior changes. Run `python tools/test_config.py --generate` and review the resulting examples, schema and reference pages. Never hand-edit generated files or historical fixtures.
7. **Prove it runs.** Register tests in the smoke entry point or an already invoked suite. In `IsolationCheck` or a dedicated fixture, start it with `TestSettings.isolate(id)` so every sibling is off. Check the reverse case in `ModuleCheck`. A compiled test class alone provides no coverage. Keep fixtures, test stubs, synthetic players and forced settings under `src/test`. Check the verification list below before handing off.

### Worked example of a delayed handler

The sketch illustrates the lifecycle for a private cue with a short waiting window. The predicates and cue delivery belong to the new module. It deliberately contains no dispatch calls.

```java
static boolean request(EventRun request) {
    var part = KEY.of(request.player);
    if (part.run != null) return request.fail("Already waiting.");
    part.run = request;
    part.remaining = request.id.options(CueOptions.class).timeoutTicks();
    request.queue();
    return request.success("Waiting for a suitable surface.");
}

@Override void tick() {
    if (run == null) return;
    if (!run.valid()) {
        clear();
    } else if (sendIfReady(run)) {
        run.complete();
        clear();
    } else if (--remaining == 0) {
        run.expire("No suitable surface.");
        clear();
    }
}
```

Use a positive deadline. `sendIfReady` must return true only after delivery. For an effect with multiple visible frames, call `run.start()` at the first committed frame, keep the session state and call `complete()` after the final frame. Cleanup must also work when interrupted between frames.

## Lifecycle and ownership

| Operation | Meaning |
| --- | --- |
| `return run.fail(reason)` | The request never started. A reason is available to the issuer and diagnostics |
| `return true` on an instant effect | The dispatcher emits started and completed in order |
| `run.queue()` | A request was accepted for later work. It has spent no start cooldown |
| `run.valid()` | Recheck the current viewer, world, hard switches and pending policy before delayed work |
| `run.start()` | The event committed once. Automatic pacing and reuse timers can begin |
| `run.discover()` | Emit one `DISCOVERED` observation during a started run. This leaves the run active and does not schedule escalation |
| `run.complete()` | End a started effect. For a queued one-shot this also reports its start |
| `run.cancel(reason)` or `run.expire(reason)` | Interrupt or time out. A queued failure never becomes a success |

- `accepted()` includes pending work. `started()` remembers a past start even after completion. `live()` identifies work still queued or running. Do not infer success by counting packets, queue entries or timer changes.
- The first actual edit commits a terrain job. A watcher commits when sent to the viewer. A pending bolt or mask commits only on delivery. Walking, mining and mimic commit when a valid simulation or movement listener becomes active. A private mining torch can outlive its audio and retains cleanup state.
- `MinecraftServerMixin` advances session parts once at server tick head. `ServerPlayerMixin` advances personal scheduling at player tick tail. A part created while another part advances waits for the next pass. Never register a second tick loop for the same job.
- `PlayerEvents` owns state by player object and level. Session stop must work on death, replacement, transfer, disconnect and shutdown. Always release server references. Send temporary entity removals and restore current block or inventory state only when the connection and world make that valid. A player may have changed the real block. Do not restore stale snapshots.
- Saved design cycles, door cooldowns, profile data, travel returns and the shared clock have lifetimes beyond a single active request. Preserve data IDs and codec defaults for old saves. Keep the old room exits available when refusing new trips.
- Use [ModSavedData.type](../src/main/java/com/mars/serversidehorror/ModSavedData.java) for new saved records. Minecraft 26.3 calls the data fixer on a disk read, even for the current data version. A null fixer breaks loading despite a successful codec round trip. Run `python build.py --profile legacy-upgrade` to load real 0.4.53 records, change them and reopen the files. Update the test when adding a new record.
- Synchronous chunk unload, world generation and the one Overworld clock roll are world hooks. Apply the same `EventPolicy` without creating a pretend player. Worldgen workers may consult only immutable settings and the published age. `WorldRules` must agree with locate behavior. Owner-only reactions to a shared clock change are separate from the single physical pause.
- Large ambient searches use `BlockSearch`, `ScanBudget` and `TerrainJob`. Copy mutable positions before retaining them. For searches that trace visibility, declare the maximum rays per matched block in `BlockSearch.advance` and call `budget.visible` for each ray. The cursor pauses before a candidate that cannot fit in this tick. Recheck the chosen block separately before writing. Never retain a chunk across ticks or load a neighbor for an ambient effect. Revalidate support, bounds, visibility, materials and a safe landing before mutation. Keep permanent writes separate from cleanup.

## Overlapping encounters and future chains

[Escalation](../src/main/java/com/mars/serversidehorror/Escalation.java) coordinates both the delayed pair and one overlapping cue. Following Gaze gets one synchronous Watcher attempt after the session parts advance, even while The Stare pauses the ordinary pacing timer. Natural starts use the follow-up route and manual tests use the self-command route. The director links the exact Watcher run to the group through `EventCatalog`. It drops the link when The Stare ends. A missed cue never queues a later spawn.

`WatcherPlacement` ranks the visible point and constrains the search before pathfinding. FOCUS retains ordinary placement. PERIPHERAL uses a 60–100° horizontal angle, BEHIND uses 100–160°, ANYWHERE removes the angle preference and TARGETED searches within eight blocks of a given point. Directed searches share recent sites and the server budget, use separate search cursors and allow only silent steps or peeks that fit the remaining time. Keep new pairings in the director. Modules never dispatch one another.

`EventRuntime.observe` returns an unsubscribe action. Notifications are immutable [EventOutcome](../src/main/java/com/mars/serversidehorror/EventOutcome.java) values with viewer UUID, source dimension, process-local session ID, request sequence, event ID, cause, tick, phase and optional reason. Use `sessionId` and `sequence` together for correlation. Discard stale notices with `currentRuntime.owns(notice)` after a stop, reconnect or dimension change. Never persist a session ID across server restarts. Delivery preserves order even when finishing the preview during a child transition. Listener failures detach that listener. Synchronous recursive dispatch is rejected, including a request for another viewer. Releasing a subscription twice is safe.

A future coordinator should consume outcomes and make decisions on a later server tick. Define which phases count, re-enter the same admission path, apply limits for total duration, steps and repeats, and clear pending choices on session stop. Avoid carrying a live player or world through notifications. The existing pair must continue to produce at most one follower. Only the director uses `followUpWeight`. It draws without replacement among eligible candidates and stops at the first accepted request.

## Verification checklist

| Change | Evidence |
| --- | --- |
| Any switch or range | Flip it alone. Check neighboring rules, bad types and limits, missing values, empty lists, flat aliases and export round trips |
| Command or hook | Exercise the real Brigadier tree or mixin. Verify both allowed and denied paths, permission, result, queued feedback and issuer privacy |
| Private or tracked output | Capture packets for two players, including a viewer who must receive nothing. Test simultaneous requests and independent cleanup |
| Delayed work | Test stale targets, timeout, a hard veto while queued, death, transfer, stop, repeat stop and disconnect |
| World changes | Use a disposable world. Test an occupied last corner, adjacent blocks, inventories, late player placements and stop. Expect no partial edit or forced chunk load |
| Timed behavior | Seed the session random source. Assert tick boundaries, success and failure outcomes, grace and cooldown. Keep timing benchmarks descriptive |
| Save or worldgen | Test an actual disk round trip, an archived save and existing exits, missing optional data, generation and locate gates, negative coordinates and a fresh boot |

```powershell
python tools/test_config.py
python tools/test_modules.py -v
python tools/test_agents.py -v
python tools/test_release.py -v
python tools/check_reference.py
python build.py --test
```

The [release workflow](../skills/night-signals-release/SKILL.md) adds the matching Fabric API run, configuration startup matrix, archive checks and local tag. Report exactly which suites ran, any untested client observations and the commit. Local work does not imply permission to push, install or change a live server.
