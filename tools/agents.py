"""Local file assignments shared by Night Signals Git worktrees. Python 3.10+."""
import argparse
import json
from pathlib import Path, PurePosixPath
import re
import sqlite3
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
MAIN = "src/main/java/com/mars/serversidehorror/"
TEST = "src/test/java/com/mars/serversidehorror/"


def java(main="", tests=""):
    return [MAIN + name + ".java" for name in main.split()] + [TEST + name + ".java" for name in tests.split()]


# Keep the frequently shared files separate so unrelated module work can proceed independently.
AREAS = {
    "watcher": java("Watcher WatcherSearch WatcherPlacement WatcherPath WatcherEscape WatcherDoors WatcherReveal WatcherSession WatcherTerrain "
                    "WatcherAppearance Apparitions mixin/PlayerAccessor", "WatcherCheck AppearanceCheck"),
    "mining": java("PhantomMining MiningTunnel mixin/MiningActionMixin", "MiningCheck"),
    "steps": java("Footsteps"),
    "sprint": java("SprintSteps"),
    "staged-attack": java("StagedAttack AttackWave Encounter Horde HordeRoster Archer AttackArrow AttackLookout "
                          "mixin/AttackMobMixin mixin/AttackEntityMixin mixin/AttackLootMixin mixin/AttackSkeletonMixin mixin/AttackDamageMixin", "StagedAttackCheck"),
    "mimic-death": java("MimicDeath MimicScene MimicDrops MimicReturn MimicRun mixin/MimicInputMixin mixin/PlayerSaveAccessor", "MimicDeathCheck"),
    "mimic": java("MimicSteps"),
    "knocking": java("Knocking KnockSites", "KnockingCheck"),
    "audio": java("PrivateSound StepAudio WaterSplash", "SplashCheck"),
    "particles": java("Jumpscares ScareMask mixin/BlockDisplayAccessor mixin/DisplayAccessor mixin/TextDisplayAccessor") + ["src/main/resources/night-signals-masks.json"],
    "stare": java("MobStare mixin/MobStareMixin mixin/StareSoundMixin "
                  "mixin/StareContactMixin mixin/StareEndermanMixin mixin/StareShulkerMixin", "StareCheck"),
    "lightning": java("CosmeticLightning", "LightningCheck"),
    "clock": java("NightClock mixin/ServerClockMixin"),
    "away": java("AwayLogin AwayInventory SafeFooting ChestView", "AwayCheck"),
    "visitors": java("RoamingVisitor VisitorRoute VisualGear mixin/VisitorAttackMixin Visitors TabJoin ScriptedVisitor VisitorChat SharedChat VisitorChain Text", "ChatCheck ChainCheck") + [
        "src/main/resources/night-signals-chat.json", "src/main/resources/night-signals-ru.json"],
    "profiles": java("Profiles ProfileStore PlayerMemory", "PlayerMemoryCheck"),
    "bed-sign": java("BedSign SignHistory SignMessage RespawnBed mixin/SignTextMixin", "BedSignCheck"),
    "hauntings": java("PrivateBlocks ChestLid HauntedDoor DoorUnload DoorAccess mixin/LevelChunkMixin", "HauntingCheck"),
    "stuck-door": java("StuckDoor DoorTarget mixin/DoorBlockMixin mixin/DoorTargetMixin mixin/CombatAccessor "
                       "mixin/InteractionAccessor", "StuckDoorCheck"),
    "edits": java(tests="EditCheck"),
    "scans": java("ScanBudget BlockSearch TerrainJob LoadedTerrain"),
    "hazards": java("BedrockPlatform DungeonEntry DungeonSite DungeonTemplate ManualTravel TravelSafety Placement mixin/StructureTemplateAccessor"),
    "backrooms": java("Backrooms BackroomsGenerator BackroomsLevel BackroomsReturns BackroomsRecovery LobbyLayout VanillaBackrooms BackroomsSurvival "
                      "Overstay ShadowPursuit Forgotten RoomLights MazeClock LobbyRoutes BackroomsVisit VisitStorage BedRoom BackroomsArchive LobbyDecor LobbyFragments mixin/PlayerPlacementMixin "
                      "mixin/BackroomsBlockMixin mixin/BackroomsServerAccess mixin/BedUseMixin mixin/SpawnCommandMixin",
                      "MazeCheck BackroomsCheck") + ["docs/backrooms.md"],
    "worldgen": java("mixin/ServerPacksSourceMixin") + [
        "src/main/resources/night-signals/data/serversidehorror/structure/rejoin_dungeon.nbt", "tools/structures.py"],
    "events": java("EventPacing GraceQueue PlayerEvents ModSavedData Rolls SavedDataHorror EventRuntime EventConflicts EventNotices EventOutcome EventRun "
                   "EventPolicy NaturalEvents SessionPart SessionKey PlayerAction", "RuntimeCheck GraceQueueCheck"),
    "catalog": java("EventCatalog EventId EventCause"),
    "platform": java("GeyserPlayers"),
    "hooks": java("Constants ServersideHorror mixin/ServerPlayerMixin mixin/MinecraftServerMixin "
                  "mixin/PlayerListMixin mixin/ServerLevelMixin") + ["src/main/resources/serversidehorror.mixins.json"],
    "commands": java("AdminFeedback ManualCommands EventCommands BackroomsCommands mixin/CommandsMixin mixin/CommandFeedbackMixin"),
    "config": java("Settings ConfigFile ConfigReader ConfigLists Tuning WatcherOptions",
                   "ConfigCheck ConfigExamples ConfigReference") + [
        "examples/serversidehorror.json", "examples/manual-only/serversidehorror.json",
        "examples/serversidehorror.schema.json", "docs/settings.md", "docs/events.md", "tools/test_config.py"],
    "tests": java(tests="EventCheck ModuleCheck IsolationCheck TuningCheck SettingsCheck LoadCheck SaveCheck RemovalCheck PerformanceCheck TestEvents "
                        "TestSettings") + ["src/test/java/smoke/Check.java", "src/test/java/smoke/VanillaReopen.java",
                                           "src/test/java/smoke/SavedWorld.java",
                                           "src/test/java/smoke/mixin/Launch.java",
                                           "src/test/java/org/geysermc/geyser/api/GeyserApi.java",
                                           "src/test/resources/fabric.mod.json", "src/test/resources/night-tests.mixins.json"],
    "release-tools": ["tools/check_release.py", "tools/test_release.py"],
    "boundaries": ["tools/check_modules.py", "tools/test_modules.py"],
    "docs": ["README.md", "COMMANDS.md", "docs/configuration.md", "docs/event-development.md", "docs/agent-context.md"],
}


