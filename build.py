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
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "build"
DIST = OUT / "libs" / "night-signals-26.3-0.5.21.jar"
SERVER_URL = "https://piston-data.mojang.com/v1/objects/33680f5f2ac32864d6d7cf5e56a705fdb3e05f4c/server.jar"
SERVER_SHA = "d052f14d7a173734fba553711e5b570162e2f2a313267ee31a21b975a679be64"


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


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
            from zipfile import ZipInfo
            z.writestr(ZipInfo(name), path.read_bytes(), compress_type=ZIP_DEFLATED)


def profiles():
    examples = ROOT / "examples"
    return {
        "legacy-default": (examples / "legacy/serversidehorror.json").read_bytes(),
        "legacy-upgrade": (examples / "legacy/serversidehorror.json").read_bytes(),
        "legacy-manual": (examples / "legacy/manual-only.json").read_bytes(),
        "legacy-partial": (b'{"grace_period":-1,"fake_steps_enable":false,'
                           b'"mimic_steps_enable":true,"mimic_steps_chance":1}'),
        "v2-manual": (examples / "manual-only/serversidehorror.json").read_bytes(),
        "v2-filtered": (b'{"schemaVersion":2,"graceDays":-1,"naturalDimensions":{"include":["minecraft:overworld"]},'
                        b'"events":{"mimic":{"oneIn":1}}}'),
        "disabled": b'{"schemaVersion":2,"enabled":false}',
        "invalid": b'{"schemaVersion":2,"enabled":',
        "missing": b'{"schemaVersion":2}',
        "mismatch": b'{"schemaVersion":2}',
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
    path = config / "serversidehorror.json"
    if content is not None:
        path.write_bytes(content)
    if profile == "mismatch":
        # A leftover data-only JAR from older installs must be ignored.
        (config / "Vanilla-Backrooms-0.1.2+1.21.11.jar").write_bytes(b"wrong artifact")
    shutil.copy2(smoke, mods)
    label = (("api-" if api else "") + profile) if profile else ("api" if api else "loader")
    mod = mods / "night-signals.jar"
    if profile == "legacy-upgrade":
        old = ROOT / "releases/night-signals-26.3-0.4.53.jar"
        if digest(old) != "ad4c3bca722426c58b6ad3c525741d0ee593cd93c7d0cb33fbbce72b764bc864":
            raise SystemExit("Unexpected upgrade fixture. Check the archived JAR for 0.4.53.")
        shutil.copy2(old, mod)
        seeded = boot(files, game, label + "-seed", "legacy-seed")
        if "NIGHTCHECK OK saved 0.4.53 data" not in seeded or path.read_bytes() != content:
            raise SystemExit("The old server did not seed the expected save with its original config.")
    shutil.copy2(DIST, mod)
    text = boot(files, game, label, profile)
    log = OUT / ("test-" + label + ".log")
    if profile and f"NIGHTCHECK OK config startup {profile}" not in text:
        raise SystemExit(f"Startup profile did not execute, see {log}")
    if content is not None and path.read_bytes() != content:
        raise SystemExit(f"GameTest rewrote the {profile} config")
    if content is None:
        # Resolve the public example before comparing the full first-run file, including compatibility keys.
        from tools import test_config
        expected = temp / "resolved-example.json"
        test_config.run(["--export", ROOT / "examples/serversidehorror.json", expected], files)
        if path.read_text(encoding="utf-8") != expected.read_text(encoding="utf-8"):
            raise SystemExit("Generated server config differs from the checked-in example")


def boot(files, game, label, profile):
    log = OUT / ("test-" + label + ".log")
    with log.open("wb") as stream:
        result = subprocess.run(["java", "-Djava.awt.headless=true", "--enable-native-access=ALL-UNNAMED",
                                 "-XX:ActiveProcessorCount=5", "-Xmx2G", "-DnightsignalsTest=true",
                                 "-DnightsignalsTest.profile=" + profile, "-cp", cp(files), "net.fabricmc.loader.impl.launch.knot.KnotServer",
                                 "--initSettings", "nogui"], cwd=game, stdout=stream, stderr=subprocess.STDOUT, timeout=120)
    text = log.read_text(encoding="utf-8", errors="replace")
    if (result.returncode or "NIGHTCHECK PASS" not in text or "All 1 required tests passed" not in text
            or "Error loading saved data: SavedDataType[serversidehorror:" in text):
        errors = [line for line in text.splitlines() if any(marker in line for marker in
                  ("AssertionError", "Exception:", "Caused by:", "NIGHTCHECK FAIL", "com.mars.serversidehorror."))]
        if errors:
            print("\n".join(errors[-12:]), file=sys.stderr)
        raise SystemExit(f"GameTest failed, see {log}")
    print("GameTest passed", log, flush=True)
    return text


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
