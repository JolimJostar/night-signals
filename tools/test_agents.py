"""Exercise the parallel workflow in a throwaway repository without a network or Minecraft."""
from concurrent.futures import ThreadPoolExecutor
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest


class AssignmentTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory(prefix="ns-agents-")
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name) / "repo"
        (self.root / "tools").mkdir(parents=True)
        shutil.copyfile(Path(__file__).with_name("agents.py"), self.root / "tools/agents.py")
        self.git("init", "-b", "main")
        self.git("config", "user.name", "Test")
        self.git("config", "user.email", "test@localhost")
        self.git("config", "commit.gpgsign", "false")
        self.git("config", "core.autocrlf", "false")
        self.git("add", "tools/agents.py")
        self.git("commit", "-m", "Base")

    def git(self, *args, cwd=None):
        return subprocess.check_output(["git", *args], cwd=cwd or self.root, text=True).strip()

    def agent(self, *args, cwd=None, success=True):
        p = subprocess.run([sys.executable, "tools/agents.py", *args], cwd=cwd or self.root,
                           text=True, capture_output=True)
        self.assertEqual(p.returncode == 0, success, p.stderr or p.stdout)
        return p.stdout if success else p.stderr

    def test_area_inventory(self):
        areas = json.loads(self.agent("areas"))
        root = Path(__file__).resolve().parents[1]
        paths = [name for files in areas.values() for name in files]
        self.assertEqual(len(paths), len(set(paths)), "shared paths should have a distinct area")
        for path in paths:
            self.assertTrue((root / path).is_file(), path)
        for source in ("main", "test"):
            tree = root / "src" / source / "java"
            missing = {path.relative_to(root).as_posix() for path in tree.rglob("*.java")} - set(paths)
            self.assertFalse(missing, f"Add new sources to tools/agents.py areas: {missing}")

    def test_simultaneous_claim(self):
        def claim(name):
            return subprocess.run([sys.executable, "tools/agents.py", "start", name, "--goal", "Watch",
                                   "--area", "watcher"], cwd=self.root, text=True, capture_output=True)
        with ThreadPoolExecutor(2) as pool:
            results = list(pool.map(claim, ["oak", "birch"]))
        self.assertEqual(sum(r.returncode == 0 for r in results), 1, results)
        jobs = json.loads(self.agent("list"))
        self.assertEqual(len(jobs), 1)
        owner = next(iter(jobs))
        self.assertIn("assigned to " + owner, next(r.stderr for r in results if r.returncode))
        self.assertEqual(self.git("worktree", "list", "--porcelain").count("worktree "), 2)
        self.agent("finish", owner)

    def test_review_and_integration(self):
        task = json.loads(self.agent("start", "miner", "--area", "mining", "--goal", "Check timing"))
        folder = Path(task["path"])
        self.assertEqual(json.loads(self.agent("list", cwd=folder))["miner"], task)
        self.assertIn("assigned to miner", self.agent("start", "another", "--file", task["files"][0],
                                                       "--goal", "Overlap", success=False))
        ready = ("ready", "miner", "--note", "Tested locally")
        (folder / "Timing.java").write_text("class Timing {}\n", encoding="utf8")
        self.assertIn("Uncommitted", self.agent(*ready, cwd=folder, success=False))
        self.git("add", "Timing.java", cwd=folder)
        self.git("commit", "-m", "Timing", cwd=folder)
        self.assertIn("outside assignment", self.agent(*ready, cwd=folder, success=False))
        self.agent("extend", "miner", "--file", "Timing.java", cwd=folder)
        job = json.loads(self.agent(*ready, cwd=folder))
        self.assertEqual(job["handoff"]["commit"], self.git("rev-parse", "HEAD", cwd=folder))
        self.assertIn("not in local main", self.agent("finish", "miner", success=False))
        self.assertFalse((self.root / "Timing.java").exists())
        self.git("merge", "--no-ff", "--no-edit", job["handoff"]["commit"])
        self.agent("finish", "miner")
        self.assertTrue((folder / "Timing.java").exists())
        self.assertEqual(json.loads(self.agent("list")), {})


if __name__ == "__main__":
    unittest.main()
