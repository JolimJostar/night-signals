"""Regression examples for the dependency checker. No server runtime is required."""
from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile
from check_modules import REGISTERED, check, foreign_id, group, violation


class Boundaries(unittest.TestCase):
    def test_classfile_guard(self):
        # Prove the real jdeps and javap parsers work, including references hidden in a nested class.
        with TemporaryDirectory() as folder:
            root = Path(folder)
            source = root / "Probe.java"
            jar = root / "probe.jar"

            def compile_probe(extra, body):
                source.write_text("package com.mars.serversidehorror;\n"
                                  + "enum EventId {" + ",".join(sorted(REGISTERED)) + extra + "}\n"
                                  + "class Footsteps {} class EventRuntime {} class StepAudio {}\n"
                                  + "class PhantomMining { static class Task { " + body + " } }\n",
                                  encoding="utf-8")
                subprocess.run(["javac", "--release", "25", "-proc:none", "-d", root, source], check=True)
                with ZipFile(jar, "w") as archive:
                    for path in root.rglob("*.class"):
                        archive.write(path, path.relative_to(root))

            compile_probe("", "EventId id = EventId.MINING; StepAudio service = new StepAudio();")
            with self.assertRaisesRegex(SystemExit, "Missing release classes"):
                check(jar)
            with redirect_stdout(StringIO()) as output:
                check(jar, require_all=False)
            self.assertIn("MODULE PASS", output.getvalue())
            compile_probe(",UNASSIGNED", "EventId id = EventId.STEPS; java.util.function.Function<String, EventId> byName = EventId::valueOf; "
                          "EventId[] table = EventId.values(); "
                          "Footsteps sibling = new Footsteps(); EventRuntime dispatcher = new EventRuntime();")
            with self.assertRaises(SystemExit) as found:
                check(jar, require_all=False)
            diagnostics = str(found.exception)
            for expected in ("PhantomMining$Task -> STEPS", "PhantomMining$Task -> Footsteps",
                             "PhantomMining$Task -> EventRuntime", "Dynamic event lookup", "via values", "via valueOf", "UNASSIGNED"):
                self.assertIn(expected, diagnostics)

    def test_deny_sibling_dependencies(self):
        for source, target in (("PhantomMining", "Footsteps"), ("ChestLid", "WatcherSession$Pending"),
                               ("StuckDoor", "HauntedDoor"), ("TabJoin", "ScriptedVisitor"),
                               ("ChestLid", "StuckDoor"), ("BedrockPlatform", "DungeonEntry"),
                               ("StepAudio$Sprint", "MimicSteps"), ("EventRuntime", "Jumpscares")):
            self.assertTrue(violation(source, target), (source, target))

    def test_deny_indirect_dispatch(self):
        self.assertTrue(violation("CommandRegistry", "PlayerAction"))
        self.assertFalse(violation("EventCatalog$Binding", "PlayerAction"))
        for source in ("PhantomMining", "WatcherSession$Pending", "StepAudio$Sprint", "Profiles"):
            for target in ("EventRuntime", "EventCatalog", "NaturalEvents", "ManualCommands", "EventPacing", "GraceQueue"):
                self.assertTrue(violation(source, target), (source, target))
        for source, key in (("ChestLid", "WATCHER"), ("MimicSteps", "STEPS"), ("StepAudio", "MINING")):
            self.assertTrue(foreign_id(source, key))

    def test_allow_local_and_shared_code(self):
        for source, target in (("PhantomMining", "StepAudio$Sprint"), ("WatcherPath", "WatcherDoors"),
                               ("TabJoin", "Visitors"), ("EventCatalog", "Footsteps"), ("StuckDoor", "EventRun"),
                               ("StuckDoor", "GeyserPlayers"), ("Jumpscares", "GeyserPlayers")):
            self.assertFalse(violation(source, target), (source, target))
        self.assertFalse(foreign_id("WatcherSession", "RANDOM_STARER"))
        with self.assertRaises(ValueError):
            group("UnknownFeature")


if __name__ == "__main__":
    unittest.main()
