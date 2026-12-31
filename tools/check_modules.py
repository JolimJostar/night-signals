"""Enforce gameplay boundaries against the actual release classes, including lambdas and nested types."""
from pathlib import Path
import re
import subprocess
import sys
from zipfile import ZipFile

PACKAGE = "com.mars.serversidehorror."
PREFIX = PACKAGE.replace(".", "/")

# One implementation may serve several separately registered variants with their own rule and state.
# The left side lists the only concrete event IDs each implementation may read.
MODULES = {
    "STEPS": "Footsteps",
    "SPRINT": "SprintSteps",
    "MIMIC_DEATH": "MimicDeath",
    "STAGED_ATTACK": "StagedAttack AttackWave",
    "ARCHER": "Archer",
    "MIMIC": "MimicSteps",
    "MINING": "PhantomMining MiningTunnel",
    "STARE": "MobStare",
    "LIGHTNING": "CosmeticLightning",
    "JUMPSCARE": "Jumpscares ScareMask",
    "KNOCKING": "Knocking KnockSites",
    "SPLASH": "WaterSplash",
    "LOGIN_CAVE LOGIN_SHIFT LOGIN_SHUFFLE LOGIN_CHEST": "AwayLogin AwayInventory",
    "TAB_JOIN": "TabJoin",
    "VOID_LOOP WRONG_DIMENSION OTHER_YOU LAST_MESSAGE": "VisitorChain",
    "VISITOR": "ScriptedVisitor",
    "BED_SIGN": "BedSign SignHistory",
    "CHEST": "ChestLid",
    "STUCK_DOOR": "StuckDoor DoorTarget",
    "DOOR_REOPEN": "HauntedDoor",
    "DOOR_UNLOAD": "DoorUnload",
    "DUNGEON": "DungeonEntry DungeonSite DungeonTemplate",
    "BEDROCK": "BedrockPlatform",
    "LONG_NIGHT": "NightClock",
    "BACKROOMS": "Backrooms BackroomsLevel BackroomsGenerator BackroomsReturns BackroomsRecovery LobbyLayout LobbyRoutes VanillaBackrooms BackroomsSurvival BackroomsVisit VisitStorage BedRoom BackroomsArchive LobbyDecor LobbyFragments",
    "OVERSTAY": "Overstay ShadowPursuit Forgotten RoomLights",
    "PASSING WATCHER STARER RANDOM_STARER COPY": (
        "WatcherSession Apparitions Watcher WatcherSearch WatcherPlacement WatcherAppearance WatcherDoors WatcherEscape WatcherPath WatcherReveal WatcherTerrain"
    ),
}
OWNERS = {name: ids for ids, names in MODULES.items() for name in names.split()}
REGISTERED = {key for ids in MODULES for key in ids.split()}
SHARED = set(("MazeClock MimicScene MimicDrops MimicReturn MimicRun Encounter Horde HordeRoster AttackArrow AttackLookout BlockSearch LoadedTerrain Rolls Constants DoorAccess ManualTravel TravelSafety Placement PrivateBlocks PrivateSound Profiles ProfileStore SignMessage RespawnBed "
              "RoamingVisitor VisitorRoute VisualGear SafeFooting ChestView GeyserPlayers ModSavedData SavedDataHorror PlayerMemory ScanBudget StepAudio TerrainJob Visitors VisitorChat SharedChat Text SessionKey SessionPart").split())
CONFIG = set(("ConfigFile ConfigLists ConfigReader EventId EventCause Settings Tuning WatcherOptions").split())
CONTRACT = {"EventRun", "EventOutcome", "EventPolicy", "PlayerEvents"}
RUNNER = {"EventRuntime", "EventConflicts", "EventNotices", "EventPacing", "GraceQueue", "PlayerAction", "EventCommands"}
ADAPTERS = {"ServersideHorror", "AdminFeedback", "ManualCommands", "BackroomsCommands", "EventCatalog", "NaturalEvents",
            "mixin.BackroomsBlockMixin", "mixin.BedUseMixin", "mixin.PlayerPlacementMixin", "mixin.ServerClockMixin",
            "mixin.SpawnCommandMixin"}
ACCESSORS = {"mixin.StructureTemplateAccessor", "mixin.BackroomsServerAccess", "mixin.PlayerSaveAccessor", "mixin.CombatAccessor", "mixin.InteractionAccessor", "mixin.PlayerAccessor",
             "mixin.BlockDisplayAccessor", "mixin.DisplayAccessor", "mixin.TextDisplayAccessor"}


def group(name):
    if name in OWNERS:
        return "module"
    if name in ACCESSORS or name in SHARED:
        return "shared"
    if name in CONFIG:
        return "config"
    if name in CONTRACT:
        return "contract"
    if name in RUNNER:
        return "runner"
    if name in ADAPTERS or name.startswith("mixin."):
        return "adapter"
    raise ValueError(f"Unclassified production class {name}. Assign an owner in tools/check_modules.py")


