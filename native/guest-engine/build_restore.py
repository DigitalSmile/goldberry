"""Build the private reims-restore executable with Rust 1.98.1 or newer."""

import argparse
import configparser
import os
from pathlib import Path
import subprocess
import sys

from prepare import MANIFEST, checkout, git, read_config


def build_restore(destination, manifest=MANIFEST, local=None):
    lock = read_config(manifest)
    checkout(destination, lock["restore"], local)
    expected = lock["reims"]["revision"]
    link = git(destination, "ls-tree", "HEAD", "--", "vendor/qemu")
    if link != f"160000 commit {expected}\tvendor/qemu":
        raise ValueError(f"Expected vendor/qemu gitlink at {expected}, got {link!r}")

    # Invoke Cargo from outside the checkout. Its top-level workspace requests
    # a nightly toolchain, while the restore crate has its own stable workspace.
    crate = destination.resolve() / "crates" / "reims-restore"
    env = dict(os.environ, CARGO_TARGET_DIR=str(crate / "target"))
    env.pop("REIMS_VGPU_VERSION", None)
    subprocess.run(["cargo", "build", "--release", "--locked", "--manifest-path", crate / "Cargo.toml"],
                   env=env, check=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--local", type=Path, help="Fetch the pinned commit from a previous checkout")
    parser.add_argument("destination", type=Path, help="New checkout directory")
    try:
        args = parser.parse_args()
        build_restore(args.destination, local=args.local)
    except (OSError, ValueError, KeyError, configparser.Error, subprocess.CalledProcessError) as error:
        sys.exit(f"Cannot build reims-restore. {error}")
