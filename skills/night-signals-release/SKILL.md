---
name: night-signals-release
description: Integrate completed Night Signals branches, check the combined Fabric build, or handle an authorized Night Signals version, archived JAR, Git tag, GitHub push or Prism installation.
---

# Integrate Night Signals changes

Use the designated integration checkout and its `AGENTS.md`. Separate integration, release, publication, Prism installation and live deployment according to the user's scope. Do not turn tooling or documentation changes into a mod version.

## Review and integrate

- Check `git status -sb`, `git worktree list`, `python tools/agents.py list` and the release history. Coordinate one writer for main and release files. Preserve uncommitted changes. If they overlap, integrate in a clean worktree from the agreed commit and reconcile with the owner before updating main.
- For each ready task compare the recorded head with `git rev-parse agent/<name>`. Inspect `git diff --stat <base> <head>` and the full diff. Check promised tests, command behavior and any cross-feature dependencies. If the tip moved, review and refresh the handoff.
- Merge the reviewed SHA in dependency order, e.g. `git merge --no-ff --no-edit <head>`. Preserve ancestry so `finish` can verify inclusion. Review conflicts with the file owner. Confirm the combined lifecycle, command wiring, escalation and docs. Test the integrated code. From main release each completed claim with `python tools/agents.py finish <name>`. No branch rewriting is needed.

## Verify a build

Use Python 3.10+ and JDK 25. The Windows example locates the active 26.3 API JAR read-only. Elsewhere pass a matching local API JAR. A missing API still permits the Loader-only test with `python build.py --test`.

```powershell
$mods = Join-Path $env:APPDATA 'PrismLauncher/instances/26.3/minecraft/mods'
$api = @(Get-ChildItem -LiteralPath $mods -File -Filter 'fabric-api-*+26.3.jar')
if ($api.Count -ne 1) { throw 'Select the matching Fabric API JAR for this test.' }
python build.py --test --fabric-api $api[0].FullName
if ($LASTEXITCODE) { throw 'Check the failing GameTest log in build.' }
```

Confirm fresh `build/test-loader.log` and `build/test-api.log` for this build, both with `NIGHTCHECK PASS` and the GameTest pass. Keep server tests distinct from client observations.

## When producing a new version

1. Pick the next unused version against current main, existing tags and release files. Update `build.py`, `src/main/resources/fabric.mod.json` (`X.Y.Z+26.3`), `README.md` and `COMMANDS.md`. Run both tests on the versioned code. Rebuild if sources change.
2. Inspect the built JAR's `fabric.mod.json` for `serversidehorror`, `Night Signals` and the expected version. Check for accidental smoke classes or test stubs. Copy the tested `build/libs/night-signals-26.3-X.Y.Z.jar` unchanged to `releases/`. Append lowercase SHA-256, two spaces and the filename to `releases/SHA256SUMS`. Update `releases/README.md`. Verify archived hashes and byte equality. Keep historical releases intact.
3. Stage only intended paths and hunks. Check `git diff --cached --check` and review the staged diff. Commit the matching source, JAR and index together. Tag that commit `vX.Y.Z` locally. For an authorized push verify the remote and use `git push --atomic origin main refs/tags/vX.Y.Z`. Verify both remote refs against the release commit. Preserve existing tags and avoid force pushes.
4. For an authorized Prism update, confirm the instance is closed, run `./tools/install-prism.ps1 -WhatIf`, inspect the target, then run `./tools/install-prism.ps1`. Verify the installed hash against the archive and repeat the preview to check for previous copies including disabled JARs. The installer checks metadata and saves unarchived rollback copies outside Prism. Never remove unrelated mods. Keep live server operations separate.
5. Report the commit, tag, test results and the exact destinations updated. Distinguish a local commit from a verified remote push.
