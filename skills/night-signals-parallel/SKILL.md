---
name: night-signals-parallel
description: Plan or carry out concurrent Night Signals 26.3 tasks in separate Git worktrees. Use for file assignments, shared Java changes, conflict checks and branch handoff in this mod.
---

# Coordinate Night Signals work

Find the assigned repo or linked worktree containing `tools/agents.py`. From the Friends Survival workspace the main checkout is `night-signals-26.3`. Read its `AGENTS.md` and `docs/agent-context.md`. Use that checkout's copy of this skill when versions differ.

## Plan the split

Check `git status -sb`, `git worktree list`, `python tools/agents.py list` and `python tools/agents.py areas`. Reuse existing assignments. Choose a single integration owner. Use parallel tasks only for separable work. One agent can also execute assignments sequentially. Delegation requires authorization in the current session.

For each task give the worker a goal, exact path, base SHA, owned files, interfaces shared with others, acceptance criteria and what stays untouched. For a new event agree on start success, busy, tick and stop semantics before splitting feature logic from registration. If one task needs another to compile, land the interface first or use a committed prerequisite as its base and integrate in dependency order.

Review [event ownership](../../docs/agent-context.md#ownership-and-regression-map). Reserve `catalog` for the ID, cause and binding, `events` for admission and pacing, `config` for tunings and generated files, and `commands` for adapters. Reserve `tests` for the shared smoke driver and cross-feature suites. The `boundaries` group covers module checks. Assign shared primitives such as `audio` and `scans` explicitly. A module worker can hand the exact catalog row, option keys, class names and assertions to those owners.

## Assign from the coordinator checkout

This example demonstrates two independent tasks. Substitute the actual work. In PowerShell check `$LASTEXITCODE` after each command. Pass the same committed base for independent tasks.

```powershell
$base = git rev-parse refs/heads/main
python tools/agents.py start tree-cover --area watcher --base $base --goal "Test escape around a lone trunk"
python tools/agents.py start dig-sound --area mining --base $base --goal "Check pickaxe timing on deepslate"
```

- Each start creates `agent/<name>` in a sibling `.ns-work/<name>` and prints the absolute path. Switch to that path before editing, compiling or testing. Verify with `git rev-parse --show-toplevel` and `git branch --show-current`. Uncommitted edits in the main checkout stay there.
- `--area` and `--file` can repeat. Claim exact repository-relative paths for new files. Use `python tools/agents.py extend tree-cover --file src/test/java/smoke/Check.java` when an extra file is free. A conflict identifies its current owner. Arrange the shared change through that owner. Extending a ready assignment reopens it.
- The helper stores assignments and handoffs in SQLite under the common Git directory. It coordinates linked worktrees on one machine. It cannot block direct edits or see independent clones. Compare assignments in chat for remote collaborators. Keep secrets out of notes.
- Each checkout has a fresh `build/`. To save a download, copy only the pinned `build/server.jar` if available from a completed build. The builder verifies it. Do not share writable build directories or run two builds in one worktree.

## Hand off and integrate

1. Review `git diff --check`, stage specific files, review `git diff --cached` and commit locally. Use the project's existing commit identity or a per-command identity if none is configured. Leave the branch checked out.
2. Run `python tools/agents.py ready tree-cover --note "Trunk test passes with python build.py --test. No command changes. Bedrock untested."` with actual results. Include any required wiring or failures. This records the exact commit and verifies a clean tree and assigned paths. It does not run tests. Stop editing after handoff unless the coordinator reopens the task.
3. The integrator uses `list` to compare the recorded commit to the branch tip, inspects the diff from the recorded base and integrates by commit as described in `skills/night-signals-release/SKILL.md`. A ready task retains ownership until merged.
4. From the main checkout, run `python tools/agents.py finish tree-cover` after merging. This releases claims, preserves the worktree and branch, and also works for clean unused assignments still at their base. Do not discard unfinished commits. For a changed or abandoned task preserve the work and agree on its disposition.
5. If cleanup is appropriate, verify the exact path, clean status, merged tip and any ignored captures or backups first. From outside the worktree use `git worktree remove <path>` without force, then `git branch -d agent/<name>` if no longer needed. Never remove another agent's active checkout.
