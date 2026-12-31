"""Build Night Signals against the official, named 26.3 dedicated server with JDK 25."""
import argparse
from contextlib import contextmanager
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
from urllib.request import urlopen
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "build"
DIST = OUT / "libs" / "night-signals-26.3-0.5.68.jar"
SERVER_URL = "https://piston-data.mojang.com/v1/objects/33680f5f2ac32864d6d7cf5e56a705fdb3e05f4c/server.jar"
SERVER_SHA = "d052f14d7a173734fba553711e5b570162e2f2a313267ee31a21b975a679be64"


def digest(path):
    result = hashlib.sha256()
    with path.open("rb") as stream:
        while chunk := stream.read(1024 * 1024):
            result.update(chunk)
    return result.hexdigest()


@contextmanager
def staged(path):
    """Publish only complete files. Another server may still be reading the cached JAR."""
    path.parent.mkdir(exist_ok=True, parents=True)
    with tempfile.TemporaryDirectory(dir=path.parent) as folder:
        part = Path(folder) / path.name
        yield part
        # Windows can lock a loaded JAR. Concurrent writers of identical bytes may reuse it.
        if not path.is_file() or digest(path) != digest(part):
            part.replace(path)


def download(path, url, sha):
    if path.is_file() and digest(path) == sha:
        return path
    print("Downloading", path.name, flush=True)
    with staged(path) as part:
        with urlopen(url, timeout=200) as stream, part.open("wb") as output:
            shutil.copyfileobj(stream, output)
        if digest(part) != sha:
            raise ValueError(f"Checksum mismatch for {url}")
    return path


def embedded(archive, name, directory, sha=None):
    """Reuse the pinned server bundle's libraries without extracting over a live JVM."""
    path = directory / name
    if not path.resolve().is_relative_to(directory.resolve()):
        raise ValueError(f"Invalid nested library path {name}")
    if sha is None:  # Loader has one small nested JAR and no per-file manifest.
        sha = hashlib.sha256(archive.read(name)).hexdigest()
    if path.is_file() and digest(path) == sha:
        return path
    with staged(path) as part:
        with archive.open(name) as source, part.open("wb") as output:
            shutil.copyfileobj(source, output)
        if digest(part) != sha:
            raise ValueError(f"Checksum mismatch for {name}")
    return path


def dependencies():
    prism = Path(os.environ.get("APPDATA", str(Path.home()))) / "PrismLauncher/libraries"
    files = []
    for line in (ROOT / "tools/fabric-deps.sha256").read_text().splitlines():
        sha, rel = line.split()
        local = prism / rel
        if local.is_file() and digest(local) == sha:
            files.append(local)
        else:
            base = "https://repo.maven.apache.org/maven2/" if rel.startswith("org/") else "https://maven.fabricmc.net/"
            files.append(download(OUT / "fabric" / rel, base + rel, sha))
    loader = next(p for p in files if p.name.startswith("fabric-loader-"))
    with ZipFile(loader) as z:
        extras = embedded(z, "META-INF/jars/mixinextras-fabric-0.5.5.jar", OUT)
    with ZipFile(download(OUT / "server.jar", SERVER_URL, SERVER_SHA)) as z:
        nested = {}
        for folder in ("libraries", "versions"):
            for row in z.read(f"META-INF/{folder}.list").decode("utf-8").splitlines():
                sha, _, rel = row.split("\t")
                nested[f"META-INF/{folder}/{rel}"] = sha
        files.extend(embedded(z, name, OUT, sha) for name, sha in sorted(nested.items()))
    return files, extras


def cp(paths):
    return os.pathsep.join(map(str, paths))


def compile_jar(part, dependencies, classes, dest):
    src = ROOT / "src" / part
    sources = sorted((src / "java").rglob("*.java"))
    subprocess.run(["javac", "--release", "25", "-proc:none", "-encoding", "UTF-8",
                    "-Xlint:all,-classfile,-processing,-path",
                    "-cp", cp(dependencies), "-d", classes, *sources], check=True)
    entries = {p.relative_to(folder).as_posix():p for folder in [classes, src / "resources"]
               for p in folder.rglob("*") if p.is_file()}
    entries["LICENSE.txt"] = ROOT / "LICENSE.txt"
    with staged(dest) as part_path, ZipFile(part_path, "w", ZIP_DEFLATED) as z:
        for name, path in sorted(entries.items()):
            z.writestr(ZipInfo(name), path.read_bytes(), compress_type=ZIP_DEFLATED)


