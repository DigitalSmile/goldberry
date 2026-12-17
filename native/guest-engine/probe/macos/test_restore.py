"""Exercise the restore and first-boot handoff without Apple services or a VM."""

from contextlib import redirect_stderr
import fcntl
from io import StringIO
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from textwrap import dedent
import unittest
from unittest.mock import patch

import restore


class RestoreTest(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name).resolve()
        self.scratch = self.root / "worker scratch"
        self.scratch.mkdir()
        (self.scratch / "ambrosia.bin").write_bytes(b"firmware")
        self.vm = self.root / "new VM"
        self.complete = self.vm / "first-boot-complete"
        self.ipsw = self.root / "local image.ipsw"
        self.ipsw.write_bytes(b"local")
        self.tool = self.executable("reims-restore", """
            import plistlib
            if action == "--version":
                print("reims-restore", "old" if fault == "version" else "2026-12-16.2b6b3c5")
            elif action == "download":
                assert args == ["latest", "--cache", str(root / "cache")]
                image = root / "cache/downloaded.ipsw"
                image.parent.mkdir(exist_ok=True)
                image.write_bytes(b"downloaded")
                print(image)
            elif action == "restore":
                image, directory, option, size = args
                assert [directory, option, size] == [str(vm), "--disk-gib", "64"]
                assert Path(image).read_bytes() == (b"downloaded" if fault == "download" else b"local")
                vm.mkdir(exist_ok=True)
                for name in ("disk.img", "aux.img", "aux.img.trimmed", "config.cpio",
                             "disk.pre-eacs", "isc.pre-eacs", "aux.pre-eacs"):
                    if name != fault:
                        (vm / name).write_text(name)
                identity = {"ECID": "invalid" if fault == "identity" else ecid}
                (vm / "machine-identifier.bin").write_bytes(plistlib.dumps(identity, fmt=plistlib.FMT_BINARY))
            elif action == "finish-eacs":
                assert args == [str(vm)]
                if fault == "finish":
                    sys.exit(1)
                if fault == "resume" and (vm / "eacs-again").read_text() == "1":
                    (vm / "eacs-again").write_text("2")
                    sys.exit(1)
                if fault in ("eacs-tries", "eacs-again", "stale"):
                    counter = vm / ("eacs-again" if fault == "stale" else fault)
                    if not counter.exists() or fault == "stale":
                        counter.write_text("1")
                        sys.exit(1)
                if fault == "pending":
                    sys.exit(0)
                for name in ("disk.pre-eacs", "isc.pre-eacs", "aux.pre-eacs", "eacs-tries", "eacs-again"):
                    (vm / name).unlink(missing_ok=True)
            else:
                sys.exit(2)
        """)
        self.launcher = self.executable("GoldberryProbe", """
            import os
            assert action == ("tcg" if fault == "tcg" else "hvf") and args == ["ambrosia", str(ecid)]
            assert Path.cwd() == root / "worker scratch"
            assert "JAVA_HOME" not in os.environ
            assert Path("ambrosia.bin").read_bytes() == b"firmware"
            for name in ("disk.img", "aux.img.trimmed", "config.cpio"):
                assert Path(name).samefile(vm / name)
            if fault == "boot":
                sys.exit(1)
        """)

    def executable(self, name, body):
        path = self.root / name
        path.write_text(f"#!{sys.executable}\n" + dedent("""
            from pathlib import Path
            import sys
            root = Path(__file__).parent
            vm = root / "new VM"
            ecid = 0xf0123456789abcde
            fault = (root / "scenario").read_text()
            _, action, *args = sys.argv
            with (root / "trace").open("a") as trace:
                print(action, file=trace)
        """) + dedent(body))
        path.chmod(0o755)
        return path

    def create(self, scenario=""):
        (self.root / "scenario").write_text(scenario)
        source = {"download": self.root / "cache"} if scenario == "download" else {"ipsw": self.ipsw}
        self.warnings = StringIO()
        with patch.dict(os.environ, JAVA_HOME="developer JDK"), redirect_stderr(self.warnings):
            restore.create(self.launcher, self.scratch, self.tool, self.vm, **source)

    def calls(self):
        trace = self.root / "trace"
        return trace.read_text().splitlines() if trace.exists() else []

    def test_local_restore_uses_the_unsigned_ecid_and_finishes_after_boot(self):
        self.create()
        self.assertEqual(["--version", "restore", "hvf", "finish-eacs"], self.calls())
        self.assertTrue(self.complete.is_file())
        self.assertIn("Using a local IPSW", self.warnings.getvalue())
        self.assertNotIn("Downloading", self.warnings.getvalue())

    def test_download_is_explicit_and_feeds_the_restore(self):
        self.create("download")
        self.assertEqual(["--version", "download", "restore", "hvf", "finish-eacs"], self.calls())
        self.assertTrue(self.complete.is_file())
        self.assertIn("multi-gigabyte", self.warnings.getvalue())

    def prepare(self):
        (self.root / "scenario").write_text("")
        return subprocess.run([sys.executable, "-B", restore.__file__, self.tool, self.vm,
                               "--ipsw", self.ipsw], capture_output=True, text=True, check=True)

    def test_prepare_only_then_first_boot_keeps_identity_and_skips_creation_warning(self):
        result = self.prepare()
        self.assertIn("Warning: No prebuilt macOS VM", result.stderr)
        self.assertIn("including for testing", result.stderr)
        self.assertIn("personalization", result.stderr)
        self.assertIn("pending", result.stdout)
        self.assertEqual(["--version", "restore"], self.calls())
        self.assertFalse(self.complete.exists())
        self.assertTrue((self.vm / "disk.pre-eacs").exists())
        self.assertEqual(0o700, self.vm.stat().st_mode & 0o777)
        identity = (self.vm / "machine-identifier.bin").read_bytes()
        with redirect_stderr(StringIO()) as messages:
            restore.create(self.launcher, self.scratch, self.tool, self.vm, prepared=True)
        self.assertEqual("", messages.getvalue())
        self.assertEqual(["--version", "restore", "--version", "hvf", "finish-eacs"], self.calls())
        self.assertEqual(identity, (self.vm / "machine-identifier.bin").read_bytes())
        self.assertTrue(self.complete.is_file())

    def test_prepared_vm_refuses_a_second_owner_or_another_installer(self):
        self.prepare()
        with (self.vm / "machine-identifier.bin").open("rb") as identity:
            fcntl.flock(identity, fcntl.LOCK_EX)
            with self.assertRaises(BlockingIOError):
                restore.create(self.launcher, self.scratch, self.tool, self.vm, prepared=True)
        with self.assertRaises(ValueError):
            restore.create(self.launcher, self.scratch, self.tool, self.vm, prepared=True, ipsw=self.ipsw)
        self.assertNotIn("hvf", self.calls())
        self.assertEqual(1, self.calls().count("restore"))

    def test_tcg_first_boot_uses_a_prepared_directory(self):
        self.prepare()
        (self.root / "scenario").write_text("tcg")
        subprocess.run([sys.executable, "-B", restore.__file__, "--boot", self.launcher, self.scratch,
                        "--accelerator", "tcg", self.tool, self.vm, "--prepared"], check=True)
        self.assertEqual(["--version", "restore", "--version", "tcg", "finish-eacs"], self.calls())
        self.assertIn("accelerator tcg", self.complete.read_text())

    def test_emulation_does_not_request_a_new_restore(self):
        with self.assertRaisesRegex(ValueError, "already prepared"):
            restore.create(self.launcher, self.scratch, self.tool, self.vm, download=self.root, accelerator="tcg")
        self.assertFalse(self.vm.exists())
        self.assertEqual([], self.calls())

    def test_resumed_first_boot_needs_counter_progress(self):
        self.prepare()
        (self.vm / "eacs-again").write_text("1")
        (self.root / "scenario").write_text("stale")
        with self.assertRaises(subprocess.CalledProcessError):
            restore.create(self.launcher, self.scratch, self.tool, self.vm, prepared=True)
        self.assertEqual(1, self.calls().count("hvf"))
        self.assertFalse(self.complete.exists())

    def test_first_boot_rejects_a_shared_writable_disk(self):
        self.prepare()
        os.link(self.vm / "disk.img", self.root / "shared.img")
        with self.assertRaisesRegex(ValueError, "private writable copy"):
            restore.create(self.launcher, self.scratch, self.tool, self.vm, prepared=True)
        self.assertNotIn("hvf", self.calls())

    def test_resumed_first_boot_accepts_a_new_checkpoint(self):
        self.prepare()
        (self.vm / "eacs-again").write_text("1")
        (self.root / "scenario").write_text("resume")
        restore.create(self.launcher, self.scratch, self.tool, self.vm, prepared=True)
        self.assertEqual(2, self.calls().count("hvf"))
        self.assertTrue(self.complete.exists())

    def test_existing_vm_is_untouched(self):
        self.vm.mkdir()
        disk = self.vm / "disk.img"
        disk.write_bytes(b"keep")
        with self.assertRaises(FileExistsError):
            self.create()
        self.assertEqual(b"keep", disk.read_bytes())
        self.assertNotIn("restore", self.calls())

    def test_wrong_tool_version_stops_before_restore(self):
        with self.assertRaisesRegex(ValueError, "Expected reims-restore"):
            self.create("version")
        self.assertEqual(["--version"], self.calls())

    def test_invalid_identity_prevents_boot(self):
        with self.assertRaisesRegex(ValueError, "ECID"):
            self.create("identity")
        self.assertNotIn("hvf", self.calls())
        self.assertFalse(self.complete.exists())

    def test_missing_bundle_prevents_boot(self):
        with self.assertRaisesRegex(ValueError, "config.cpio"):
            self.create("config.cpio")
        self.assertNotIn("hvf", self.calls())
        self.assertFalse(self.complete.exists())

    def test_missing_disk_checkpoint_prevents_boot(self):
        with self.assertRaises(ValueError):
            self.create("disk.pre-eacs")
        self.assertNotIn("hvf", self.calls())
        self.assertFalse(self.complete.exists())

    def test_failed_boot_does_not_finalize(self):
        with self.assertRaises(subprocess.CalledProcessError):
            self.create("boot")
        self.assertEqual(["--version", "restore", "hvf"], self.calls())
        self.assertFalse(self.complete.exists())

    def test_refused_finalization_does_not_publish_success(self):
        with self.assertRaises(subprocess.CalledProcessError):
            self.create("finish")
        self.assertEqual(["--version", "restore", "hvf", "finish-eacs"], self.calls())
        self.assertFalse(self.complete.exists())

    def test_finalizer_can_request_a_new_boot_from_the_same_restore(self):
        self.create("eacs-tries")
        self.assertEqual(["--version", "restore", "hvf", "finish-eacs", "hvf", "finish-eacs"], self.calls())
        self.assertTrue(self.complete.is_file())

    def test_unchanged_request_cannot_loop_after_the_extra_boot(self):
        with self.assertRaises(subprocess.CalledProcessError):
            self.create("stale")
        self.assertEqual(2, self.calls().count("hvf"))
        self.assertFalse(self.complete.exists())

    def test_finalizer_exit_zero_with_pending_first_boot_is_incomplete(self):
        with self.assertRaisesRegex(ValueError, "pending"):
            self.create("pending")
        self.assertFalse(self.complete.exists())
