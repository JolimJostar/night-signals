---
name: night-signals-release
description: Integrate completed Night Signals branches, check the combined Fabric build, or handle an authorized Night Signals version, archived JAR, Git tag, GitHub push or Prism installation.
---

# Integrate Night Signals changes

Use the designated integration checkout and its `AGENTS.md`. For every completed playable change, including fixes, commands and bundled settings, the integrator must produce a tested local version and update Night Signals in the Prism Launcher 26.3 instance. The user has authorized this local update by default. Skip it if the user explicitly opts out. Do not turn tooling or documentation changes alone into a mod version. GitHub pushes and live server deployments need separate authorization.

## Review and integrate

- Check `git status -sb`, `git worktree list`, `python tools/agents.py list` and the release history. Coordinate one writer for main and release files. Preserve uncommitted changes. If they overlap, integrate in a clean worktree from the agreed commit and reconcile with the owner before updating main.
- For each ready task compare the recorded head with `git rev-parse agent/<name>`. Inspect `git diff --stat <base> <head>` and the full diff. Check promised tests, command behavior and any cross-feature dependencies. If the tip moved, review and refresh the handoff.
- Merge the reviewed SHA in dependency order, e.g. `git merge --no-ff --no-edit <head>`. Preserve ancestry so `finish` can verify inclusion. Review conflicts with the file owner. Confirm the combined lifecycle, command wiring, event pacing and docs. Test the integrated code. From main release each completed claim with `python tools/agents.py finish <name>`. No branch rewriting is needed.

## Verify a build

Use Python 3.10+ and JDK 25. The Windows example locates the active 26.3 API JAR read-only. Elsewhere pass a matching local API JAR. A missing API still permits the Loader-only test with `python build.py --test`.

```powershell
python tools/test_agents.py -v
if ($LASTEXITCODE) { throw 'Assignment checks failed.' }
python tools/test_modules.py -v
if ($LASTEXITCODE) { throw 'Module guard checks failed.' }
python tools/test_release.py -v
if ($LASTEXITCODE) { throw 'Release verifier tests failed.' }
python tools/check_reference.py
if ($LASTEXITCODE) { throw 'Legacy reference checks failed.' }
$mods = Join-Path $env:APPDATA 'PrismLauncher/instances/26.3/minecraft/mods'
$api = @(Get-ChildItem -LiteralPath $mods -File -Filter 'fabric-api-*+26.3.jar')
if ($api.Count -ne 1) { throw 'Select the matching Fabric API JAR for this test.' }
python build.py --test --fabric-api $api[0].FullName --profiles
if ($LASTEXITCODE) { throw 'Check the failing GameTest log in build.' }
```

Confirm fresh `build/test-loader.log` and `build/test-api.log` for this build, both with `NIGHTCHECK PASS` and the GameTest pass. Check `MODULE PASS` and `CONFIG PASS` in the build output. The build validates the generated docs and config presets as well as the binary. Inspect `build/test-<profile>.log` and `build/test-api-<profile>.log` for the named startup fixture, including the expected invalid-file diagnostic. Check the archived 0.4.53 seed and `legacy-upgrade` save checks in both modes. A change to settings requires `python tools/test_config.py --generate` and review of examples and both reference pages before the final test build. Keep server tests distinct from client observations.

## When producing a new version

1. Pick the next unused version against current main, existing tags and release files. Update `build.py`, `src/main/resources/fabric.mod.json` (`X.Y.Z+26.3`), `README.md` and `COMMANDS.md`. Run both tests on the versioned code. Rebuild if sources change.
2. Inspect the built JAR's `fabric.mod.json` for `serversidehorror`, `Night Signals` and the expected version. Check for accidental smoke classes or test stubs. Copy the tested `build/libs/night-signals-26.3-X.Y.Z.jar` unchanged to `releases/`. Append lowercase SHA-256, two spaces and the filename to `releases/SHA256SUMS`. Update `releases/README.md`. Run `python tools/check_release.py` to verify archived hashes, metadata, documentation links, test exclusions and byte equality. Keep historical releases intact.
3. Stage only intended paths and hunks. Check `git diff --cached --check` and review the staged diff. Commit the matching source, JAR and index together. Tag that commit `vX.Y.Z` locally. Run `python tools/check_release.py --tagged` on the integrated release commit to verify the tag, committed files and clean production inputs. For an authorized push verify the remote and use `git push --atomic origin main refs/tags/vX.Y.Z`. Verify both remote refs against the release commit. Preserve existing tags and avoid force pushes.
4. Confirm the Prism 26.3 instance is closed, run `./tools/install-prism.ps1 -WhatIf`, inspect the target, then run `./tools/install-prism.ps1`. Verify the installed SHA-256 against the archive and repeat the preview to confirm that only the tested Night Signals JAR remains, including a check for disabled copies. The installer checks metadata and saves unarchived rollback copies outside Prism. Leave other mods and instances alone.
5. Report the commit, tag, test results and installed Prism version. If installation or verification is blocked, report the specific blocker and mark the update as pending. Distinguish a local commit from a verified remote push.
