"""Check the USTAR contents and run the relocated launcher without building QEMU."""

import os
from pathlib import Path
import subprocess
import tarfile
from tempfile import TemporaryDirectory
import unittest


class ReleasePackageTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name).resolve()
        self.out = self.root / "output"
        self.out.mkdir()
        self.image = self.root / "GoldberryProbe"
        self.launcher = self.image / "bin/GoldberryProbe"
        self.script = Path(__file__).resolve().parent / "release/package.sh"
        for path in ("COPYING", "COPYING.LIB", "LICENSE", "pc-bios/README",
                     "subprojects/dtc/BSD-2-Clause", "subprojects/dtc/GPL", "subprojects/dtc/README.license",
                     "subprojects/keycodemapdb/LICENSE.BSD", "subprojects/keycodemapdb/LICENSE.GPL2"):
            file = self.root / path
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text(path)
        self.tool(self.root / "uname", 'if [ "$1" = -s ]; then echo Linux; else echo aarch64; fi')
        self.tool(self.root / "ldd", 'echo "libglib-2.0.so.0 => /lib/libglib-2.0.so.0 (0x12345)"')
        self.tool(self.launcher, 'test "$1" = tcg && test -f "$(dirname "$0")/../../engine.properties"')

    def tool(self, path, command):
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("#!/bin/sh\nset -eu\n" + command + "\n")
        path.chmod(0o755)

    def package(self):
        return subprocess.run([self.script, self.image, self.out], capture_output=True, text=True,
                              env=dict(os.environ, PATH=f"{self.root}:{os.environ['PATH']}",
                                       REIMS_SOURCE=str(self.root)))

    def test_relocated_image_and_metadata(self):
        result = self.package()
        self.assertEqual(0, result.returncode, result.stderr)
        asset = self.out / "goldberry-engine-linux-arm64.tar.gz"
        self.assertEqual([asset], list(self.out.iterdir()))
        with tarfile.open(asset, "r:gz") as archive:
            for entry in archive:
                self.assertTrue(entry.isfile() or entry.isdir())
                self.assertEqual((0, 0), (entry.uid, entry.gid))
                self.assertFalse(entry.name.startswith(("/", "./")))
                self.assertFalse(entry.pax_headers)
            self.assertTrue(archive.getmember("GoldberryProbe/bin/GoldberryProbe").mode & 0o100)
            version = (self.script.parent / "engine.properties").read_bytes()
            self.assertEqual(version + b"host=linux-arm64\nlauncher=GoldberryProbe/bin/GoldberryProbe\n",
                             archive.extractfile("engine.properties").read())
            self.assertEqual(b"libglib-2.0.so.0\n", archive.extractfile("linux-libraries.txt").read())
            self.assertEqual(b"COPYING", archive.extractfile("licenses/COPYING").read())
        self.assertNotEqual(0, self.package().returncode)
        self.assertTrue(asset.is_file())

    def test_mac_bundle_must_pass_signature_verification_after_extraction(self):
        self.image = self.root / "GoldberryProbe.app"
        self.tool(self.root / "uname", 'if [ "$1" = -s ]; then echo Darwin; else echo arm64; fi')
        self.tool(self.root / "PlistBuddy", "echo true")
        self.tool(self.image / "Contents/MacOS/GoldberryProbe", 'test "$1" = tcg')
        self.tool(self.root / "codesign", "exit 1")
        self.assertNotEqual(0, self.package().returncode)
        self.assertEqual([], list(self.out.iterdir()))
        self.tool(self.root / "codesign", "exit 0")
        result = self.package()
        self.assertEqual(0, result.returncode, result.stderr)
        with tarfile.open(self.out / "goldberry-engine-macos-arm64.tar.gz") as archive:
            self.assertIn(b"launcher=GoldberryProbe.app/Contents/MacOS/GoldberryProbe\n",
                          archive.extractfile("engine.properties").read())
            self.assertNotIn("linux-libraries.txt", archive.getnames())

    def test_rejects_links_unsafe_names_and_failed_worker_before_publication(self):
        link = self.image / "link"
        link.symlink_to(self.root / "LICENSE")
        unsafe = self.image / "bad\\path"
        self.assertNotEqual(0, self.package().returncode)
        link.unlink()
        os.link(self.root / "LICENSE", link)
        self.assertNotEqual(0, self.package().returncode)
        link.unlink()
        unsafe.touch()
        self.assertNotEqual(0, self.package().returncode)
        unsafe.unlink()
        self.tool(self.launcher, "exit 3")
        self.assertNotEqual(0, self.package().returncode)
        self.assertEqual([], list(self.out.iterdir()))