def profiles():
    examples = ROOT / "examples"
    return {
        "save": (examples / "serversidehorror.json").read_bytes(),
        "removal": b'{"schemaVersion":2,"events":{"long_night":{"tuning":{"releaseOneIn":0}}}}',
        "unsupported": b'{"fake_steps_enable":false}',
        "v2-manual": (examples / "manual-only/serversidehorror.json").read_bytes(),
        "v2-filtered": (b'{"schemaVersion":2,"graceDays":-1,"naturalDimensions":{"include":["minecraft:overworld"]},'
                        b'"events":{"mimic":{"oneIn":1}}}'),
        "disabled": b'{"schemaVersion":2,"enabled":false}',
        "invalid": b'{"schemaVersion":2,"enabled":',
        "mismatch": b'{"schemaVersion":2}',
        "missing": b'{"schemaVersion":2}',
        "limited": b'{"schemaVersion":2,"events":{"backrooms":{"tuning":{"levels":[2]}}}}',
    }


def test(files, temp, smoke, api=None, profile="", content=None):
    game = temp / "game"
    mods = game / "mods"
    mods.mkdir(parents=True)
    if api:
        shutil.copy2(api, mods)
    (game / "server.properties").write_text("level-name=temporary\n", encoding="utf-8")
    config = game / "config"
    config.mkdir()
    from tools.vanilla_backrooms import dependency, NAME
    if profile == "mismatch":
        (config / NAME).write_bytes(b"wrong archive")
    elif profile != "missing":
        shutil.copy2(dependency(OUT / "dependencies"), config)
    path = config / "serversidehorror.json"
    if content is not None:
        path.write_bytes(content)
    shutil.copy2(smoke, mods)
    label = (("api-" if api else "") + profile) if profile else ("api" if api else "loader")
    mod = mods / "night-signals.jar"
    shutil.copy2(DIST, mod)
    boot(files, game, label, profile)
    if content is not None and path.read_bytes() != content:
        raise SystemExit(f"GameTest rewrote the {profile} config")
    if content is None:
        expected = ROOT / "examples/serversidehorror.json"
        if path.read_text(encoding="utf-8") != expected.read_text(encoding="utf-8"):
            raise SystemExit("Generated server config differs from the checked-in example")
    if profile == "removal":
        test_removal(files, game, smoke, mod, path, label)


def fingerprints(folder, pattern):
    return {path.relative_to(folder): digest(path) for path in folder.glob(pattern) if path.is_file()}


def test_removal(files, game, smoke, mod, config, label):
    # GameTestMain deletes its universe. Reopen copies of the same on-disk snapshot instead.
    universe, = game.glob("test-*/gametestworld")
    saved = fingerprints(universe, "**/serversidehorror/*.dat")
    expected = {"backrooms_archive", "backrooms_returns", "player_memory", "saved_data_horror",
                "sign_history", "watcher_skins"}
    missing = expected - {path.stem for path in saved}
    if missing:
        raise SystemExit(f"Removal fixture did not persist {sorted(missing)}")
    configs = fingerprints(config.parent, "**/*")
    shutil.copytree(universe, game / "resume" / "gametestworld")
    boot(files, game, label + "-resume", "resume")
    if fingerprints(config.parent, "**/*") != configs:
        raise SystemExit("Restart modified the operator config")

    disabled = game.parent / "disabled"
    shutil.copytree(universe, disabled / "resume" / "gametestworld")
    shutil.copytree(mod.parent, disabled / "mods")
    shutil.copy2(game / "server.properties", disabled)
    (disabled / "config").mkdir()
    (disabled / "config" / config.name).write_bytes(profiles()["disabled"])
    boot(files, disabled, label + "-disabled", "resume-disabled")

    removed = game.parent / "without-night-signals"
    world = removed / "removed" / "gametestworld"
    shutil.copytree(universe, world)
    shutil.copytree(config.parent, removed / "config")
    shutil.copy2(game / "server.properties", removed)
    shutil.copytree(mod.parent, removed / "mods", ignore=shutil.ignore_patterns(mod.name))
    boot(files, removed, label + "-fabric", "removed")
    if fingerprints(removed / "config", "**/*") != configs:
        raise SystemExit("Removal modified the operator config")

    # Only the bundled server, its own libraries and the test driver. No mod loader.
    vanilla = [path for path in files if any(path.is_relative_to(OUT / "META-INF" / folder)
                                             for folder in ("libraries", "versions"))]
    run_server(universe.parent, label + "-vanilla", "Vanilla reopen",
               ["-cp", cp([*vanilla, smoke]), "smoke.VanillaReopen"], ["VANILLA REOPEN PASS"])
    for folder in (world, universe):
        if fingerprints(folder, "**/serversidehorror/*.dat") != saved:
            raise SystemExit(f"Removal modified private saved data in {folder}")
    print("REMOVAL PASS", label, len(saved), "saved records and", len(configs), "config files unchanged", flush=True)


