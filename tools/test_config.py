"""Generate, verify, validate or export config using the same Java reader as the server."""
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
import build

PACKAGE = "com.mars.serversidehorror"
CONFIG = ("ConfigFile ConfigLists ConfigReader EventCause EventId LegacyConfig "
          "Settings Tuning WatcherOptions").split()


def gson(files):
    # Same artifact and SHA-256 as META-INF/libraries.list in the pinned 26.3 server.
    # The standalone CLI needs only this JAR, even on a computer without Minecraft.
    rel = "com/google/code/gson/gson/2.14.0/gson-2.14.0.jar"
    digest = "2cbd119bf1961c28788310963dc80ba65f58cdeec1dd139c8bdb1240faa2c36f"
    candidates = files if files is not None else [build.OUT / "META-INF/libraries" / rel]
    for jar in candidates:
        if jar.name == Path(rel).name and jar.is_file() and build.digest(jar) == digest:
            return jar
    if files is not None:
        raise SystemExit("The server Gson dependency changed. Review the pinned config tool dependency.")
    return build.download(build.OUT / "config-tool" / Path(rel).name, "https://repo.maven.apache.org/maven2/" + rel, digest)


def run(args, files=None):
    deps = [gson(files)]
    with TemporaryDirectory(dir=build.OUT) as temp:
        def source(part, name):
            return ROOT / "src" / part / "java" / PACKAGE.replace(".", "/") / (name + ".java")

        sources = [source("main", name) for name in CONFIG]
        sources += [source("test", name) for name in ("ConfigCheck", "ConfigExamples", "ConfigReference")]
        subprocess.run(["javac", "--release", "25", "-proc:none", "-encoding", "UTF-8",
                        "-cp", build.cp(deps), "-d", temp, *sources], check=True)
        subprocess.run(["java", "-cp", build.cp([temp, *deps]), PACKAGE + ".ConfigExamples",
                        ROOT / "examples", temp, *args], check=True)


if __name__ == "__main__":
    try:
        run(sys.argv[1:])
    except subprocess.CalledProcessError as failed:
        sys.exit(failed.returncode)
