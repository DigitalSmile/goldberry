"""Check packaging and verification decisions without using a signing key or a hypervisor."""

import json
import os
from pathlib import Path
import plistlib
import shutil
import subprocess
from tempfile import TemporaryDirectory
import unittest


PROBE = Path(__file__).resolve().parents[1]


class PackageTest(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name).resolve()
        self.image = self.root / "Moved worker.app"
        self.out = self.root / "Package output"
        self.bin = self.root / "bin"
        self.bin.mkdir()
        self.env = dict(os.environ, JAVA_HOME=str(self.root), TMPDIR=str(self.root), CPU="arm64", HVF="1", FAULT="",
                        TRACE=str(self.root / "calls"), PATH=f"{self.bin}:{os.environ['PATH']}")
        self.tool("uname", 'if [ "$1" = -m ]; then echo "$CPU"; else echo Darwin; fi')
        self.tool("codesign", """
            echo "$@" >> "$TRACE"
            [ "$FAULT" != signature ]
        """)

    def tool(self, name, body):
        path = self.bin / name
        path.write_text("#!/bin/sh\nset -eu\n" + body + "\n")
        path.chmod(0o755)

    def package(self, *options):
        # Record jpackage options. Separate tests exercise the real staging script.
        shutil.copy2(PROBE / "package.sh", self.root)
        (self.root / "macos").mkdir()
        (self.root / "macos/stage.py").write_text("import sys\n")
        for name in ("javac", "jar", "nasm"):
            self.tool(name, "exit 0")
        self.tool("jpackage", """
            if [ "$1" = --version ]; then echo 25.0.5; exit; fi
            printf '%s\\n' "$@" >> "$TRACE"
        """)
        for name in ("libqemu-img.dylib", "libqemu-system-aarch64.dylib", "libqemu-system-x86_64.dylib",
                     "bios-256k.bin", "kvmvapic.bin", "virt.bin"):
            (self.root / name).touch()
        subprocess.run([self.root / "package.sh", self.root, self.root, self.root / "virt.bin",
                        self.out, *options], env=self.env, check=True)
        return (self.root / "calls").read_text().splitlines()

    def test_local_signing_applies_entitlements_to_the_built_app(self):
        with (PROBE / "macos/entitlements.plist").open("rb") as stream:
            self.assertEqual({"com.apple.security.hypervisor": True, "com.apple.security.cs.allow-jit": True},
                             plistlib.load(stream))
        calls = self.package()
        self.assertIn("-XstartOnFirstThread", calls)
        self.assertIn("--enable-native-access=dev.goldberry.guest.probe", calls)
        self.assertIn("-Dgoldberry.engine.home=$APPDIR", calls)
        self.assertNotIn("--mac-sign", calls)
        self.assertEqual(f"--force --sign - --entitlements {self.root}/macos/entitlements.plist "
                         f"{self.out}/GoldberryProbe.app", calls[-1])

    def test_explicit_identity_is_not_replaced_by_an_ad_hoc_signature(self):
        calls = self.package("--sign", "Test Developer")
        self.assertIn("--mac-sign", calls)
        self.assertEqual("Test Developer", calls[calls.index("--mac-signing-key-user-name") + 1])
        self.assertEqual(str(self.root / "macos/entitlements.plist"), calls[calls.index("--mac-entitlements") + 1])
        self.assertFalse(any("--force" in line for line in calls))

    def verify(self, *options, mode="hvf", probe=PROBE, exit_status=0, **settings):
        launcher = self.image / "Contents/MacOS/GoldberryProbe"
        launcher.parent.mkdir(parents=True, exist_ok=True)
        launcher.write_text("""#!/bin/sh
set -eu
echo "started $*"
test -z "${JAVA_HOME:-}"
if [ "$#" -gt 1 ]; then
    test "$HOME" = "$PWD"
    test "$(cat ambrosia.bin)" = fixture
    echo "$PWD" >> "$(dirname "$0")/../../../calls"
fi
""" + f"exit {exit_status}\n")
        launcher.chmod(0o755)
        self.tool("sysctl", 'test "$*" = "-n kern.hv_support"; echo "$*" >> "$TRACE"; echo "$HVF"')
        self.tool("PlistBuddy", 'if [ "$2" = "Print :$FAULT" ]; then echo false; else echo true; fi')
        return subprocess.run([probe / "verify.sh", self.image, mode, *options], cwd=self.root,
                              env=dict(self.env, **settings), capture_output=True, text=True)

    def test_verifies_bundle_and_reads_entitlements_on_the_launcher(self):
        result = self.verify()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual("started hvf", result.stdout.strip())
        self.assertEqual([f"--verify --deep --strict --verbose=2 {self.image}",
                          f"--display --entitlements - --xml {self.image}/Contents/MacOS/GoldberryProbe",
                          "-n kern.hv_support"],
                         (self.root / "calls").read_text().splitlines())

    def test_refuses_changed_firmware_before_starting_the_launcher(self):
        archive = self.root / "ambrosia release.zip"
        archive.write_bytes(b"tampered")
        result = self.verify(archive.name)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("ZIP SHA-256 mismatch", result.stderr)
        self.assertNotIn("started", result.stdout)

    def restore(self, **options):
        probe = self.root / "probe"
        (probe / "macos").mkdir(parents=True)
        shutil.copy2(PROBE / "verify.sh", probe)
        (probe / "ambrosia.py").write_text("""
from pathlib import Path
import sys
Path("ambrosia.bin").write_bytes(Path(sys.argv[1]).read_bytes())
""")
        (probe / "macos/restore.py").write_text("""
import json
from pathlib import Path
import sys
print("restore")
assert sys.dont_write_bytecode
assert (Path(sys.argv[3]) / "ambrosia.bin").read_bytes() == b"fixture"
with Path("calls").open("a") as log:
    print(json.dumps(sys.argv[1:]), file=log)
""")
        (self.root / "archive.zip").write_bytes(b"fixture")
        command = ("--first-boot", "restore tool", "existing VM") if options.pop("prepared", False) else (
            "--restore", "restore tool", "new VM", "--ipsw", "local file.ipsw")
        return self.verify("archive.zip", *command, probe=probe, **options)

    def test_restore_runs_from_caller_only_after_signed_hvf_firmware_check(self):
        result = self.restore()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["started hvf ambrosia", "restore"], result.stdout.splitlines())
        launcher = self.image / "Contents/MacOS/GoldberryProbe"
        verify, display, hardware, scratch, restore = (self.root / "calls").read_text().splitlines()
        self.assertEqual(f"--verify --deep --strict --verbose=2 {self.image}", verify)
        self.assertEqual(f"--display --entitlements - --xml {launcher}", display)
        self.assertEqual("-n kern.hv_support", hardware)
        self.assertNotEqual(self.root, Path(scratch))
        self.assertFalse(Path(scratch).exists())
        self.assertEqual(["--boot", str(launcher), scratch, "--accelerator", "hvf",
                          "restore tool", "new VM", "--ipsw", "local file.ipsw"],
                         json.loads(restore))

    def test_first_boot_of_prepared_vm_never_passes_an_installer(self):
        result = self.restore(prepared=True)
        self.assertEqual(0, result.returncode, result.stderr)
        args = json.loads((self.root / "calls").read_text().splitlines()[-1])
        self.assertEqual(["--accelerator", "hvf", "restore tool", "existing VM", "--prepared"], args[3:])

    def test_second_boot_forwards_only_a_finalized_source_and_a_new_destination(self):
        probe = self.root / "probe"
        (probe / "macos").mkdir(parents=True)
        shutil.copy2(PROBE / "verify.sh", probe)
        (probe / "ambrosia.py").write_text("""
from pathlib import Path
Path("ambrosia.bin").write_bytes(b"fixture")
""")
        (probe / "macos/second_boot.py").write_text("""
from pathlib import Path
import sys
assert sys.dont_write_bytecode
assert (Path(sys.argv[2]) / "ambrosia.bin").read_bytes() == b"fixture"
assert sys.argv[3:] == ["tcg", "source VM", "new capture", "--seconds", "150"]
print("captured")
""")
        result = self.verify("archive.zip", "--second-boot", "source VM", "new capture",
                             "--seconds", "150", probe=probe, mode="tcg")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["started tcg ambrosia", "captured"], result.stdout.splitlines())

    def test_emulated_first_boot_keeps_the_selected_accelerator(self):
        result = self.restore(prepared=True, mode="tcg", HVF="0")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["started tcg ambrosia", "restore"], result.stdout.splitlines())
        args = json.loads((self.root / "calls").read_text().splitlines()[-1])
        self.assertEqual(["--accelerator", "tcg", "restore tool", "existing VM", "--prepared"], args[3:])

    def test_restore_refuses_tcg(self):
        result = self.restore(mode="tcg")
        self.assertNotEqual(0, result.returncode)
        self.assertNotIn("started", result.stdout)
        self.assertNotIn("restore", result.stdout)

    def test_missing_hvf_stops_before_launcher_and_restore(self):
        result = self.restore(HVF="0")
        self.assertNotEqual(0, result.returncode)
        self.assertIn("Hypervisor.framework is unavailable", result.stderr)
        self.assertNotIn("started", result.stdout)
        self.assertNotIn("restore", result.stdout)

    def test_launcher_failure_prevents_restore(self):
        result = self.restore(exit_status=29)
        self.assertNotEqual(0, result.returncode)
        self.assertEqual(["started hvf ambrosia"], result.stdout.splitlines())

    def test_no_worker_when_hardware_or_signing_checks_fail(self):
        for fault in (dict(CPU="x86_64"), dict(HVF="0"), dict(FAULT="signature"),
                      dict(FAULT="com.apple.security.hypervisor"), dict(FAULT="com.apple.security.cs.allow-jit")):
            with self.subTest(fault=fault):
                result = self.verify(**fault)
                self.assertNotEqual(0, result.returncode)
                self.assertNotIn("started", result.stdout)
