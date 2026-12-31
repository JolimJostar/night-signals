"""Use tiny throwaway archives to check verification failures without touching real releases."""
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile
from check_release import build, check_archive, check_current


class ReleaseTests(unittest.TestCase):
    def setUp(self):
        work = TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.root = Path(work.name)
        self.archive = self.root / "releases"
        self.archive.mkdir()
        self.built = self.root / "night-signals-26.3-0.9.0.jar"
        self.meta = self.root / "src/main/resources/fabric.mod.json"
        self.meta.parent.mkdir(parents=True)
        self.meta.write_text(json.dumps({"version": "0.9.0+26.3", "depends": {"minecraft": "26.3"},
                                         "id": "serversidehorror", "name": "Night Signals"}), encoding="utf8")
        self.jar = self.archive / self.built.name
        self.index = self.archive / "SHA256SUMS"
        (self.root / "LICENSE.txt").write_bytes(b"license")
        with ZipFile(self.built, "w") as jar:
            jar.writestr("LICENSE.txt", b"license")
            jar.writestr("fabric.mod.json", self.meta.read_bytes())
            jar.writestr("com/mars/serversidehorror/ServersideHorror.class", b"fixture")
        self.jar.write_bytes(self.built.read_bytes())
        self.line = f"{build.digest(self.jar)}  {self.jar.name}\n"
        self.index.write_text(self.line, encoding="utf8")
        (self.archive / "README.md").write_text(f"[v0.9.0]({self.jar.name})", encoding="utf8")
        for name in ("README.md", "COMMANDS.md"):
            (self.root / name).write_text(f"[build](releases/{self.jar.name})", encoding="utf8")

    def test_cached_libraries(self):
        name = "META-INF/libraries/game.jar"
        with ZipFile(self.built, "a") as jar:
            jar.writestr(name, self.jar.read_bytes())
        folder = self.root / "cache"
        sha = build.digest(self.jar)
        with ZipFile(self.built) as jar:
            path = build.embedded(jar, name, folder, sha)
            self.assertEqual(path.read_bytes(), self.jar.read_bytes())
            with path.open("rb") as reader:
                before = path.stat()
                self.assertEqual(path, build.embedded(jar, name, folder, sha))
                self.assertEqual(path, build.embedded(jar, name, folder))
                self.assertEqual(path.stat().st_mtime_ns, before.st_mtime_ns)
                self.assertEqual(path.stat().st_ino, before.st_ino)
                self.assertEqual(reader.read(), self.jar.read_bytes())
            path.write_bytes(b"truncated")
            with self.assertRaisesRegex(ValueError, "Checksum mismatch"):
                build.embedded(jar, name, folder, "0" * 64)
            self.assertEqual(path.read_bytes(), b"truncated")
            self.assertEqual(build.digest(build.embedded(jar, name, folder, sha)), sha)
            with self.assertRaisesRegex(ValueError, "Invalid nested"):
                build.embedded(jar, "../outside.jar", folder, sha)

    def test_staging(self):
        with self.assertRaisesRegex(ValueError, "interrupted"):
            with build.staged(self.built) as part:
                part.write_bytes(b"half written")
                self.assertEqual(self.built.read_bytes(), self.jar.read_bytes())
                raise ValueError("interrupted")
        self.assertFalse(part.exists())
        self.assertEqual(self.built.read_bytes(), self.jar.read_bytes())

    def test_clean(self):
        self.assertEqual(check_current(self.root, self.built), "v0.9.0")
        self.assertEqual(check_archive(self.archive), {self.jar.name: build.digest(self.jar)})

    def test_index(self):
        for line in (self.line * 2, self.line.replace("  ", " "), self.line.replace("  ", "  ../"),
                     "", self.line.replace("0.9.0", "0.9.1"), "f" * 64 + self.line[64:]):
            self.index.write_text(line, encoding="utf8")
            with self.subTest(line=line), self.assertRaises(ValueError):
                check_archive(self.archive)

    def test_mismatched_jar(self):
        self.jar.write_bytes(b"stale")
        with self.assertRaisesRegex(ValueError, "differs"):
            check_current(self.root, self.built)
        with self.assertRaisesRegex(ValueError, "checksum"):
            check_archive(self.archive)

    def test_resource_inventory(self):
        template = self.meta.parent / "night-signals/data/serversidehorror/structure/rejoin_dungeon.nbt"
        template.parent.mkdir(parents=True)
        template.write_bytes(b"structure")
        with self.assertRaisesRegex(ValueError, "Unmatched resources.*rejoin_dungeon"):
            check_current(self.root, self.built)
        with ZipFile(self.built, "a") as jar:
            jar.writestr(template.relative_to(self.meta.parent).as_posix(), b"stale")
        self.jar.write_bytes(self.built.read_bytes())
        with self.assertRaisesRegex(ValueError, "rejoin_dungeon.nbt differs"):
            check_current(self.root, self.built)

    def test_stub(self):
        with ZipFile(self.built, "a") as jar:
            jar.writestr("org/geysermc/geyser/api/GeyserApi.class", b"stub")
        self.jar.write_bytes(self.built.read_bytes())
        with self.assertRaisesRegex(ValueError, "Unexpected test"):
            check_current(self.root, self.built)


if __name__ == "__main__":
    unittest.main()
