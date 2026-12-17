"""Prepare a new VM on disk. Only verify.sh requests first boot with a packaged worker."""

import argparse
import configparser
import fcntl
import os
from pathlib import Path
import platform
import plistlib
import subprocess
import sys


BACKUPS = ("disk.pre-eacs", "isc.pre-eacs", "aux.pre-eacs")
COUNTERS = ("eacs-tries", "eacs-again")


def check_tool(tool):
    lock = configparser.ConfigParser(interpolation=None)
    with (Path(__file__).resolve().parents[2] / "sources.ini").open(encoding="utf-8") as source:
        lock.read_file(source)
    revision = lock["restore"]["revision"]
    version = subprocess.check_output([tool, "--version"], text=True).strip()
    if not version.startswith("reims-restore ") or not version.endswith("." + revision[:7]):
        raise ValueError(f"Expected reims-restore from {revision}, got {version!r}")
    return revision


def check_inputs(vm):
    for name in ("disk.img", "aux.img", "aux.img.trimmed", "machine-identifier.bin", "config.cpio", *BACKUPS):
        path = vm / name
        if path.is_symlink() or not path.is_file() or path.stat().st_size == 0:
            raise ValueError(f"Missing or invalid restore output {name}")
        if name in ("disk.img", "aux.img.trimmed") and path.stat().st_nlink != 1:
            raise ValueError(f"First boot needs a private writable copy of {name}")
    with (vm / "machine-identifier.bin").open("rb") as source:
        identity = plistlib.load(source)
    ecid = identity.get("ECID") if isinstance(identity, dict) else None
    if type(ecid) is not int or not 0 < ecid < 1 << 64:
        raise ValueError("Invalid ECID in restored machine identifier")
    return ecid


def checkpoint(vm):
    counts = []
    for name in COUNTERS:
        path = vm / name
        if path.is_symlink():
            raise ValueError(f"Unexpected link for {name}")
        count = int(path.read_text(encoding="ascii")) if path.exists() else 0
        if not 0 <= count < 3:
            raise ValueError(f"Invalid restore count for {name}")
        counts.append(count)
    return tuple(counts)


def first_boot(launcher, scratch, tool, vm, ecid, accelerator):
    locale = "en_US.UTF-8" if sys.platform == "darwin" else "C.UTF-8"
    env = dict(PATH="/usr/bin:/bin", LC_ALL=locale, HOME=str(scratch), TMPDIR=str(scratch))
    failed, pending = checkpoint(vm)
    while True:
        subprocess.run([launcher, accelerator, "ambrosia", str(ecid)], cwd=scratch, env=env, check=True)
        # A clean QEMU exit alone says nothing about creation of the Data volume.
        try:
            subprocess.run([tool, "finish-eacs", vm], check=True)
            break
        except subprocess.CalledProcessError as error:
            # The pinned finalizer can prepare another boot by restoring the
            # disk or leaving the Data request in place. Each advances a counter.
            state = checkpoint(vm)
            if (error.returncode != 1 or state not in ((failed + 1, 0), (failed, pending + 1))
                    or check_inputs(vm) != ecid):
                raise
            failed, pending = state
    if any((vm / name).exists() for name in (*BACKUPS, *COUNTERS)):
        raise ValueError("Restore finalization left pending first-boot state")


