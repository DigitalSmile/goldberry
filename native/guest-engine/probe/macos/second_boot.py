"""Capture one private Ambrosia fallback frame from a disposable second boot."""

import argparse
import configparser
import fcntl
from hashlib import sha256
import json
import os
from pathlib import Path
import plistlib
import re
import struct
import subprocess
import sys
from tempfile import TemporaryDirectory
from threading import Timer

from restore import BACKUPS, COUNTERS


def stage(vm, scratch, work, identity):
    pins = configparser.ConfigParser()
    with (Path(__file__).resolve().parents[2] / "sources.ini").open(encoding="ascii") as source:
        pins.read_file(source)
    revision = pins["restore"]["revision"]
    stamp = (vm / "first-boot-complete").read_text(encoding="ascii")
    if stamp not in (f"reims-restore {revision}\naccelerator {mode}\n" for mode in ("tcg", "hvf")):
        raise ValueError("Expected a finalized VM from the pinned restore")
    if any(os.path.lexists(vm / name) for name in (*BACKUPS, *COUNTERS)):
        raise ValueError("Pending first-boot state")
    machine = plistlib.load(identity)
    ecid = machine.get("ECID") if isinstance(machine, dict) else None
    if type(ecid) is not int or not 0 < ecid < 1 << 64:
        raise ValueError("Invalid ECID")
    firmware = pins["ambrosia"]
    if (firmware["version"] != "0.1.3"
            or sha256((scratch / "ambrosia.bin").read_bytes()).hexdigest() != firmware["image_sha256"]):
        raise ValueError("Expected pinned Ambrosia 0.1.3")

    # Reflinks are independent inodes. Preserve sparse extents on Linux.
    options = ["-c"] if sys.platform == "darwin" else ["--reflink=auto", "--sparse=always"]
    for path in (scratch / "ambrosia.bin", vm / "config.cpio", vm / "aux.img.trimmed", vm / "disk.img"):
        copy = work / path.name
        subprocess.run(["/bin/cp", *options, path, copy], check=True)
        if (copy.is_symlink() or path.samefile(copy) or copy.stat().st_nlink != 1
                or subprocess.run(["/usr/bin/cmp", "-s", path, copy]).returncode):
            raise ValueError(f"Failed to verify private copy of {path.name}")
    return ecid


def check_handoff(serial, ecid):
    with serial.open("rb") as stream:
        lines = stream.read(65536).splitlines()
    if lines[:2] != [b"ambrosia: Ambrosia 0.1.3",
                     f"ambrosia: 4 CPUs, RAM 0x100000000-0x300000000, ECID {ecid:#x}".encode()]:
        raise ValueError("Unexpected firmware or machine")
    configured = kernel = False
    for line in lines[2:]:
        if line.startswith(b"ambrosia: configuration: "):
            configured = True
        elif configured and line.startswith(b"ambrosia: kernel collection: "):
            kernel = True
        elif kernel and re.fullmatch(rb"ambrosia: entering the kernel at 0x[0-9a-fA-F]+", line):
            return
        elif line.startswith((b"ambrosia: can't ", b"ambrosia: bad ", b"ambrosia: boot failed:")):
            break
    raise ValueError("No verified Ambrosia handoff. Check the private serial log.")


def capture(worker, work):
    def request(command, **fields):
        message = {"execute": command, "arguments": fields}
        worker.stdin.write(json.dumps(message).encode() + b"\n")
        worker.stdin.flush()
        for _ in range(16):
            reply = json.loads(worker.stdout.readline(65536))
            if "return" in reply:
                return
            if "event" not in reply:
                break
        raise ValueError(f"QMP {command} failed")

    def read_plane(address, size):
        request("pmemsave", val=address, size=size, filename="probe.raw")
        data = (work / "probe.raw").read_bytes()
        if len(data) != size:
            raise ValueError("Truncated QMP result")
        return data

    request("qmp_capabilities")

    # Ambrosia 0.1.3 on this 8 GiB VMApple profile only. At handoff the
    # firmware has its three reserved extents and boot video descriptor
    # on its stack (initial SP 0x14f0c0, entry frame 3360 bytes). Never
    # follow a guest-supplied pointer or scan RAM to find a plausible frame.
    stack = 0x14F0C0 - 3360
    extents = struct.unpack("<3Q", read_plane(stack + 280, 24))
    mode = struct.unpack("<5Q", read_plane(stack + 2960, 40))
    if (extents != (0x2FFB38000, 0x2FFE00000, 0x2FFFFC000)
            or mode != (1, 2560, 640, 1136, 65568)):
        raise ValueError("Unrecognized firmware framebuffer")
    pixels = read_plane(0x2FFB38000, 1136 * 2560)
    request("quit")

    rgb = bytearray(640 * 1136 * 3)
    rgb[0::3], rgb[1::3], rgb[2::3] = pixels[2::4], pixels[1::4], pixels[0::4]
    return b"P6\n640 1136\n255\n" + rgb


