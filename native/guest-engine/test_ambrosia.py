"""Exercise the firmware probe with a local release and its own source lock."""

from hashlib import sha256
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile


class AmbrosiaTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        self.work = root / "private scratch"
        self.work.mkdir()
        self.output = self.work / "ambrosia.bin"
        self.archive = root / "local release.zip"
        self.script = root / "probe" / "ambrosia.py"
        self.script.parent.mkdir()
        shutil.copyfile(Path(__file__).parent / "probe" / "ambrosia.py", self.script)
        with ZipFile(self.archive, "w") as package:
            package.writestr("ambrosia-1.2.3/ambrosia.bin", b"firmware")
            package.writestr("ambrosia.bin", b"other")
        self.lock = root / "sources.ini"
        self.pin(b"firmware")

    def pin(self, image):
        self.lock.write_text(
            "[ambrosia]\nversion = 1.2.3\n"
            f"zip_sha256 = {sha256(self.archive.read_bytes()).hexdigest()}\n"
            f"image_sha256 = {sha256(image).hexdigest()}\n")

    def invoke(self):
        return subprocess.run([sys.executable, "-B", self.script, self.archive],
                              cwd=self.work, text=True, capture_output=True)

    def test_stages_only_the_versioned_image(self):
        result = self.invoke()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual([self.output], list(self.work.iterdir()))
        self.assertEqual(b"firmware", self.output.read_bytes())

    def test_rejects_tampered_zip_even_when_firmware_matches(self):
        with ZipFile(self.archive, "a") as package:
            package.writestr("extra", b"changed")
        result = self.invoke()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("ZIP SHA-256 mismatch", result.stderr)
        self.assertFalse(self.output.exists())

    def test_rejects_unpinned_firmware_before_writing(self):
        self.pin(b"expected")
        result = self.invoke()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("firmware SHA-256 mismatch", result.stderr)
        self.assertFalse(self.output.exists())

    def test_never_overwrites_existing_firmware(self):
        self.output.write_bytes(b"keep")
        self.assertNotEqual(0, self.invoke().returncode)
        self.assertEqual(b"keep", self.output.read_bytes())
