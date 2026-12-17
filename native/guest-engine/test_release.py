"""Exercise the Linux release handoff without network access or release credentials."""

import hashlib
import io
import json
from pathlib import Path
import subprocess
import sys
import tarfile
import tempfile
import unittest

SCRIPTS = Path(__file__).resolve().parent / "release"
HOSTS = ("linux-x64", "linux-arm64", "macos-arm64")


@unittest.skipUnless(sys.platform.startswith("linux"), "assembly runs on Ubuntu")
class EngineReleaseTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.inputs = self.root / "inputs"
        self.inputs.mkdir()
        self.output = self.root / "release"
        self.identity = (SCRIPTS / "engine.properties").read_text()
        self.version = self.identity.splitlines()[0].removeprefix("version=")
        self.commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=SCRIPTS, text=True).strip()
        self.asset("sources", "sources/README", f"Goldberry commit {self.commit}\n")
        for host in HOSTS:
            launcher = ("GoldberryProbe.app/Contents/MacOS" if host == "macos-arm64" else "GoldberryProbe/bin")
            self.asset(f"goldberry-engine-{host}", "engine.properties",
                       f"{self.identity}host={host}\nlauncher={launcher}/GoldberryProbe\n")

    def asset(self, name, member, text):
        archive = self.inputs / f"{name}.tar.gz"
        with tarfile.open(archive, "w:gz") as out:
            info = tarfile.TarInfo(member)
            info.size = len(text.encode())
            out.addfile(info, io.BytesIO(text.encode()))
        digest = hashlib.sha256(archive.read_bytes()).hexdigest()
        (self.inputs / f"{archive.name}.sha256").write_text(f"{digest}  {archive.name}\n")

    def assemble(self):
        return subprocess.run([SCRIPTS / "assemble.sh", self.inputs, self.output], capture_output=True, text=True)

    def test_only_the_matching_engine_tag(self):
        tag = f"guest-engine-{self.version}"
        for args in ([], [tag]):
            self.assertEqual(tag, subprocess.check_output([SCRIPTS / "tag.sh", *args], text=True).strip())
        for invalid in (f"v{self.version}", "guest-engine-", f"{tag}.1", f"{tag}-beta"):
            self.assertNotEqual(0, subprocess.run([SCRIPTS / "tag.sh", invalid], capture_output=True).returncode)

    def test_manifest_and_plugin_pins_cover_only_expected_archives(self):
        (self.inputs / "unrelated").touch()
        result = self.assemble()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertFalse((self.output / "unrelated").exists())
        manifest = json.loads((self.output / "manifest.json").read_bytes())
        self.assertEqual((self.version, 1, self.commit), (manifest["version"], manifest["abi"], manifest["commit"]))
        self.assertEqual(list(HOSTS), [entry["host"] for entry in manifest["archives"]])
        pins = self.identity
        for entry in manifest["archives"]:
            archive = self.output / entry["name"]
            self.assertEqual(entry["bytes"], archive.stat().st_size)
            digest = hashlib.sha256(archive.read_bytes()).hexdigest()
            self.assertEqual(entry["sha256"], digest)
            pins += f"sha256.{entry['host']}={digest}\n"
        self.assertEqual(pins, (self.output / "guest-engine.properties").read_text())
        self.assertEqual(6, len((self.output / "SHA256SUMS").read_text().splitlines()))
        self.assertNotEqual(0, self.assemble().returncode)

    def test_discard_corrupted_runner_handoff(self):
        (self.inputs / "goldberry-engine-linux-arm64.tar.gz").write_bytes(b"corrupt")
        self.assertNotEqual(0, self.assemble().returncode)

    def test_check_metadata_even_with_a_matching_digest(self):
        self.asset("goldberry-engine-macos-arm64", "engine.properties", self.identity + "host=linux-x64\n")
        self.assertNotEqual(0, self.assemble().returncode)

    def test_require_sources_from_this_revision(self):
        self.asset("sources", "sources/README", "Goldberry commit old\n")
        self.assertNotEqual(0, self.assemble().returncode)