def wait_for_frame(worker, seconds):
    try:
        worker.wait(timeout=seconds)
    except subprocess.TimeoutExpired:
        return
    raise ValueError("Worker exited before capture")


def observe(launcher, scratch, mode, vm, output, seconds):
    if mode not in ("tcg", "hvf") or not 1 <= seconds <= 3600:
        raise ValueError("Select tcg or hvf and 1–3600 seconds")
    if vm.is_symlink() or output.resolve().is_relative_to(vm.resolve()):
        raise ValueError("Expected a separate output directory outside the original VM")
    vm = vm.resolve(strict=True)
    scratch = scratch.resolve(strict=True)
    for name in ("first-boot-complete", "machine-identifier.bin", "config.cpio", "aux.img.trimmed", "disk.img"):
        path = vm / name
        if path.is_symlink() or not path.is_file() or not path.stat().st_size:
            raise ValueError(f"Missing or invalid {name}")
    with (vm / "machine-identifier.bin").open("rb") as identity:
        try:
            fcntl.flock(identity, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise ValueError("VM identity is locked. Wait for the other worker or inspector to finish.") from None
        output.mkdir(mode=0o700)
        with TemporaryDirectory(dir=output) as directory:
            work = Path(directory).resolve()
            ecid = stage(vm, scratch, work, identity)
            locale = "en_US.UTF-8" if sys.platform == "darwin" else "C.UTF-8"
            env = dict(PATH="/usr/bin:/bin", LC_ALL=locale, HOME=str(work), TMPDIR=str(work))
            command = [launcher.resolve(strict=True), "vmapple-" + mode, "setup", str(ecid)]
            with (output / "engine.log").open("xb") as stderr, subprocess.Popen(
                    command, cwd=work, env=env, stdout=subprocess.PIPE, stderr=stderr,
                    stdin=subprocess.PIPE) as worker:
                serial = work / "serial.log"
                guard = Timer(seconds + 30, worker.kill)
                guard.start()
                try:
                    if "QMP" not in json.loads(worker.stdout.readline(65536)):
                        raise ValueError("No QMP greeting")
                    wait_for_frame(worker, seconds)
                    check_handoff(serial, ecid)
                    image = capture(worker, work)
                    if worker.wait(timeout=15):
                        raise ValueError("Worker failed during shutdown")
                except subprocess.TimeoutExpired:
                    # A raw timeout includes the private machine ID in argv.
                    raise ValueError("Worker did not stop after capture") from None
                finally:
                    guard.cancel()
                    if worker.poll() is None:
                        worker.kill()
                        worker.wait()
                    if serial.is_file():
                        serial.rename(output / "serial.log")
        with (output / "frame.ppm").open("xb") as stream:
            stream.write(image)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("launcher", type=Path)
    parser.add_argument("scratch", type=Path)
    parser.add_argument("mode", choices=("tcg", "hvf"))
    parser.add_argument("vm", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--seconds", type=int)
    args = parser.parse_args()
    os.umask(0o077)
    try:
        observe(args.launcher, args.scratch, args.mode, args.vm, args.output,
                args.seconds if args.seconds is not None else (600 if args.mode == "tcg" else 90))
        print("Inspect frame.ppm in the private output. Capture alone does not establish Setup Assistant.")
    except (OSError, ValueError, subprocess.SubprocessError, plistlib.InvalidFileException) as error:
        sys.exit(f"Second-boot observation failed. {error}")
