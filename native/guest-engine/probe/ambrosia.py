"""Stage the pinned Ambrosia firmware from a local release ZIP in the working directory."""

import argparse
import configparser
from hashlib import sha256
from io import BytesIO
from pathlib import Path
import sys
from zipfile import BadZipFile, ZipFile


def stage(archive):
    lock = configparser.ConfigParser(interpolation=None)
    with (Path(__file__).resolve().parents[1] / "sources.ini").open(encoding="utf-8") as source:
        lock.read_file(source)
    release = lock["ambrosia"]
    version = release["version"]
    # Parse exactly the bytes we checked. The pinned archive fits in 1 MiB.
    with archive.open("rb") as source:
        data = source.read(1024 * 1024 + 1)
    if len(data) > 1024 * 1024 or sha256(data).hexdigest() != release["zip_sha256"]:
        raise ValueError(f"Ambrosia {version} ZIP SHA-256 mismatch")
    with ZipFile(BytesIO(data)) as package:
        image = package.read(f"ambrosia-{version}/ambrosia.bin")
    if sha256(image).hexdigest() != release["image_sha256"]:
        raise ValueError(f"Ambrosia {version} firmware SHA-256 mismatch")
    with Path("ambrosia.bin").open("xb") as output:
        output.write(image)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path, help="Local Ambrosia release ZIP")
    try:
        stage(parser.parse_args().archive)
    except (OSError, ValueError, KeyError, configparser.Error, BadZipFile) as error:
        sys.exit(f"Cannot stage Ambrosia firmware. {error}")
