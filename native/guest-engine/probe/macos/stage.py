"""Relocate the private Apple Silicon engine libraries before signing."""

import argparse
from pathlib import Path
import re
import shutil
import subprocess
import sys


ENGINES = ("libqemu-img.dylib", "libqemu-system-aarch64.dylib", "libqemu-system-x86_64.dylib")


def inspect(library):
    """Read one thin arm64 dylib, distinguishing its install ID from its dependencies."""
    listing = subprocess.check_output(["otool", "-arch", "all", "-hvl", library], text=True)
    ids, dependencies, rpaths = [], [], []
    for block in re.split(r"(?m)^Load command \d+$", listing)[1:]:
        command = re.search(r"(?m)^\s*cmd (LC_\w+)", block)
        if not command:
            raise ValueError(f"Unknown load command in {library}")
        kind = command[1]
        if kind != "LC_RPATH" and not kind.endswith("_DYLIB"):
            continue
        value = re.search(r"(?m)^\s*(?:name|path) (.+) \(offset \d+\)$", block)
        if not value:
            raise ValueError(f"Unreadable {kind} in {library}")
        if kind == "LC_RPATH":
            rpaths.append(value[1])
        elif kind == "LC_ID_DYLIB":
            ids.append(value[1])
        else:
            dependencies.append(value[1])
    if len(ids) != 1 or not re.search(r"(?m)^ *MH_MAGIC_64 +ARM64 +.*\bDYLIB\b", listing):
        raise ValueError(f"Expected one arm64 dylib at {library}")
    return ids[0], dependencies, rpaths


def resolve(library, name, rpaths):
    """Use only the referring library's paths, never the build host's dyld search path."""
    def local(path):
        if path == "@loader_path" or path.startswith("@loader_path/"):
            return library.parent / path.partition("/")[2]
        if Path(path).is_absolute():
            return Path(path)
        raise ValueError(f"Unsupported path {path} in {library}")

    if name.startswith("@rpath/"):
        candidates = [local(path) / name.removeprefix("@rpath/") for path in rpaths]
    else:
        candidates = [local(name)]
    matches = {path.resolve(strict=True) for path in candidates if path.is_file()}
    if len(matches) != 1:
        raise ValueError(f"Missing or ambiguous dependency {name} of {library}")
    source = matches.pop()
    if source.suffix != ".dylib" or ".framework/" in str(source):
        raise ValueError(f"Unsupported dependency {source} of {library}")
    return source


def stage(directory):
    directory = directory.resolve(strict=True)
    pending = [directory / name for name in ENGINES]
    if set(directory.glob("*.dylib")) != set(pending):
        raise ValueError(f"Expected exactly the three engine dylibs in {directory}")
    for path in pending:
        if path.is_symlink() or not path.is_file() or path.stat().st_nlink != 1:
            raise ValueError(f"Expected a private copy at {path}")

    # Plan the entire closure before changing any file. Homebrew's opt links
    # and Cellar paths may refer to the same library, including in cycles.
    sources, plans = {}, {}
    while pending:
        source = pending.pop()
        if source in plans:
            continue
        other = sources.setdefault(source.name.casefold(), source)
        if other != source:
            raise ValueError(f"Library name collision between {other} and {source}")
        _, dependencies, rpaths = inspect(source)
        identity = f"@loader_path/{source.name}"
        options = ["-id", identity]
        relocated = []
        for name in dependencies:
            # Libraries in Apple's shared cache need not exist on disk.
            if name.startswith(("/usr/lib/", "/System/Library/")) and ".." not in Path(name).parts:
                relocated.append(name)
                continue
            target = resolve(source, name, rpaths)
            pending.append(target)
            replacement = f"@loader_path/{target.name}"
            if replacement != name:
                options.extend(["-change", name, replacement])
            relocated.append(replacement)
        for path in rpaths:
            options.extend(["-delete_rpath", path])
        plans[source] = options, (identity, relocated, [])

    for source, (options, expected) in plans.items():
        destination = directory / source.name
        if source != destination:
            with source.open("rb") as original, destination.open("xb") as copy:
                shutil.copyfileobj(original, copy)
        destination.chmod(0o755)
        subprocess.run(["install_name_tool", *options, destination], check=True)
        if inspect(destination) != expected:
            raise ValueError(f"Unexpected load commands after relocating {destination}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="Directory containing the three engine copies")
    try:
        stage(parser.parse_args().directory)
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        sys.exit(f"Cannot stage the macOS guest engine. {error}")
