"""Compare legacy keys, scalar defaults, command roots and retired worldgen data with audited binaries.

By default check the imported 1.20.1 release and last flat 26.3 release from the local archive.
Pass a path to check the original Modrinth file ImvtSIzV instead. No binary is executed.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "src/main"
JAVA = SOURCE / "java/com/mars/serversidehorror"
ARCHIVE = ROOT / "releases"
BASES = {"night-signals-1.20.1-0.2.0.jar": 51, "night-signals-26.3-0.4.53.jar": 63}
UPSTREAM = ("1ff6aa11ecbcd4426f89d7e874b7f51d540e379f62c57d0ac422256434670f49"
            "480eb3e26ed86c144631878112b927dbe7e0af3fb43dc6751164d139df01d405")


def require(condition, reason):
    if not condition:
        raise SystemExit(reason)


def disassemble(jar, name):
    return subprocess.check_output(["javap", "-p", "-c", "-classpath", jar, "com.mars.serversidehorror." + name],
                                   text=True, encoding="utf-8", errors="replace")


def commands():
    # Include blocked compatibility aliases in the binary audit, never in the public command list.
    catalog = (JAVA / "EventId.java").read_text(encoding="utf-8")
    aliases = set(re.findall(r',\s*[0-9_]+,\s*"(\w+)"\s*\)', catalog))
    directory = (ROOT / "docs/events.md").read_text(encoding="utf-8")
    documented = {columns[5].strip().strip("`") for line in directory.splitlines()
             if line.startswith("| [") and "](settings.md#" in line
             and (columns := line.split("|"))[5].strip().startswith("`")}
    blocked = {"breakTorches", "replaceTorches", "removeLeaves", "startRandomFire"}
    require(aliases == documented | blocked and documented.isdisjoint(blocked),
            "Active command list differs from EventId. Check the directory and compatibility aliases.")
    roots = aliases.copy()
    controls = (JAVA / "CommandRegistry.java").read_text(encoding="utf-8")
    roots.update(re.findall(r'operator\("(\w+)"\)', controls))
    require(roots.isdisjoint({"setupNewTrap", "placeSign", "placeHead"}), "Removed commands must stay absent")
    require(len(roots) >= 15, f"Missing legacy command metadata. Found {sorted(roots)}")
    return roots


def verify(jar, expected, roots, fixture):
    code = disassemble(jar, "ServersideHorrorConfig").splitlines()
    checked = set()
    scalars = 0
    for index, instruction in enumerate(code):
        match = re.search(r"putstatic .*// Field (\w+):(\S+)", instruction)
        if not match:
            continue
        key, kind = match.groups()
        require(key in fixture, f"Missing flat fixture key {key}")
        checked.add(key)
        if kind in ("I", "Z"):
            value = re.search(r"(?:iconst_|push\s+|int )(-?\d+)", code[index - 1])
            require(value and int(value[1]) == fixture[key], f"Changed legacy default {key} in {jar.name}")
            scalars += 1
    require(len(checked) == expected, f"Expected {expected} fields in {jar.name}, got {len(checked)}")
    require(scalars == expected - 5, f"Unexpected number of scalar defaults in {jar.name}")
    command_code = disassemble(jar, "CommandRegistry")
    literals = set(re.findall(r"// String (\w+)$", command_code, re.MULTILINE))
    aliases = roots & literals
    require({"setupNewTrap", "placeSign", "placeHead"} <= literals, f"Missing historical commands in {jar.name}")
    require(len(aliases) == 15, f"Expected 15 retained commands in {jar.name}, found {sorted(aliases)}")
    with ZipFile(jar) as archive:
        retired = [name for name in archive.namelist()
                   if name.startswith("data/serversidehorror/") and name.endswith(".json")]
    require(len(retired) == 65 and sum("trap" in name for name in retired) == 52,
            f"Expected 52 trap and 13 other historical definitions in {jar.name}")
    resources = SOURCE / "resources" / "data"
    required = "serversidehorror/structure/rejoin_dungeon.nbt"
    contents = {p.relative_to(resources).as_posix() for p in resources.rglob("*")
                if p.is_file() and {"worldgen", "structure"}.intersection(p.relative_to(resources).parts)}
    require(contents == {required}, f"Expected only the event dungeon template, found {sorted(contents)}")
    print(f"REFERENCE PASS {jar.name} - {len(checked)} keys, {scalars} scalar defaults, "
          f"{len(aliases)} commands and {len(retired)} retired data files")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("upstream", type=Path, nargs="?")
    args = parser.parse_args()
    fixture = json.loads((ROOT / "examples/legacy/serversidehorror.json").read_text(encoding="utf-8"))
    roots = commands()
    if args.upstream is not None:
        require(hashlib.sha512(args.upstream.read_bytes()).hexdigest() == UPSTREAM, "Expected Modrinth file ImvtSIzV")
        verify(args.upstream, 51, roots, fixture)
    else:
        checksums = {entry[1]: entry[0] for line in (ARCHIVE / "SHA256SUMS").read_text().splitlines()
                     if (entry := line.split())}
        for name, expected in BASES.items():
            jar = ARCHIVE / name
            require(hashlib.sha256(jar.read_bytes()).hexdigest() == checksums[name], f"Archive mismatch for {name}")
            verify(jar, expected, roots, fixture)
    print("This checks historical inputs. Use the configuration and server suites to verify behavior.")


if __name__ == "__main__":
    main()
