"""Prepare the pinned Reims source tree for a private shared-engine build."""

import argparse
import configparser
import os
from pathlib import Path
import re
import subprocess
import sys


MANIFEST = Path(__file__).resolve().with_name("sources.ini")
SUBPROJECTS = ("dtc", "keycodemapdb")


def read_config(path):
    config = configparser.ConfigParser(interpolation=None)
    with path.open(encoding="utf-8") as stream:
        config.read_file(stream)
    return config


def git(directory, *args):
    # A caller's explicit repository or index would override git -C.
    env = os.environ.copy()
    for name in ("GIT_DIR", "GIT_WORK_TREE", "GIT_COMMON_DIR", "GIT_INDEX_FILE", "GIT_OBJECT_DIRECTORY"):
        env.pop(name, None)
    return subprocess.check_output(["git", "-C", directory, *args], env=env, text=True).strip()


def checkout(destination, source, local):
    revision = source["revision"]
    if not re.fullmatch("[0-9a-f]{40}", revision):
        raise ValueError(f"Expected a full Git commit ID, got {revision!r}")
    url = local.resolve() if local else source["url"]
    destination.mkdir(parents=True)
    git(destination, "init", "--quiet", "--object-format=sha1")
    git(destination, "fetch", "--quiet", "--depth=1", "--no-tags", url, revision)
    if git(destination, "rev-parse", "FETCH_HEAD^{commit}") != revision:
        raise ValueError(f"Fetched an unexpected commit from {url}")
    git(destination, "checkout", "--quiet", "--detach", revision)


def prepare(destination, local=None, manifest=MANIFEST):
    config = read_config(manifest)
    checkout(destination, config["reims"], local)
    port = config["port"]
    git(destination, "apply", "--index", "--whitespace=error", manifest.parent / port["patch"])
    tree = git(destination, "write-tree")
    if tree != port["tree"]:
        raise ValueError(f"Patched tree {tree} differs from the pinned tree {port['tree']}")

    # Reims pins these subprojects in the tree we just checked.
    for name in SUBPROJECTS:
        path = Path("subprojects") / name
        wrap = read_config((destination / path).with_suffix(".wrap"))
        checkout(destination / path, wrap["wrap-git"], local / path if local else None)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destination", type=Path, help="New source directory")
    parser.add_argument("--local", type=Path, help="Read from an existing Reims checkout and its subprojects")
    args = parser.parse_args()
    try:
        prepare(args.destination, args.local)
    except (OSError, ValueError, KeyError, configparser.Error, subprocess.CalledProcessError) as error:
        sys.exit(f"Cannot prepare the guest engine. {error}")
