"""Exercise the second-boot observer with a local QMP fixture and no guest."""

import fcntl
from hashlib import sha256
from pathlib import Path
import plistlib
import subprocess
import sys
from tempfile import TemporaryDirectory
from textwrap import dedent
import unittest
from unittest.mock import patch

import second_boot


class SecondBootTest(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        root = Path(directory.name)
        self.vm = root / "finalized"
        self.vm.mkdir()
        self.stamp = self.vm / "first-boot-complete"
        self.revision = "2b6b3c5592bb881970a97609ef6a91151cf0fc44"
        self.stamp.write_text(f"reims-restore {self.revision}\naccelerator tcg\n")
        self.identity = self.vm / "machine-identifier.bin"
        self.identity.write_bytes(plistlib.dumps({"ECID": 2**64 - 1}))
        for name in ("disk.img", "config.cpio", "aux.img.trimmed"):
            (self.vm / name).write_bytes(b"original")
        self.output = root / "private observation"
        self.scratch = root
        (root / "ambrosia.bin").write_bytes(b"fixture")
        self.launcher = root / "launcher"
        self.launcher.write_text(f"#!{sys.executable}\n" + dedent(r'''
            import json
            from pathlib import Path
            import struct
            import sys

            mode, action, ecid = sys.argv[1:]
            assert mode in ("vmapple-tcg", "vmapple-hvf") and action == "setup"
            assert int(ecid) == 2**64 - 1
            for name in ("disk.img", "aux.img.trimmed"):
                assert Path(name).read_bytes() == b"original"
                Path(name).write_bytes(b"changed")
            fault = Path(__file__).with_name("fault").read_text()
            Path("serial.log").write_bytes(
                b"ambrosia: Ambrosia 0.1.3\r\n"
                b"ambrosia: 4 CPUs, RAM 0x100000000-0x300000000, ECID 0xffffffffffffffff\r\n"
                + (b"" if fault == "config" else b"ambrosia: configuration: loaded\n")
                + (b"" if fault == "kernel" else b"ambrosia: kernel collection: loaded\n")
                + (b"ambrosia: boot failed: invalid\n" if fault == "failed" else b"")
                + (b"" if fault == "handoff" else b"ambrosia: entering the kernel at 0xffff\n"))
            print('{"QMP": {}}', flush=True)
            if fault == "exit":
                sys.exit(0)
            for command in ("qmp_capabilities", "pmemsave", "pmemsave", "pmemsave", "quit"):
                call = json.loads(input())
                assert call["execute"] == command
                if command == "pmemsave":
                    args = call["arguments"]
                    assert args["filename"] == "probe.raw"
                    if args["val"] == 0x14e4b8:
                        base = 0 if fault == "extents" else 0x2ffb38000
                        data = struct.pack("<3Q", base, 0x2ffe00000, 0x2ffffc000)
                    elif args["val"] == 0x14ef30:
                        data = struct.pack("<5Q", 1, 2560, 640, 1136, 0 if fault == "mode" else 65568)
                    else:
                        assert args["val"] == 0x2ffb38000 and fault not in ("extents", "mode")
                        data = b"\x01\x02\x03\x00" * (640 * 1136)
                    assert args["size"] == len(data)
                    Path("probe.raw").write_bytes(data[:-1] if fault == "short" else data)
                print('{"event": "RESUME"}')
                print('{"error": {}}' if fault == "qmp" else '{"return": {}}', flush=True)
        '''))
        self.launcher.chmod(0o700)

    def observe(self, fault="", seconds=1):
        (self.scratch / "fault").write_text(fault)
        pins = {"restore": {"revision": self.revision},
                "ambrosia": {"version": "0.1.3", "image_sha256": sha256(b"fixture").hexdigest()}}
        with patch("second_boot.configparser.ConfigParser") as config, patch(
                "second_boot.wait_for_frame", wraps=second_boot.wait_for_frame if fault == "exit" else None):
            config.return_value.__getitem__.side_effect = pins.__getitem__
            second_boot.observe(self.launcher, self.scratch, "tcg", self.vm, self.output, seconds)

    def test_private_copy_captures_only_the_fallback_frame(self):
        self.observe()
        self.assertEqual({"frame.ppm", "serial.log", "engine.log"}, {p.name for p in self.output.iterdir()})
        self.assertEqual(0o700, self.output.stat().st_mode & 0o777)
        self.assertEqual(b"P6\n640 1136\n255\n" + b"\x03\x02\x01" * (640 * 1136),
                         (self.output / "frame.ppm").read_bytes())
        for name in ("disk.img", "aux.img.trimmed"):
            self.assertEqual(b"original", (self.vm / name).read_bytes())

    def test_rejects_wrong_mode_addresses_failed_qmp_and_failed_boot(self):
        for fault in ("mode", "extents", "qmp", "short", "exit", "config", "kernel", "failed", "handoff"):
            with self.subTest(fault=fault):
                self.output = self.scratch / fault
                with self.assertRaises(ValueError):
                    self.observe(fault)
                self.assertFalse((self.output / "frame.ppm").exists())

    def test_another_owner_blocks_the_copy(self):
        for lock in (fcntl.LOCK_EX, fcntl.LOCK_SH):
            with self.subTest(lock=lock), self.identity.open("rb") as identity:
                fcntl.flock(identity, lock)
                with self.assertRaisesRegex(ValueError, "VM identity is locked"):
                    self.observe()
        self.assertFalse(self.output.exists())

    def test_equal_size_copy_corruption_is_detected_before_launch(self):
        run = subprocess.run

        def corrupt_copy(command, **options):
            result = run(command, **options)
            if command[0] == "/bin/cp" and command[-1].name == "disk.img":
                command[-1].write_bytes(b"modified")
            return result

        with patch("second_boot.subprocess.run", side_effect=corrupt_copy):
            with self.assertRaisesRegex(ValueError, "private copy of disk.img"):
                self.observe()
        self.assertFalse((self.output / "engine.log").exists())
        self.assertEqual(b"original", (self.vm / "disk.img").read_bytes())

    def test_rejects_missing_finalization_pending_state_or_wrong_firmware(self):
        for name, error in (("disk.pre-eacs", "Pending"), ("eacs-again", "Pending"),
                            ("ambrosia.bin", "Ambrosia"), ("first-boot-complete", "finalized")):
            with self.subTest(name=name):
                path = (self.scratch if name == "ambrosia.bin" else self.vm) / name
                path.write_bytes(b"wrong")
                self.output = self.scratch / ("out-" + name)
                with self.assertRaisesRegex(ValueError, error):
                    self.observe()
                if name != "first-boot-complete":
                    path.unlink()

    def test_rejects_linked_disk_and_output_within_vm(self):
        self.output = self.vm / "private"
        with self.assertRaisesRegex(ValueError, "outside"):
            self.observe()
        self.output = self.scratch / "logs"
        (self.vm / "disk.img").unlink()
        (self.vm / "disk.img").symlink_to(self.identity)
        with self.assertRaisesRegex(ValueError, "disk.img"):
            self.observe()

    def test_wait_is_bounded(self):
        for seconds in (0, 3601):
            with self.assertRaisesRegex(ValueError, "seconds"):
                self.observe(seconds=seconds)
