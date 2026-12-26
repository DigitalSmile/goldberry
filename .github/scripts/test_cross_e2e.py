"""Test dispatch selection, handoff checks and target execution without a remote runner."""

from itertools import product
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import cross_e2e as ci


class MatrixTest(unittest.TestCase):
    def test_batch_groups_each_hosts_three_targets_and_preserves_every_control(self):
        for host in ("all", *ci.RUNNERS):
            with self.subTest(host=host):
                plan = ci.matrix(host, "all", batch=True)
                isolated = ci.matrix(host, "all")
                self.assertEqual(isolated["checks"], plan["checks"])
                self.assertEqual(isolated["mac"], plan["mac"])
                groups = plan.get("builds", {}).get("include", [])
                self.assertEqual(len(groups), len({job["host"] for job in groups}))
                self.assertCountEqual(
                    [(job["host"], job["target"]) for job in isolated.get("builds", {}).get("include", [])],
                    [(job["host"], target) for job in groups for target in job["target"].split(",")])
                for job in groups:
                    self.assertEqual(ci.RUNNERS[job["host"]], job["runner"])
                    self.assertEqual(3, len(job["target"].split(",")))
                with self.assertRaisesRegex(ValueError, "target all"):
                    ci.matrix(host, "windows-x64", batch=True)

    def test_one_mac_job_handles_both_directions_of_the_full_matrix(self):
        plan = ci.matrix("all", "all")
        self.assertEqual(9, len(plan["builds"]["include"]))
        self.assertEqual(3, len(plan["checks"]["include"]))
        self.assertEqual(dict(runner="macos-26", hosts="linux-x64,linux-aarch64,windows-x64",
                              targets=["linux-x64", "linux-aarch64", "windows-x64"]), plan["mac"])

    def test_alternate_image_changes_only_the_shared_mac_runner(self):
        platforms = ("all", *ci.RUNNERS)
        for host, target in product(platforms, repeat=2):
            if host == target != "all":
                continue
            with self.subTest(host=host, target=target):
                expected = ci.matrix(host, target)
                if "mac" in expected:
                    expected["mac"]["runner"] = "macos-15"
                self.assertEqual(expected, ci.matrix(host, target, "macos-15"))

    def test_dispatch_rejects_unapproved_runner_labels_before_writing_outputs(self):
        with TemporaryDirectory() as temp:
            output = Path(temp) / "routes"
            for runner in ("self-hosted", "macos-26-intel", "macos-15-xlarge", ""):
                with self.subTest(runner=runner):
                    env = dict(os.environ, CATALOG_SHA256="a" * 64, GITHUB_OUTPUT=str(output), MACOS_RUNNER=runner)
                    result = subprocess.run([sys.executable, ci.__file__, "plan", "all", "all"],
                                            env=env, capture_output=True, text=True, timeout=30)
                    self.assertNotEqual(0, result.returncode)
                    self.assertIn("Unsupported Apple Silicon runner", result.stderr)
                    self.assertFalse(output.exists())

    def test_every_dispatch_builds_and_verifies_each_selected_pair_once(self):
        platforms = ("all", *ci.RUNNERS)
        for host, target in product(platforms, repeat=2):
            with self.subTest(host=host, target=target):
                expected = {(a, b) for a, b in product(ci.RUNNERS, repeat=2)
                            if a != b and host in ("all", a) and target in ("all", b)}
                if not expected:
                    with self.assertRaises(ValueError):
                        ci.matrix(host, target)
                    continue
                plan = ci.matrix(host, target)
                built, checked, controls = [], [], []
                for key, jobs in plan.items():
                    if key == "mac":
                        self.assertTrue(jobs["hosts"] or jobs["targets"])
                        built.extend(("macos-aarch64", dest) for dest in jobs["targets"])
                        if jobs["hosts"]:
                            controls.append("macos-aarch64")
                            checked.extend((origin, "macos-aarch64") for origin in jobs["hosts"].split(","))
                        continue
                    self.assertTrue(jobs["include"])
                    for job in jobs["include"]:
                        self.assertNotIn(job["runner"], ("macos-15", "macos-26"))
                        if key == "builds":
                            self.assertEqual(ci.RUNNERS[job["host"]], job["runner"])
                            built.append((job["host"], job["target"]))
                        else:
                            self.assertEqual(ci.RUNNERS[job["target"]], job["runner"])
                            controls.append(job["target"])
                            checked.extend((origin, job["target"]) for origin in job["hosts"].split(","))
                self.assertCountEqual(expected, built)
                self.assertCountEqual(expected, checked)
                self.assertCountEqual({dest for _, dest in expected}, controls)

    def test_empty_job_groups_are_omitted(self):
        self.assertEqual({"builds", "checks"}, set(ci.matrix("linux-aarch64", "windows-x64")))
        self.assertEqual({"mac", "checks"}, set(ci.matrix("macos-aarch64", "all")))
        self.assertEqual({"builds", "mac"}, set(ci.matrix("linux-x64", "macos-aarch64")))


