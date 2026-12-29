"""Build Night Signals against the official, named 26.3 dedicated server with JDK 25."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from urllib.request import urlopen
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "build"
DIST = OUT / "libs" / "night-signals-26.3-0.4.53.jar"
SERVER_URL = "https://piston-data.mojang.com/v1/objects/33680f5f2ac32864d6d7cf5e56a705fdb3e05f4c/server.jar"
SERVER_SHA = "d052f14d7a173734fba553711e5b570162e2f2a313267ee31a21b975a679be64"


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def download(path, url, sha):
    if path.is_file() and digest(path) == sha:
        return path
    path.parent.mkdir(exist_ok=True, parents=True)
    print("Downloading", path.name, flush=True)
    part = path.with_suffix(".part")
    with urlopen(url, timeout=200) as stream, part.open("wb") as output:
        shutil.copyfileobj(stream, output)
    if digest(part) != sha:
        raise ValueError(f"Checksum mismatch for {url}")
    part.replace(path)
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
        extras = Path(z.extract("META-INF/jars/mixinextras-fabric-0.5.5.jar", OUT))
    with ZipFile(download(OUT / "server.jar", SERVER_URL, SERVER_SHA)) as z:
        for name in sorted(z.namelist()):
            if name.endswith(".jar") and name.startswith(("META-INF/versions/", "META-INF/libraries/")):
                files.append(Path(z.extract(name, OUT)))
    return files, extras


def cp(paths):
    return os.pathsep.join(map(str, paths))


def compile_jar(part, dependencies, classes, dest):
    src = ROOT / "src" / part
    sources = sorted((src / "java").rglob("*.java"))
    subprocess.run(["javac", "--release", "25", "-proc:none", "-encoding", "UTF-8",
                    "-cp", cp(dependencies), "-d", classes, *sources], check=True)
    entries = {p.relative_to(folder).as_posix():p for folder in [classes, src / "resources"]
               for p in folder.rglob("*") if p.is_file()}
    entries["LICENSE.txt"] = ROOT / "LICENSE.txt"
    dest.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(dest, "w", ZIP_DEFLATED) as z:
        for name, path in sorted(entries.items()):
            from zipfile import ZipInfo
            z.writestr(ZipInfo(name), path.read_bytes(), compress_type=ZIP_DEFLATED)


def test(files, temp, api):
    game = temp / "game"
    mods = game / "mods"
    mods.mkdir(parents=True)
    shutil.copy2(DIST, mods)
    if api:
        shutil.copy2(api, mods)
    (game / "server.properties").write_text("level-name=temporary\n", encoding="utf-8")
    from tools.vanilla_backrooms import dependency
    source = dependency(OUT / "dependencies")
    (game / "config").mkdir()
    shutil.copy2(source, game / "config")
    compile_jar("test", [*files, DIST], temp / "test", mods / "smoke.jar")
    log = OUT / ("test-api.log" if api else "test-loader.log")
    with log.open("wb") as stream:
        result = subprocess.run(["java", "-Djava.awt.headless=true", "--enable-native-access=ALL-UNNAMED",
                                 "-XX:ActiveProcessorCount=5", "-Xmx2G", "-DnightsignalsTest=true",
                                 "-cp", cp(files), "net.fabricmc.loader.impl.launch.knot.KnotServer",
                                 "--initSettings", "nogui"], cwd=game, stdout=stream, stderr=subprocess.STDOUT, timeout=120)
    text = log.read_text(encoding="utf-8", errors="replace")
    if result.returncode or "NIGHTCHECK PASS" not in text or "All 1 required tests passed" not in text:
        raise SystemExit(f"GameTest failed, see {log}")
    print("GameTest passed", log, flush=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--test", action="store_true", help="Run the server tests with Fabric Loader alone")
    parser.add_argument("--fabric-api", type=Path, help="Also run server tests with this Fabric API JAR")
    args = parser.parse_args()
    DIST.parent.mkdir(exist_ok=True, parents=True)
    files, extras = dependencies()
    with tempfile.TemporaryDirectory(dir=OUT) as folder:
        temp = Path(folder)
        compile_jar("main", [*files, extras], temp / "main", DIST)
        print(DIST, digest(DIST), flush=True)
        if args.test:
            test(files, temp / "standalone", None)
        if args.fabric_api:
            test(files, temp / "api", args.fabric_api)


if __name__ == "__main__":
    main()