def prepare_image(tool, vm, *, ipsw=None, download=None):
    if (ipsw is None) == (download is None):
        raise ValueError("Choose one IPSW or download cache")
    if ipsw is not None and not ipsw.is_file():
        raise ValueError(f"Missing IPSW {ipsw}")
    if download is not None:
        cache = download.resolve()
        if cache == vm or vm in cache.parents:
            raise ValueError("Keep the IPSW cache outside the VM directory")
    # Reserve a new private directory before any download or personalization.
    vm.mkdir(mode=0o700)
    acquisition = "Downloading a multi-gigabyte IPSW from Apple." if download is not None else "Using a local IPSW."
    print("Warning: No prebuilt macOS VM was supplied. " + acquisition +
          " Creating a 64 GiB sparse disk and contacting Apple for VM personalization. "
          "Apple's standard virtualization terms require an eligible Mac running macOS, including for testing. "
          "Check the terms for your release at https://www.apple.com/legal/sla/", file=sys.stderr, flush=True)
    if download is not None:
        path = subprocess.check_output([tool, "download", "latest", "--cache", cache], text=True)
        ipsw = Path(path.rstrip("\n")).resolve(strict=True)
        if ipsw.parent != cache:
            raise ValueError("Restore download returned a path outside its cache")
        if not ipsw.is_file():
            raise ValueError(f"Missing IPSW {ipsw}")
    # Progress is on stderr. Keep the identity in the tool's stdout out of build logs.
    subprocess.run([tool, "restore", ipsw.resolve(), vm, "--disk-gib", "64"],
                   stdout=subprocess.DEVNULL, check=True)


def create(launcher, scratch, tool, vm, *, ipsw=None, download=None, prepared=False, accelerator="hvf"):
    if accelerator == "tcg" and not prepared:
        raise ValueError("TCG first boot requires an already prepared VM")
    tool = tool.resolve(strict=True)
    revision = check_tool(tool)
    vm = vm.parent.resolve(strict=True) / vm.name
    if prepared:
        if launcher is None or ipsw is not None or download is not None:
            raise ValueError("First boot of a prepared VM takes no installer")
        if vm.is_symlink() or not vm.is_dir():
            raise ValueError("Expected a prepared VM directory")
    else:
        prepare_image(tool, vm, ipsw=ipsw, download=download)
    ecid = check_inputs(vm)
    if launcher is None:
        print(f"Prepared macOS disks in {vm}. First boot and Data volume creation are pending.")
        return
    # Keep the identity locked across worker exits and restore checkpoints.
    with (vm / "machine-identifier.bin").open("rb") as identity:
        fcntl.flock(identity, fcntl.LOCK_EX | fcntl.LOCK_NB)
        stamp = vm / "first-boot-complete"
        if stamp.exists() or check_inputs(vm) != ecid:
            raise ValueError("The VM changed or already completed first boot")
        # Only expose fixed filenames to QEMU. Both disks must persist changes.
        for name in ("disk.img", "aux.img.trimmed", "config.cpio"):
            (scratch / name).symlink_to(vm / name)
        first_boot(launcher, scratch, tool, vm, ecid, accelerator)
        with stamp.open("x", encoding="ascii") as output:
            output.write(f"reims-restore {revision}\n")
            output.write(f"accelerator {accelerator}\n")
    print(f"First boot finalized in {vm}. Setup Assistant and provisioning are still pending.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tool", type=Path)
    parser.add_argument("vm", type=Path)
    parser.add_argument("--boot", nargs=2, type=Path, metavar=("LAUNCHER", "SCRATCH"), help=argparse.SUPPRESS)
    parser.add_argument("--accelerator", choices=("hvf", "tcg"), default="hvf", help=argparse.SUPPRESS)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--ipsw", type=Path, help="Trusted local UniversalMac restore image")
    source.add_argument("--download", type=Path, metavar="CACHE", help="Download the current IPSW from Apple")
    source.add_argument("--prepared", action="store_true", help=argparse.SUPPRESS)
    args = parser.parse_args()
    if args.boot and args.accelerator == "hvf" and (sys.platform != "darwin" or platform.machine() != "arm64"):
        parser.error("HVF requires the signed worker on Apple Silicon")
    launcher, scratch = args.boot or (None, None)
    os.umask(0o077)
    try:
        create(launcher, scratch, args.tool, args.vm, ipsw=args.ipsw, download=args.download,
               prepared=args.prepared, accelerator=args.accelerator)
    except subprocess.CalledProcessError as error:
        sys.exit(f"VM creation stopped at {error.cmd[1]} with status {error.returncode}")
    except (OSError, ValueError, KeyError, configparser.Error, plistlib.InvalidFileException) as error:
        sys.exit(f"Cannot create the VM. {error}")


if __name__ == "__main__":
    main()