@unittest.skipUnless(shutil.which("bash") and os.name == "posix", "Hosted Bash command checks")
class BatchCommandTest(unittest.TestCase):
    def test_offline_compilation_and_cache_replay_use_the_same_three_targets(self):
        with TemporaryDirectory() as temp:
            root = Path(temp)
            project = "Counter batch"
            (root / project / "build").mkdir(parents=True)
            wrapper = root / "gradlew"
            wrapper.write_text("""#!/bin/bash
printf '%s|' "$@" >> calls
echo >> calls
echo "Configuration cache entry reused."
""")
            wrapper.chmod(0o755)
            stage = root / "python"
            stage.write_text('#!/bin/bash\necho "$@" >> stages\n')
            stage.chmod(0o755)
            targets = "linux-x64,linux-aarch64,windows-x64"
            env = dict(os.environ, PATH=f"{root}:{os.environ['PATH']}", RUNNER_OS="macOS",
                       HOST_ID="macos-aarch64", TARGET_IDS=targets, E2E_PROFILE="counter-batch",
                       E2E_PROJECT=project, CATALOG_SHA256="d" * 64)
            command = ["bash", Path(ci.__file__).with_name("cross-compile.sh")]
            subprocess.run(command, cwd=root, env=env, capture_output=True, check=True, timeout=30)
            prepare, compile_args, replay = (root / "calls").read_text().splitlines()
            self.assertIn("goldberryCrossPrepare|e2eInputs|", prepare)
            self.assertNotIn("--offline", prepare)
            self.assertIn(f"-p|{project}|", compile_args)
            self.assertIn(f"-Pgoldberry.targets={targets}|", compile_args)
            self.assertIn("--offline|--continue|goldberryCrossCompile|e2eInputs|", compile_args)
            self.assertEqual(compile_args + "--dry-run|", replay)
            self.assertEqual([f".github/scripts/cross_e2e.py stage macos-aarch64 {t}" for t in targets.split(",")],
                             (root / "stages").read_text().splitlines())

    def test_failed_compile_preserves_only_the_nested_stack_trace(self):
        with TemporaryDirectory() as temp:
            root = Path(temp)
            wrapper = root / "gradlew"
            wrapper.write_text("#!/bin/bash\nexit 17\n")
            wrapper.chmod(0o755)
            report = root / "showcase/build/native/goldberryCrossNativeImageLinuxX64/svm_err_test.md"
            report.parent.mkdir(parents=True)
            report.write_text("compiler arguments\n## Stack Trace\n```java\ncause 0: failed\n```\n## Setup\nenvironment\n")
            env = dict(os.environ, RUNNER_OS="macOS", HOST_ID="macos-aarch64", TARGET_IDS="linux-x64",
                       E2E_PROFILE="showcase-cpu", E2E_PROJECT="showcase", CATALOG_SHA256="d" * 64)
            command = ["bash", Path(ci.__file__).with_name("cross-compile.sh")]
            failure = subprocess.run(command, cwd=root, env=env, capture_output=True, timeout=30)
            self.assertEqual(17, failure.returncode)
            self.assertEqual("```java\ncause 0: failed\n```\n", report.with_suffix(".log").read_text())
            self.assertEqual(report.with_suffix(".log").read_bytes(), failure.stdout)