def outer(name):
    return name.partition("$")[0]


def violation(source, target):
    """Inputs are package-relative binary names, e.g. Mining$Task."""
    source, target = outer(source), outer(target)
    origin, destination = group(source), group(target)
    if source == target:
        return False
    if target == "PlayerAction" and source not in {"EventRuntime", "EventCatalog"}:
        return True
    if destination == "module":
        return origin != "adapter" and (origin != "module" or OWNERS[source] != OWNERS[target])
    if origin in {"module", "shared"} and destination in {"runner", "adapter"}:
        return True
    if origin == "config" and destination != "config":
        return True
    return False


def foreign_id(source, key):
    name = outer(source)
    return key not in OWNERS.get(name, "").split()


def command(*args):
    return subprocess.check_output(args, encoding="utf-8", errors="replace")


def check(jar, *, require_all=True):
    with ZipFile(jar) as archive:
        classes = [name[:-6].replace("/", ".") for name in archive.namelist() if name.endswith(".class")]
    errors = set()
    if require_all:
        expected = set(OWNERS) | CONFIG | SHARED | CONTRACT | RUNNER | ADAPTERS | ACCESSORS
        found = {outer(name[len(PACKAGE):]) for name in classes if name.startswith(PACKAGE)}
        if missing := expected - found:
            errors.add(f"Missing release classes or stale ownership rules: {sorted(missing)}")
    guarded = []
    for name in classes:
        if not name.startswith(PACKAGE):
            errors.add(f"Unexpected class in server JAR: {name}")
            continue
        if group(outer(name[len(PACKAGE):])) in {"module", "shared"}:
            guarded.append(name)
    edges = 0
    for line in command("jdeps", "-q", "-verbose:class", "-filter:none", jar).splitlines():
        fields = line.split()
        if len(fields) < 3 or fields[1] != "->" or not fields[0].startswith(PACKAGE):
            continue
        source, target = fields[0][len(PACKAGE):], fields[2]
        if target.startswith(("net.minecraft.client.", "net.fabricmc.fabric.api.", "smoke.", "org.geysermc.")):
            errors.add(f"Required client, optional API or test class: {source} -> {target}")
        if not target.startswith(PACKAGE):
            continue
        target = target[len(PACKAGE):]
        edges += 1
        if violation(source, target):
            errors.add(f"Forbidden dependency: {source} -> {target}")
    # jdeps detects type dependencies. Also catch a module borrowing another rule through EventId.
    owners = set()
    registered = set()
    source = None
    header = re.compile(r"^(?:\w+ )*(?:class|interface) " + re.escape(PACKAGE) + r"([\w.$]+)")
    # Check constant pool entries so Java method references cannot bypass a bytecode instruction check.
    ref = re.compile(r"= Fieldref\s+.*// " + PREFIX + r"EventId\.([A-Z0-9_]+):")
    lookup = re.compile(r"= Methodref\s+.*// " + PREFIX + r"EventId\.(valueOf|values):")
    declaration = re.compile(r"public static final " + re.escape(PACKAGE) + r"EventId (\w+);")
    for line in command("javap", "-p", "-v", "-cp", jar, PACKAGE + "EventId", *guarded).splitlines():
        if match := header.match(line):
            source = match[1]
            if source != "EventId":
                owners.add(PACKAGE + source)
        if source == "EventId":
            if match := declaration.search(line):
                registered.add(match[1])
            continue
        if match := ref.search(line):
            if source is None or foreign_id(source, match[1]):
                errors.add(f"Foreign event setting: {source} -> {match[1]}")
        if match := lookup.search(line):
            # javac compiles switches into synthetic mapping classes that call values().
            if match[1] == "values" and source and re.search(r"\$\d+$", source):
                continue
            errors.add(f"Dynamic event lookup in {source} via {match[1]}")
    if unassigned := registered - REGISTERED:
        errors.add(f"Assign implementation owners for {sorted(unassigned)}")
    if stale := REGISTERED - registered:
        errors.add(f"Unknown IDs in module ownership table: {sorted(stale)}")
    if missing := set(guarded) - owners:
        errors.add(f"Could not inspect {sorted(missing)}")
    if not edges or not guarded:
        errors.add("No project dependency data. Check the JAR and JDK.")
    if errors:
        raise SystemExit("\n".join(sorted(errors)))
    print(f"MODULE PASS {len(registered)} IDs, {len(classes)} classes, {edges} internal edges, {len(owners)} guarded classes", flush=True)


if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
    import build
    check(Path(sys.argv[1]) if len(sys.argv) > 1 else build.DIST)
