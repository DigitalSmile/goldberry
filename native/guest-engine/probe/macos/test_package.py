"""Check packaging and verification decisions without using a signing key or a hypervisor."""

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
        self.env = dict(os.environ, JAVA_HOME=str(self.root), CPU="arm64", HVF="1", FAULT="",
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

    def verify(self, **settings):
        launcher = self.image / "Contents/MacOS/GoldberryProbe"
        launcher.parent.mkdir(parents=True, exist_ok=True)
        launcher.write_text('#!/bin/sh\n[ -z "${JAVA_HOME:-}" ] && echo "started $1"\n')
        launcher.chmod(0o755)
        self.tool("sysctl", 'test "$*" = "-n kern.hv_support"; echo "$HVF"')
        self.tool("PlistBuddy", 'if [ "$2" = "Print :$FAULT" ]; then echo false; else echo true; fi')
        return subprocess.run([PROBE / "verify.sh", self.image, "hvf"], env=dict(self.env, **settings),
                              capture_output=True, text=True)

    def test_verifies_bundle_and_reads_entitlements_on_the_launcher(self):
        result = self.verify()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual("started hvf", result.stdout.strip())
        self.assertEqual([f"--verify --deep --strict --verbose=2 {self.image}",
                          f"--display --entitlements - --xml {self.image}/Contents/MacOS/GoldberryProbe"],
                         (self.root / "calls").read_text().splitlines())

    def test_no_worker_when_hardware_or_signing_checks_fail(self):
        for fault in (dict(CPU="x86_64"), dict(HVF="0"), dict(FAULT="signature"),
                      dict(FAULT="com.apple.security.hypervisor"), dict(FAULT="com.apple.security.cs.allow-jit")):
            with self.subTest(fault=fault):
                result = self.verify(**fault)
                self.assertNotEqual(0, result.returncode)
                self.assertNotIn("started", result.stdout)
