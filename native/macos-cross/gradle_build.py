"""Build and check one Gradle application's macOS image with the prepared inputs."""

import json
import os
from pathlib import Path
import subprocess
import sys
import tarfile
from zipfile import BadZipFile

# The plugin starts Python in isolated mode. Only import from the bundled sources.
sys.path.insert(0, str(Path(__file__).resolve().parent))

from compatibility import identity, linux_host_arch, target_manifest
from cross import checksum, run_builder, stage_compiler
from linux_link import link


# The first CE 25i6 catalog predates the last import client. Pin its digest
# from that exact Mac JDK. All later measurements must include the client.
FIRST_ABI = "06eec535f662676b667ec972c37db2fbad2845abcb46271010c261085c2c1cf0"
LIBNET = "ccb8a032d818ba7aad39a272bba5f55e761d65fd01bd625d5625ec393ad8abbf"


def measured_inputs(abi):
    extra = {"lib/libnet.dylib": LIBNET} if checksum(abi) == FIRST_ABI else None
    expected = target_manifest(abi, supplemental=extra)
    if expected is None:
        raise ValueError("Gradle requires both target and C query fingerprints")
    return expected


def build(archive, home, abi, project, args):
    work = Path.cwd()
    expected = measured_inputs(abi)
    windows = os.name == "nt"
    system, arch = ("Windows", "x86_64") if windows else ("Linux", linux_host_arch())
    host = identity((home / "release").read_text(), system, arch)
    jdk, checks = stage_compiler(home, host, work, archive, abi, expected, windows=windows)
    if checks["blockers"]:
        raise ValueError(checks["blockers"][0])
    run_builder(project, work, jdk, abi, checks=checks, application=args, windows=windows)


if __name__ == "__main__":
    try:
        archive = Path(sys.argv[1])
        if sys.argv[2:] == ["--link"]:
            linker = "ld64.lld.exe" if os.name == "nt" else "ld64.lld"
            link(Path("object"), archive, linker, Path("linked"), application=True)
        else:
            home, abi, project, args = json.loads(Path("application.json").read_text(encoding="utf-8"))
            build(archive, Path(home), Path(abi), Path(project), args)
    except subprocess.CalledProcessError as error:
        sys.exit(f"{error.cmd[0]} failed with exit code {error.returncode}")
    except (OSError, ValueError, BadZipFile, tarfile.TarError) as error:
        sys.exit(str(error))
