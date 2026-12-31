"""Verify the local Night Signals archive against the tested build. Never modify Git or install a JAR."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import sys
from zipfile import BadZipFile, ZipFile

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
import build


def require(ok, message):
    if not ok:
        raise ValueError(message)


def check_archive(folder):
    entries = {}
    for n, line in enumerate((folder / "SHA256SUMS").read_text(encoding="utf8").splitlines(), 1):
        match = re.fullmatch(r"([a-f0-9]{64})  (night-signals-[a-z0-9.+-]+\.jar)", line)
        require(match, f"Malformed checksum line {n}")
        digest, name = match.groups()
        require(name not in entries, f"Duplicate checksum for {name}")
        entries[name] = digest
    files = {path.name for path in folder.glob("*.jar")}
    require(files and files == entries.keys(), f"Unmatched JARs or checksums: {sorted(files ^ entries.keys())}")
    for name, digest in entries.items():
        require(build.digest(folder / name) == digest, f"Wrong checksum for {name}")
    return entries


def check_current(root, built):
    archive = root / "releases"
    resource = root / "src/main/resources/fabric.mod.json"
    metadata = json.loads(resource.read_bytes())
    version, _, game = metadata["version"].partition("+")
    require(game and game == metadata["depends"]["minecraft"], "Version and Minecraft metadata disagree")
    require(metadata["id"] == "serversidehorror" and metadata["name"] == "Night Signals", "Unexpected mod identity")
    require(built.name == f"night-signals-{game}-{version}.jar", "Build filename disagrees with fabric.mod.json")
    jar = archive / built.name
    require(jar.read_bytes() == built.read_bytes(), "Archived JAR differs from build output")
    with ZipFile(jar) as release:
        names = release.namelist()
        require(len(names) == len(set(names)), "Duplicate file in release")
        require(release.testzip() is None, "Corrupt JAR entry")
        resources = {p.relative_to(resource.parent).as_posix(): p
                     for p in resource.parent.rglob("*") if p.is_file()}
        resources["LICENSE.txt"] = root / "LICENSE.txt"
        packaged = {name for name in names if not name.endswith(".class")}
        require(packaged == resources.keys(), f"Unmatched resources: {sorted(packaged ^ resources.keys())}")
        for name, source in resources.items():
            require(release.read(name) == source.read_bytes(), f"Packaged {name} differs from source")
        require("com/mars/serversidehorror/ServersideHorror.class" in names, "Missing server entry point")
        tests = root / "src/test/java"
        test_types = {p.relative_to(tests).as_posix()[:-5] for p in tests.rglob("*.java")}
        for name in names:
            class_name = name.removesuffix(".class").partition("$")[0]
            require(class_name not in test_types and not name.startswith(("smoke/", "org/geysermc/", "night-tests.", "src/test/"))
                    and not name.endswith((".log", ".java")), f"Unexpected test or work file {name}")
    tag = "v" + version
    release_notes = (archive / "README.md").read_text(encoding="utf8")
    require(any(tag in line and f"({built.name})" in line for line in release_notes.splitlines()), "Missing release row")
    for doc in ("README.md", "COMMANDS.md"):
        require(f"(releases/{built.name})" in (root / doc).read_text(encoding="utf8"), f"Stale link in {doc}")
    return tag


def check_tag(root, built, tag):
    def git(*args):
        return subprocess.check_output(["git", "-C", root, *args])

    ref = f"refs/tags/{tag}"
    require(git("rev-parse", ref + "^{commit}") == git("rev-parse", "HEAD"), f"{tag} is not on HEAD")
    for path in ("releases/" + built.name, "releases/SHA256SUMS", "src/main/resources/fabric.mod.json"):
        require(git("cat-file", "blob", ref + ":" + path) == (root / path).read_bytes(), f"Tagged {path} differs")
    # Preserve unrelated working notes. Only production inputs affect the reproducible JAR.
    require(not git("diff", "--name-only", "HEAD", "--", "src/main", "LICENSE.txt", "build.py")
            and not git("ls-files", "--others", "--exclude-standard", "--", "src/main"),
            "Uncommitted production inputs")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tagged", action="store_true", help="Also verify the current version tag and its committed files")
    args = parser.parse_args()
    entries = check_archive(ROOT / "releases")
    tag = check_current(ROOT, build.DIST)
    if args.tagged:
        check_tag(ROOT, build.DIST, tag)
    print(f"RELEASE PASS {len(entries)} JAR hashes, build and metadata match, "
          f"{tag}{' at HEAD' if args.tagged else ''}, {entries[build.DIST.name]}")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, BadZipFile, subprocess.CalledProcessError) as error:
        raise SystemExit(str(error)) from error
