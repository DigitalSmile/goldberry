"""Plan local builds and compare relocated executables on each destination."""

import argparse
from dataclasses import dataclass
from hashlib import sha256
import json
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess
from tempfile import TemporaryDirectory


MACOS_RUNNERS = ("macos-26", "macos-15")
RUNNERS = {
    "linux-x64": "ubuntu-24.04",
    "linux-aarch64": "ubuntu-24.04-arm",
    "windows-x64": "windows-2022",
    "macos-aarch64": MACOS_RUNNERS[0],
}
INPUTS = "e2e-inputs.sha256"


@dataclass(frozen=True)
class Fixture:
    """A single dispatch selects the same main class and presentation for both builds."""
    project: str
    application: str
    presentation: str

    @property
    def build(self):
        return Path("native/cross", self.project, "build")

    def executable(self, target):
        return self.application + (".exe" if target == "windows-x64" else "")


COUNTER = Fixture("e2e", "counter", "offscreen")
PROFILES = {
    "counter": COUNTER,
    "counter-batch": Fixture("Counter batch", "counter", "offscreen"),
    "showcase-cpu": Fixture("showcase", "showcase", "cpu"),
    "showcase-gpu": Fixture("showcase", "showcase", "gpu"),
}


def matrix(host, target, mac_runner=RUNNERS["macos-aarch64"], *, batch=False):
    """Put all incoming and outgoing Mac routes on one Apple Silicon runner."""
    # The planner output feeds runs-on directly, including for API dispatches.
    if mac_runner not in MACOS_RUNNERS:
        raise ValueError(f"Unsupported Apple Silicon runner: {mac_runner}")
    if batch and target != "all":
        raise ValueError("Select target all to test all three foreign targets in one invocation")
    hosts = RUNNERS if host == "all" else [host]
    targets = RUNNERS if target == "all" else [target]
    builds, checks = [], []
    mac = dict(runner=mac_runner, hosts="", targets=[])
    for destination in targets:
        origins = [origin for origin in hosts if origin != destination]
        if not origins:
            continue
        if destination == "macos-aarch64":
            mac["hosts"] = ",".join(origins)
        else:
            checks.append(dict(target=destination, runner=RUNNERS[destination], hosts=",".join(origins)))
        for origin in origins:
            if origin == "macos-aarch64":
                mac["targets"].append(destination)
            else:
                builds.append(dict(host=origin, target=destination, runner=RUNNERS[origin]))

    if batch:
        # Preserve the comparison matrix. Only the number of compiler jobs changes.
        builds = [dict(host=origin, runner=RUNNERS[origin],
                       target=",".join(dest for dest in targets if dest != origin))
                  for origin in hosts if origin != "macos-aarch64"]

    # Omit empty matrices so the workflow skips them before expanding strategy.matrix.
    plan = {}
    if builds:
        plan["builds"] = {"include": builds}
    if mac["hosts"] or mac["targets"]:
        plan["mac"] = mac
    if checks:
        plan["checks"] = {"include": checks}
    if not plan:
        raise ValueError("Select different host and target platforms or choose all")
    return plan


def runner_id():
    os_name = {"Linux": "linux", "Darwin": "macos", "Windows": "windows"}[platform.system()]
    cpu = {"amd64": "x64", "x86_64": "x64", "aarch64": "aarch64", "arm64": "aarch64"}[platform.machine().lower()]
    return f"{os_name}-{cpu}"


def digest(path):
    if path.is_symlink() or not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"Expected a regular nonempty file at {path}")
    with path.open("rb") as stream:
        sha = sha256()
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            sha.update(block)
        return sha.hexdigest()


def check_image(folder, host, target, pin, fixture=COUNTER):
    result = json.loads((folder / "result.json").read_bytes())
    expected = dict(host=host, target=target, executable=fixture.executable(target), status="linked",
                    release="graal-25.6.5.1", link="local", catalogSha256=pin)
    for key, value in expected.items():
        if result.get(key) != value:
            raise ValueError(f"Expected {key}={value} for {host} to {target}")
    image = folder / "distribution" / fixture.executable(target)
    if digest(image) != result.get("executableSha256"):
        raise ValueError(f"Executable digest mismatch for {host} to {target}")
    return image, result


def stage(build, host, target, pin, revision, fixture=COUNTER):
    """Copy only this build's embedded executable and evidence, excluding private toolchains."""
    source = build / "goldberry/cross" / target
    image, _ = check_image(source, host, target, pin, fixture)
    # A combined build resolves three classifier sets. The native control resolves just one.
    inputs = build / "e2e-inputs" / f"{target}.sha256"
    digest(inputs)
    handoff = build / "handoff" / target
    handoff.mkdir(parents=True)
    (handoff / "distribution").mkdir()
    shutil.copyfile(image, handoff / "distribution" / image.name)
    shutil.copyfile(source / "result.json", handoff / "result.json")
    shutil.copyfile(inputs, handoff / INPUTS)
    (handoff / "origin.json").write_text(json.dumps(
        dict(sourceRevision=revision, hostOs=platform.platform())), encoding="utf-8")