def boot(files, game, label, profile):
    command = ["-DnightsignalsTest=true", "-DnightsignalsTest.profile=" + profile,
               "-cp", cp(files), "net.fabricmc.loader.impl.launch.knot.KnotServer", "--initSettings", "nogui"]
    if profile in ("resume", "resume-disabled"):
        return run_server(game, label, "Modded restart", command, [f"NIGHTCHECK RESUME PASS {profile}"])
    if profile == "removed":
        return run_server(game, label, "Fabric removal", command, ["VANILLA REOPEN PASS"], ["Missing data pack"])
    required = ["NIGHTCHECK PASS", "All 1 required tests passed"]
    if profile:
        required.append(f"NIGHTCHECK OK config startup {profile}")
    if profile in ("invalid", "unsupported"):
        required.extend(["Night Signals events disabled.", "Invalid JSON" if profile == "invalid" else "Missing schemaVersion"])
    run_server(game, label, "GameTest", command, required)


def run_server(game, label, kind, command, required, forbidden=()):
    log = OUT / f"test-{label}.log"
    with log.open("wb") as stream:
        result = subprocess.run(["java", "-Djava.awt.headless=true", "--enable-native-access=ALL-UNNAMED",
                                 "-XX:ActiveProcessorCount=5", "-Xmx2G", *command],
                                cwd=game, stdout=stream, stderr=subprocess.STDOUT, timeout=120)
    text = log.read_text(encoding="utf-8", errors="replace")
    errors = [f"Missing: {marker}" for marker in required if marker not in text]
    failures = (*forbidden, "Error loading saved data: SavedDataType[serversidehorror:",
                "UUID of added entity already exists", "Exception closing the level", "Failed to save player data")
    errors.extend(f"Unexpected: {marker}" for marker in failures if marker in text)
    if result.returncode or errors:
        details = [line for line in text.splitlines() if any(marker in line for marker in
                   ("AssertionError", "Exception:", "Caused by:", "NIGHTCHECK FAIL", "com.mars.serversidehorror."))]
        print(*details[-12:], *errors, sep="\n", file=sys.stderr)
        raise SystemExit(f"{kind} failed, see {log}")
    print(kind, "passed", log, flush=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--test", action="store_true", help="Run the server tests with Fabric Loader alone")
    parser.add_argument("--fabric-api", type=Path, help="Also run server tests with this Fabric API JAR")
    parser.add_argument("--profiles", action="store_true", help="Boot separate worlds for all startup fixtures")
    parser.add_argument("--profile", choices=profiles(), action="append", default=[], help="Boot a named startup fixture")
    args = parser.parse_args()
    DIST.parent.mkdir(exist_ok=True, parents=True)
    files, extras = dependencies()
    with tempfile.TemporaryDirectory(dir=OUT) as folder:
        temp = Path(folder)
        compile_jar("main", [*files, extras], temp / "main", DIST)
        print(DIST, digest(DIST), flush=True)
        fixtures = profiles()
        selected = fixtures if args.profiles else {key: fixtures[key] for key in args.profile}
        if args.test or args.fabric_api or selected:
            from tools import check_modules, test_config
            check_modules.check(DIST)
            test_config.run([], files)
            smoke = temp / "smoke.jar"
            compile_jar("test", [*files, DIST], temp / "test", smoke)
            if args.test:
                test(files, temp / "standalone", smoke)
            if args.fabric_api:
                test(files, temp / "api", smoke, args.fabric_api)
            for profile, content in selected.items():
                test(files, temp / profile, smoke, profile=profile, content=content)
                if args.fabric_api:
                    test(files, temp / ("api-" + profile), smoke, args.fabric_api, profile, content)


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as failed:
        sys.exit(failed.returncode)
