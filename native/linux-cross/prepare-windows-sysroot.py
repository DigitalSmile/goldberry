"""Build a Linux sysroot on Windows without executing package scripts or creating symlinks."""

import argparse
from hashlib import sha256
from io import BytesIO
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
from tempfile import TemporaryDirectory


MIRRORS = {"arm64": "https://ports.ubuntu.com/ubuntu-ports", "x64": "https://archive.ubuntu.com/ubuntu"}


def payload(arch, package, digest, offline):
    if offline is None:
        data = subprocess.check_output(["curl", "-qfsSL", "--proto", "=https", "--proto-redir", "=https",
                                        "--retry", "2", f"{MIRRORS[arch]}/{package}"])
    else:
        data = (offline / Path(package).name).read_bytes()
    if sha256(data).hexdigest() != digest:
        raise ValueError(f"Wrong SHA-256 for {package}")
    # Windows tar reads the outer ar container. Python 3.14 decodes the inner Zstandard stream.
    tar = "tar.exe" if os.name == "nt" else "bsdtar"
    return subprocess.check_output([tar, "-xOf", "-", "data.tar.zst"], input=data)


def unpack(root, data, links):
    with tarfile.open(fileobj=BytesIO(data)) as archive:
        for entry in archive:
            if entry.isdir():
                continue
            # Ubuntu ships pairs of netfilter headers differing only in case. The Linux
            # Native Image linker does not use packet filtering or these headers.
            if entry.name.startswith("./usr/include/linux/netfilter"):
                continue
            path = (root / entry.name).resolve()
            if not path.is_relative_to(root):
                raise ValueError(f"Outside sysroot: {entry.name}")
            path.parent.mkdir(parents=True, exist_ok=True)
            if entry.issym():
                source = (path.parent / entry.linkname).resolve()
                if not source.is_relative_to(root):
                    raise ValueError(f"Outside sysroot: {entry.linkname}")
                links[path] = source
            elif entry.isfile():
                with archive.extractfile(entry) as source, path.open("xb") as dest:
                    shutil.copyfileobj(source, dest)
            else:
                raise ValueError(f"Unexpected package entry: {entry.name}")


def prepare(arch, destination, offline):
    if sys.version_info < (3, 14):
        raise ValueError("Use Python 3.14 or newer for Zstandard tar archives")
    if destination.exists() or destination.is_symlink():
        raise ValueError(f"Expected a new sysroot directory: {destination}")
    pins = Path(__file__).with_name(f"sysroot-{arch}.sha256")
    with TemporaryDirectory(dir=destination.parent) as temporary:
        root = Path(temporary).resolve() / "root"
        links = {}
        for line in pins.read_text().splitlines():
            digest, package = line.split()
            unpack(root, payload(arch, package, digest, offline), links)
        # The loader, zlib and glibc have relative aliases. Omit dangling links to
        # optional GCC runtimes and documentation outside the pinned package set.
        for path, source in links.items():
            if source.is_file():
                shutil.copyfile(source, path)
        for name in ("lib", "lib64") if arch == "x64" else ("lib",):
            shutil.copytree(root / "usr" / name, root / name)
        root.rename(destination)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("arch", choices=MIRRORS)
    parser.add_argument("destination", type=Path)
    parser.add_argument("offline", type=Path, nargs="?", help="directory of pinned .deb packages")
    args = parser.parse_args()
    try:
        prepare(args.arch, args.destination, args.offline)
    except (ValueError, OSError, tarfile.TarError, subprocess.CalledProcessError) as error:
        sys.exit(str(error))