def smoke(image, target, fixture=COUNTER):
    # GitHub artifact downloads lose Unix executable permissions. Launch from
    # another directory to catch reliance on the build tree or working directory.
    with TemporaryDirectory(prefix=f"Relocated {fixture.application} ") as temp:
        copy = Path(temp) / fixture.executable(target)
        shutil.copyfile(image, copy)
        if digest(copy) != digest(image):
            raise ValueError("Executable changed during relocation")
        copy.chmod(0o755)
        cwd = Path(temp) / "other"
        cwd.mkdir()
        if target == "macos-aarch64":
            subprocess.run(["codesign", "--verify", "--strict", copy], check=True, timeout=30)
        command = [copy, "--smoke", target]
        marker = f"Goldberry E2E passed: {target}"
        if fixture.application == "showcase":
            command.append(fixture.presentation)
            marker = f"Goldberry Showcase passed: {target} {fixture.presentation}"
        run = subprocess.run(command, cwd=cwd, timeout=120,
                             stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        output = run.stdout.decode("utf-8", errors="replace")
        print(output, flush=True)
        run.check_returncode()
        if marker not in output.splitlines():
            raise ValueError(f"Missing {fixture.application.title()} success marker for {fixture.presentation}")
        return output


def downloaded_handoff(incoming, host, target, fixture=COUNTER):
    """Locate a pattern download by its actual matches, independent of the planned job count."""
    name = f"{fixture.application}-{host}-to-{target}"
    folder = incoming / name
    if folder.is_dir():
        return folder
    # download-artifact extracts a single match into the destination itself.
    # Another build may have failed, so only its actual producer can use this copy.
    flat = incoming / "result.json"
    if flat.is_file() and json.loads(flat.read_bytes()).get("host") == host:
        return incoming
    # A cancelled job can still have uploaded earlier targets. Check the files first.
    mac_result = os.environ.get("MAC_JOB_RESULT")
    if host == "macos-aarch64" and mac_result in ("cancelled", "abandoned"):
        raise FileNotFoundError(f"Missing handoff {name}. Apple Silicon was {mac_result}. "
                                "Check its runner annotations and rerun Apple Silicon with its dependent jobs "
                                "or dispatch with the other macos_runner image.")
    raise FileNotFoundError(f"Missing handoff {name}. Check the corresponding build job.")


def verify(build, hosts, target, pin, revision, fixture=COUNTER):
    reports = build / "reports/e2e"
    reports.mkdir(parents=True, exist_ok=True)
    control = build / "native/nativeDistribution" / target / fixture.executable(target)
    control_output = smoke(control, target, fixture)
    control_sha = digest(control)
    inputs = digest(build / INPUTS)
    failures = []
    summary = [f"## {fixture.application.title()} on {target} ({fixture.presentation})", "",
               "| Built on | Smoke test | Executable SHA-256 |",
               "|---|---|---|", f"| {target} (control) | passed | `{control_sha}` |"]
    for host in hosts:
        report = dict(application=fixture.application, presentation=fixture.presentation,
                      host=host, target=target, targetOs=platform.platform(), sourceRevision=revision,
                      controlSha256=control_sha, controlOutput=control_output, inputsSha256=inputs)
        try:
            folder = downloaded_handoff(build / "incoming", host, target, fixture)
            origin = json.loads((folder / "origin.json").read_bytes())
            if origin["sourceRevision"] != revision or digest(folder / INPUTS) != inputs:
                raise ValueError("Source revision or resolved dependencies differ from the control")
            image, result = check_image(folder, host, target, pin, fixture)
            report.update(hostOs=origin["hostOs"], build=result)
            report.update(output=smoke(image, target, fixture), result="passed")
        except (KeyError, ValueError, OSError, subprocess.SubprocessError) as error:
            report.update(result="failed", error=str(error))
            failures.append(f"{host} to {target}: {error}")
        image_sha = report.get("build", {}).get("executableSha256", "unverified")
        summary.append(f"| {host} | {report['result']} | `{image_sha}` |")
        (reports / f"{host}-to-{target}.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    if "GITHUB_STEP_SUMMARY" in os.environ:
        with Path(os.environ["GITHUB_STEP_SUMMARY"]).open("a", encoding="utf-8") as out:
            print("\n".join(summary), file=out)
    if failures:
        raise SystemExit("\n".join(failures))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("step", choices=("plan", "stage", "verify"))
    parser.add_argument("host", help="host ID, all, or the verification job's list of hosts")
    parser.add_argument("target", choices=(*RUNNERS, "all"))
    args = parser.parse_args()
    profile = os.environ.get("E2E_PROFILE", "counter")
    if profile not in PROFILES:
        parser.error("Unknown E2E profile")
    fixture = PROFILES[profile]
    pin = os.environ["CATALOG_SHA256"]
    if not re.fullmatch("[a-f0-9]{64}", pin):
        parser.error("Expected a lowercase SHA-256 digest for the candidate catalog")
    if args.step == "plan":
        if args.host not in (*RUNNERS, "all"):
            parser.error("Unknown build host")
        try:
            plan = matrix(args.host, args.target, os.environ.get("MACOS_RUNNER", RUNNERS["macos-aarch64"]),
                          batch=profile == "counter-batch")
        except ValueError as error:
            parser.error(str(error))
        with Path(os.environ["GITHUB_OUTPUT"]).open("a", encoding="utf-8") as out:
            print("project=native/cross/" + fixture.project, file=out)
            print("application=" + fixture.application, file=out)
            for key, value in plan.items():
                print(key, json.dumps(value), sep="=", file=out)
    else:
        hosts = args.host.split(",")
        if any(host not in RUNNERS or host == args.target for host in hosts):
            parser.error("Expected foreign hosts")
        if runner_id() != (args.host if args.step == "stage" else args.target):
            parser.error(f"Unexpected runner {runner_id()}")
        if args.step == "stage":
            stage(fixture.build, args.host, args.target, pin, os.environ["GITHUB_SHA"], fixture)
        else:
            verify(fixture.build, hosts, args.target, pin, os.environ["GITHUB_SHA"], fixture)
