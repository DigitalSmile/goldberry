"""Check the Windows layout offline using a local copy of the seven Ubuntu packages."""

from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory


def prepare(arch, out, cache, error=None):
    helper = Path(__file__).with_name("prepare-windows-sysroot.py")
    result = subprocess.run([sys.executable, helper, arch, out, cache], text=True, capture_output=True)
    if error is None:
        if result.returncode:
            raise AssertionError(result.stderr)
    elif result.returncode == 0 or error not in result.stderr:
        raise AssertionError(f"Expected {error}, got {result.stderr}")


def check(arch, cache):
    cpu = {"arm64": "aarch64", "x64": "x86_64"}[arch]
    loader = "lib/ld-linux-aarch64.so.1" if arch == "arm64" else "lib64/ld-linux-x86-64.so.2"
    with TemporaryDirectory() as temporary:
        root = Path(temporary)
        out = root / f"{cpu} target"
        prepare(arch, out, cache)
        libraries = out / "usr" / "lib" / f"{cpu}-linux-gnu"
        assert not any(path.is_symlink() for path in out.rglob("*"))
        assert (out / loader).read_bytes() == (libraries / Path(loader).name).read_bytes()
        assert f"/{loader}" in (libraries / "libc.so").read_text()
        for name in ["stdio.h", "zlib.h", "linux/types.h"]:
            assert (out / "usr" / "include" / name).stat().st_size
        for name in ["Scrt1.o", "libc.so.6", "libgcc_s.so.1", "libz.so"]:
            assert (libraries / name).stat().st_size
        assert (libraries / "libz.so").read_bytes() == (libraries / "libz.so.1").read_bytes()
        assert (out / "usr" / "lib" / "gcc" / f"{cpu}-linux-gnu" / "13" / "crtbeginS.o").stat().st_size
        marker = out / "marker"
        marker.write_text("keep")
        prepare(arch, out, cache, "Expected a new sysroot")
        assert marker.read_text() == "keep"
        broken = root / "bad cache"
        broken.mkdir()
        for package in cache.glob("libc6_*.deb"):
            (broken / package.name).write_bytes(b"corrupt")
        prepare(arch, root / "new", broken, "Wrong SHA-256")
        assert not (root / "new").exists()
        print(f"{arch} Windows sysroot checks passed")


if __name__ == "__main__":
    check(sys.argv[1], Path(sys.argv[2]))