def git(*args, cwd=ROOT):
    return subprocess.check_output(["git", *args], cwd=cwd, encoding="utf-8").rstrip("\n")


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def files(args):
    paths = {p for area in args.area for p in AREAS[area]}
    for raw in args.file:
        p = PurePosixPath(raw.replace("\\", "/"))
        require(p.parts and not p.is_absolute() and ".." not in p.parts and
                p.parts[0].lower() not in (".git", "build") and not any(c in raw for c in ":*?[]"),
                f"Use a repository-relative filename: {raw}")
        require(not (ROOT / p).is_dir(), f"Claim individual files inside {p}")
        paths.add(p.as_posix())
    require(paths, "Specify --area or --file. Run 'areas' for the available groups.")
    return sorted(paths)


def check_branch(task):
    where = Path(task["path"])
    require(git("branch", "--show-current", cwd=where) == task["branch"],
            f"Check the branch in {where} before continuing.")
    return where


def run(args, db, common):
    db.execute("CREATE TABLE IF NOT EXISTS jobs (name TEXT PRIMARY KEY, data TEXT NOT NULL)")
    db.execute("BEGIN IMMEDIATE")
    jobs = {name: json.loads(data) for name, data in db.execute("SELECT name,data FROM jobs ORDER BY name")}
    if args.action == "list":
        print(json.dumps(jobs, indent=2))
        return

    name = args.name
    require(re.fullmatch("[a-z][a-z0-9-]{0,31}", name), "Use a short lowercase task name starting with a letter.")
    task = jobs.get(name)
    if args.action == "start":
        require(not task, f"{name} is already assigned. See 'list'.")
        base = git("rev-parse", "--verify", "--end-of-options", args.base + "^{commit}")
        folder = common.parent.parent / ".ns-work" / name
        require(not folder.exists(), f"Existing path {folder}. Use a new name.")
        task = dict(branch="agent/" + name, path=str(folder), base=base, goal=args.goal, files=[])
    else:
        require(task, f"Unknown task {name}")
        folder = check_branch(task)

    if args.action in ("start", "extend"):
        claimed = sorted(set(task["files"]) | set(files(args)))
        owners = {p.casefold(): n for n, job in jobs.items() if name != n for p in job["files"]}
        for p in claimed:
            owner = owners.get(p.casefold())
            require(not owner, f"{p} is assigned to {owner}. Split the task or coordinate a handoff.")
        task.update(files=claimed, state="working")
        task.pop("handoff", None)
        if args.action == "start":
            git("worktree", "add", "-b", task["branch"], str(folder), task["base"])
    else:
        require(not git("status", "--porcelain", "--untracked-files=all", cwd=folder),
                f"Uncommitted changes in {folder}. Preserve them before proceeding.")
        head = git("rev-parse", "HEAD", cwd=folder)
        if args.action == "finish":
            require(head == task["base"] or git("merge-base", head, "refs/heads/main") == head,
                    "The worker commit is not in local main. Review and merge the branch before releasing its files.")
            db.execute("DELETE FROM jobs WHERE name=?", (name,))
            print(f"Released assignments for {name}. Kept {folder} and {task['branch']}.")
            return
        require(head != task["base"] and git("merge-base", head, task["base"]) == task["base"],
                "Hand off commits based on the assigned revision.")
        diff = git("diff", "--name-only", "--no-renames", "-z", task["base"], head)
        changed = sorted(filter(None, diff.split("\0")))
        extra = set(changed).difference(task["files"])
        require(not extra, f"Changes outside assignment: {sorted(extra)}")
        require(changed, "No changes to hand off.")
        task.update(state="ready", handoff=dict(commit=head, changed=changed, note=args.note))
    db.execute("INSERT OR REPLACE INTO jobs VALUES (?,?)", (name, json.dumps(task)))
    print(json.dumps(task, indent=2))


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    actions = cli.add_subparsers(dest="action", required=True)
    actions.add_parser("areas", help="show file groups")
    actions.add_parser("list", help="show local assignments and handoffs")
    for cmd in ("start", "extend", "ready", "finish"):
        sub = actions.add_parser(cmd)
        sub.add_argument("name")
        if cmd in ("start", "extend"):
            sub.add_argument("--area", choices=AREAS, action="append", default=[])
            sub.add_argument("--file", action="append", default=[])
        if cmd == "start":
            sub.add_argument("--goal", required=True)
            sub.add_argument("--base", default="refs/heads/main")
        if cmd == "ready":
            sub.add_argument("--note", required=True, help="outcome, tests, integration needs and remaining risks")
    args = cli.parse_args()
    if args.action == "areas":
        print(json.dumps(AREAS, indent=2))
        return
    common = Path(git("rev-parse", "--path-format=absolute", "--git-common-dir"))
    # Serialize only assignment changes, never builds or editing. SQLite rolls
    # back a failed claim even if two agents requested the same files at once.
    with sqlite3.connect(common / "night-signals-agents.sqlite", timeout=30) as db:
        run(args, db, common)


if __name__ == "__main__":
    try:
        main()
    except (OSError, sqlite3.Error, subprocess.CalledProcessError) as exc:
        sys.exit(str(exc))
