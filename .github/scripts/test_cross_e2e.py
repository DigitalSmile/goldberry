"""Test dispatch selection, handoff checks and target execution without a remote runner."""

import json
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import cross_e2e as ci


class MatrixTest(unittest.TestCase):
    def test_all_pairs_have_a_single_destination_control(self):
        plan = ci.matrix("all", "all")
        builds = plan["builds"]["include"]
        checks = plan["checks"]["include"]
        pairs = {(a, b) for a in ci.RUNNERS for b in ci.RUNNERS if a != b}
        self.assertEqual(12, len(builds))
        self.assertEqual(4, len(checks))
        self.assertEqual(pairs, {(job["host"], job["target"]) for job in builds})
        self.assertEqual(pairs, {(host, job["target"]) for job in checks for host in job["hosts"].split(",")})
        for job in builds:
            self.assertEqual(ci.RUNNERS[job["host"]], job["runner"])
        for job in checks:
            self.assertEqual(ci.RUNNERS[job["target"]], job["runner"])

    def test_arm_host_and_single_route(self):
        builds = ci.matrix("linux-aarch64", "all")["builds"]["include"]
        self.assertEqual({"linux-x64", "macos-aarch64", "windows-x64"}, {job["target"] for job in builds})
        self.assertTrue(all(job["runner"] == "ubuntu-24.04-arm" for job in builds))
        checks = ci.matrix("linux-aarch64", "windows-x64")["checks"]["include"]
        self.assertEqual([dict(target="windows-x64", runner="windows-2022", hosts="linux-aarch64")], checks)
        with self.assertRaises(ValueError):
            ci.matrix("linux-aarch64", "linux-aarch64")


class HandoffTest(unittest.TestCase):
    host = "linux-aarch64"
    target = "windows-x64"
    pin = "d" * 64
    revision = "a" * 40

    def setUp(self):
        work = TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.build = Path(work.name)
        (self.build / ci.INPUTS).write_text("same dependencies")
        source = self.build / "goldberry/cross" / self.target
        source.mkdir(parents=True)
        (source / "distribution").mkdir()
        image = source / "distribution/counter.exe"
        image.write_bytes(b"cross")
        (source / "inputs.json").write_text("private tool paths")
        (source / "result.json").write_text(json.dumps(dict(
            host=self.host, target=self.target, release="graal-25.6.5.1", link="local", status="linked",
            catalogSha256=self.pin, executable="counter.exe", executableSha256=ci.digest(image))))
        ci.stage(self.build, self.host, self.target, self.pin, self.revision)
        self.folder = self.build / "incoming/counter-linux-aarch64-to-windows-x64"
        self.folder.parent.mkdir()
        (self.build / "handoff").rename(self.folder)
        self.control = self.build / "native/nativeDistribution" / self.target / "counter.exe"
        self.control.parent.mkdir(parents=True)
        self.control.write_bytes(b"native")

    def test_rejects_misrouted_or_altered_executables(self):
        self.assertFalse((self.folder / "inputs.json").exists())
        for key in ("host", "target", "executable", "release", "link", "catalogSha256", "status"):
            with self.subTest(key=key):
                result = self.folder / "result.json"
                original = result.read_bytes()
                result.write_text(json.dumps(json.loads(original) | {key: "other"}))
                with self.assertRaisesRegex(ValueError, key):
                    ci.check_image(self.folder, self.host, self.target, self.pin)
                result.write_bytes(original)
        (self.folder / "distribution/counter.exe").write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "digest"):
            ci.check_image(self.folder, self.host, self.target, self.pin)

    @patch("cross_e2e.smoke", return_value="ok")
    def test_single_matching_download_is_flat_even_when_other_builds_failed(self, smoke):
        incoming = self.folder.parent
        for item in self.folder.iterdir():
            item.rename(incoming / item.name)
        self.folder.rmdir()
        with patch.dict(os.environ, GITHUB_STEP_SUMMARY=str(self.build / "summary.md")):
            ci.verify(self.build, [self.host], self.target, self.pin, self.revision)
            with self.assertRaisesRegex(SystemExit, "Missing handoff counter-linux-x64-to-windows-x64"):
                ci.verify(self.build, ["linux-x64", self.host], self.target, self.pin, self.revision)
            image = incoming / "distribution/counter.exe"
            self.assertEqual([self.control, image] * 2, [call.args[0] for call in smoke.call_args_list])
            image.write_bytes(b"tampered")
            with self.assertRaisesRegex(SystemExit, "digest mismatch"):
                ci.verify(self.build, [self.host], self.target, self.pin, self.revision)
            self.assertEqual(self.control, smoke.call_args.args[0])

    @patch("cross_e2e.smoke", return_value="ok")
    def test_uses_native_control_and_keeps_results_when_a_build_is_missing(self, smoke):
        summary = self.build / "summary.md"
        with patch.dict(os.environ, GITHUB_STEP_SUMMARY=str(summary)), self.assertRaisesRegex(SystemExit, "linux-x64"):
            ci.verify(self.build, ["linux-x64", self.host], self.target, self.pin, self.revision)
        self.assertIn("| linux-aarch64 | passed |", summary.read_text())
        self.assertIn("| linux-x64 | failed |", summary.read_text())
        self.assertEqual(2, smoke.call_count)
        self.assertEqual(self.control, smoke.call_args_list[0].args[0])
        reports = self.build / "reports/e2e"
        self.assertEqual("failed", json.loads((reports / "linux-x64-to-windows-x64.json").read_bytes())["result"])
        report = json.loads((reports / "linux-aarch64-to-windows-x64.json").read_bytes())
        self.assertEqual("passed", report["result"])
        self.assertEqual(ci.digest(self.control), report["controlSha256"])

    @patch("cross_e2e.smoke", return_value="ok")
    def test_never_runs_a_different_revision_or_changed_snapshot(self, smoke):
        with patch.dict(os.environ, {}, clear=True):
            with self.assertRaisesRegex(SystemExit, "revision"):
                ci.verify(self.build, [self.host], self.target, self.pin, "b" * 40)
            (self.build / ci.INPUTS).write_text("changed dependencies")
            with self.assertRaisesRegex(SystemExit, "dependencies"):
                ci.verify(self.build, [self.host], self.target, self.pin, self.revision)
        self.assertEqual([self.control, self.control], [call.args[0] for call in smoke.call_args_list])

    @patch("builtins.print")
    @patch("cross_e2e.subprocess.run")
    def test_relocates_and_requires_both_the_marker_and_zero_exit(self, run, _print):
        def check(args, **kwargs):
            self.assertEqual(["--smoke", self.target], args[1:])
            self.assertNotEqual(self.control, args[0])
            self.assertNotEqual(args[0].parent, kwargs["cwd"])
            self.assertEqual(b"native", args[0].read_bytes())
            return subprocess.CompletedProcess(args, 0, b"Goldberry E2E passed: windows-x64\r\n")

        run.side_effect = check
        ci.smoke(self.control, self.target)
        run.side_effect = None
        run.return_value = subprocess.CompletedProcess([], 0, b"Goldberry E2E passed: linux-x64")
        with self.assertRaisesRegex(ValueError, "success marker"):
            ci.smoke(self.control, self.target)
        run.return_value = subprocess.CompletedProcess([], 1, b"Goldberry E2E passed: windows-x64")
        with self.assertRaises(subprocess.CalledProcessError):
            ci.smoke(self.control, self.target)