class StagingTest(unittest.TestCase):
    def test_shared_runner_preserves_each_destinations_executable_and_dependencies(self):
        with TemporaryDirectory() as temp:
            build = Path(temp)
            host = "macos-aarch64"
            targets = ci.matrix(host, "all")["mac"]["targets"]
            for target in targets:
                source = build / "goldberry/cross" / target
                (source / "distribution").mkdir(parents=True)
                image = source / "distribution" / ci.COUNTER.executable(target)
                image.write_bytes(target.encode())
                (source / "result.json").write_text(json.dumps(dict(
                    host=host, target=target, release="graal-25.6.5.1", link="local", status="linked",
                    executable=image.name, executableSha256=ci.digest(image), catalogSha256="pin")))
                (build / "e2e-inputs").mkdir(exist_ok=True)
                (build / "e2e-inputs" / f"{target}.sha256").write_text(f"inputs for {target}")
            (build / ci.INPUTS).write_text("stale single-target manifest")
            for target in targets:
                ci.stage(build, host, target, "pin", "revision")
            for target in targets:
                handoff = build / "handoff" / target
                image, _ = ci.check_image(handoff, host, target, "pin")
                self.assertEqual(target.encode(), image.read_bytes())
                self.assertEqual(f"inputs for {target}", (handoff / ci.INPUTS).read_text())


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
        (self.build / "e2e-inputs").mkdir()
        (self.build / "e2e-inputs" / f"{self.target}.sha256").write_text("same dependencies")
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
        (self.build / "handoff" / self.target).rename(self.folder)
        self.control = self.build / "native/nativeDistribution" / self.target / "counter.exe"
        self.control.parent.mkdir(parents=True)
        self.control.write_bytes(b"native")

    @patch("builtins.print")
    @patch("cross_e2e.subprocess.run")
    def test_showcase_requires_the_selected_backend_for_both_control_and_foreign_image(self, run, _print):
        fixture = ci.PROFILES["showcase-gpu"]
        control = self.control.with_name("showcase.exe")
        self.control.rename(control)
        folder = self.folder.with_name(self.folder.name.replace("counter-", "showcase-"))
        self.folder.rename(folder)
        result = folder / "result.json"
        result.write_text(json.dumps(json.loads(result.read_bytes()) | {"executable": "showcase.exe"}))
        (folder / "distribution/counter.exe").rename(folder / "distribution/showcase.exe")
        gpu = subprocess.CompletedProcess([], 0, b"Goldberry Showcase passed: windows-x64 gpu\n")
        cpu = subprocess.CompletedProcess([], 0, b"Goldberry Showcase passed: windows-x64 cpu\n")
        run.side_effect = [gpu, cpu, gpu, gpu]
        with patch.dict(os.environ, {}, clear=True):
            with self.assertRaisesRegex(SystemExit, "Missing Showcase success marker"):
                ci.verify(self.build, [self.host], self.target, self.pin, self.revision, fixture)
            ci.verify(self.build, [self.host], self.target, self.pin, self.revision, fixture)
        for call in run.call_args_list:
            command = call.args[0]
            self.assertEqual("showcase.exe", command[0].name)
            self.assertEqual(["--smoke", self.target, "gpu"], command[1:])
        report = json.loads((self.build / f"reports/e2e/{self.host}-to-{self.target}.json").read_bytes())
        self.assertEqual(("showcase", "gpu", "passed"),
                         (report["application"], report["presentation"], report["result"]))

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
    def test_cancelled_mac_job_explains_missing_upload_and_still_checks_other_builds(self, smoke):
        with patch.dict(os.environ, MAC_JOB_RESULT="abandoned"):
            with self.assertRaisesRegex(FileNotFoundError, "Apple Silicon was abandoned"):
                ci.downloaded_handoff(self.folder.parent, "macos-aarch64", self.target)
        with patch.dict(os.environ, {"MAC_JOB_RESULT": "cancelled"}, clear=True):
            with self.assertRaisesRegex(SystemExit, "Apple Silicon was cancelled"):
                ci.verify(self.build, ["macos-aarch64", self.host], self.target, self.pin, self.revision)
            with self.assertRaisesRegex(FileNotFoundError, "Check the corresponding build job"):
                ci.downloaded_handoff(self.folder.parent, "linux-x64", self.target)
            uploaded = self.folder.parent / "counter-macos-aarch64-to-windows-x64"
            uploaded.mkdir()
            self.assertEqual(uploaded, ci.downloaded_handoff(self.folder.parent, "macos-aarch64", self.target))
        self.assertEqual([self.control, self.folder / "distribution/counter.exe"],
                         [call.args[0] for call in smoke.call_args_list])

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
