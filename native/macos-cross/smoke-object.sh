#!/bin/bash
# Exercise a relocated copy of the locally linked Counter. Keep the link result inert.
set -euo pipefail
umask 077
[[ $(uname -sm) == "Darwin arm64" ]] || { echo 'Use an Apple Silicon Mac.' >&2; exit 1; }
cd "$(dirname "$0")"
exec xcrun python3 -I -B - "$@" <<'PY'
from hashlib import sha256
import json
import os
from pathlib import Path
import re
import resource
import signal
import stat
import subprocess
import sys
import tempfile

if sys.argv[1:] not in ([], ["--ui"]):
    sys.exit("Usage: bash smoke-object.sh [--ui]")
linked = Path("link-check")
source, manifest = linked / "Counter", linked / "Counter.sha256"
if (linked.is_symlink() or any(p.is_symlink() or not p.is_file() for p in (source, manifest))
        or source.stat().st_mode & 0o111):
    sys.exit("Expected a non-executable link-check/Counter and its local checksum from link-object.sh")
resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
macos = subprocess.check_output(["sw_vers", "-productVersion"], text=True).strip()
if not re.fullmatch(r"[0-9]+(?:\.[0-9]+){1,2}", macos):
    sys.exit("Expected a macOS product version")


def checked_copy():
    digest = sha256(source.read_bytes()).hexdigest()
    if manifest.read_bytes() != (digest + "  Counter\n").encode():
        sys.exit("Counter checksum mismatch")
    # Keep the exact file macOS assessed available for approval, retries and the UI.
    folder = linked / "run"
    exe = folder.absolute() / "Counter"
    try:
        folder.mkdir(mode=0o700)
    except FileExistsError:
        info = folder.lstat()
        if not stat.S_ISDIR(info.st_mode) or info.st_uid != os.getuid() or info.st_mode & 0o077:
            sys.exit("Expected a private link-check/run directory owned by this user")
    else:
        subprocess.run(["ditto", "--qtn", source, exe], check=True)
    info = exe.lstat()
    if (not stat.S_ISREG(info.st_mode) or info.st_nlink != 1 or info.st_uid != os.getuid()
            or info.st_mode & 0o022 or info.st_size != source.stat().st_size
            or sha256(exe.read_bytes()).hexdigest() != digest):
        sys.exit("Unexpected or modified link-check/run/Counter. Stop and verify the kit.")
    if subprocess.check_output(["xcrun", "lipo", "-archs", exe]).strip() != b"arm64":
        sys.exit("Expected a thin arm64 Counter")
    subprocess.run(["codesign", "--verify", "--strict", exe], check=True)
    lines = subprocess.check_output(["xcrun", "otool", "-L", exe], text=True).splitlines()
    libraries = [line.strip().partition(" (")[0] for line in lines[1:]]
    if not libraries or any(not lib.startswith(("/usr/lib/", "/System/Library/"))
                            or ".." in Path(lib).parts for lib in libraries):
        sys.exit("Expected only macOS system dependencies")
    if stat.S_IMODE(info.st_mode) != 0o500:
        exe.chmod(0o500)
    return exe, digest


def tail(stream):
    stream.seek(max(0, stream.tell() - 16384))
    return stream.read()


def run(root, ui):
    exe, digest = checked_copy()
    home, tmp, cwd = root / "home", root / "tmp", root / "work"
    env = {"PATH": "/usr/bin:/bin", "HOME": str(home), "CFFIXED_USER_HOME": str(home),
           "TMPDIR": str(tmp) + "/", "TMP": str(tmp), "TEMP": str(tmp), "PWD": str(cwd)}
    for name in ("cache", "config", "data", "state"):
        folder = root / name
        folder.mkdir()
        env["XDG_" + name.upper() + "_HOME"] = str(folder)
    for folder in (home, tmp, cwd):
        folder.mkdir()
    args = [exe, "-Duser.home=" + str(home), "-Djava.io.tmpdir=" + str(tmp)]
    if not ui:
        args.append("--smoke")
    print("Verified link-check/run/Counter", digest, "UI" if ui else "smoke", flush=True)
    timed_out = False
    with tempfile.TemporaryFile(dir=root) as out, tempfile.TemporaryFile(dir=root) as err:
        proc = subprocess.Popen(args, cwd=cwd, env=env, stdin=subprocess.DEVNULL,
                                stdout=out, stderr=err, start_new_session=True)
        try:
            proc.wait(timeout=None if ui else 60)
        except subprocess.TimeoutExpired:
            timed_out = True
        finally:
            if proc.poll() is None:
                try:
                    os.killpg(proc.pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
                proc.wait()
        stdout, stderr = tail(out), tail(err)
    # Only the local terminal sees application output. Keep paths and messages
    # out of the report and never collect system crash logs.
    for data, target in ((stdout, sys.stdout), (stderr, sys.stderr)):
        if data:
            print(data.decode("utf-8", "replace").rstrip(), file=target, flush=True)
    lines = stdout.splitlines()
    checks = {} if ui else {"files": b"Goldberry file smoke passed" in lines,
                            "sockets": b"Goldberry socket smoke passed" in lines,
                            "counter": b"Goldberry counter smoke passed" in lines}
    passed = not timed_out and proc.returncode == 0 and all(checks.values())
    report = dict(mode="ui" if ui else "smoke", macos=macos, sha256=digest, passed=passed,
                  returncode=proc.returncode, timed_out=timed_out, checks=checks)
    if proc.returncode < 0:
        report["signal"] = signal.Signals(-proc.returncode).name
    with tempfile.NamedTemporaryFile(mode="w", dir=linked, prefix="smoke-", suffix=".json",
                                     delete=False) as log:
        json.dump(report, log, indent=2)
        log.write("\n")
        print("Saved", linked / Path(log.name).name, flush=True)
    if not passed:
        sys.exit("Counter failed. " + ("Smoke check timed out." if timed_out else
                                      f"Exit {proc.returncode}, checks {checks}"))


for interactive in ([False, True] if "--ui" in sys.argv else [False]):
    with tempfile.TemporaryDirectory(prefix="goldberry-counter-") as work:
        run(Path(work).resolve(), interactive)
PY
