"""Locate the unmodified Vanilla Backrooms mod as a data-only dependency."""
from hashlib import sha256
from pathlib import Path
from tempfile import NamedTemporaryFile
from urllib.request import urlopen

NAME = "Vanilla-Backrooms-0.1.2+1.21.11.jar"
URL = "https://cdn.modrinth.com/data/dApigxZ2/versions/3VkwneNB/Vanilla-Backrooms-0.1.2%2B1.21.11.jar"
SHA = "891ffbe9ec1550e0a653331dd0f019b307671a95fdf5ef16fdaa5d1f98e199a4"


def dependency(folder):
    folder = Path(folder)
    dest = folder / NAME
    if dest.exists():
        if sha256(dest.read_bytes()).hexdigest() != SHA:
            raise ValueError(f"Different file already present at {dest}")
        return dest
    folder.mkdir(parents=True, exist_ok=True)
    with urlopen(URL, timeout=90) as response:
        data = response.read(2_000_000)
    if sha256(data).hexdigest() != SHA:
        raise ValueError("Vanilla Backrooms dependency did not match the expected release")
    with NamedTemporaryFile(dir=folder, delete=False) as tmp:
        tmp.write(data)
    Path(tmp.name).rename(dest)
    return dest


if __name__ == "__main__":
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("config", type=Path, help="Minecraft config directory")
    args = parser.parse_args()
    if args.config.name.lower() != "config":
        parser.error("Choose the instance's config directory")
    print(dependency(args.config))
