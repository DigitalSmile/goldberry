"""Verify the source release against isolated, network-free Git inputs."""

from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
from tempfile import TemporaryDirectory
import unittest

from prepare import git
from test_prepare import commit


@unittest.skipUnless(sys.platform == "linux", "The source release runs on Linux with GNU tar")
class ReleaseSourcesTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        self.out = root / "release assets"
        self.out.mkdir()
        self.asset = self.out / "sources.tar.gz"
        self.reims = root / "prepared reims"
        wraps = self.reims / "subprojects"
        wraps.mkdir(parents=True)
        git(self.reims, "init", "--quiet", "--object-format=sha1")
        (wraps / ".gitignore").write_text("dtc/\nkeycodemapdb/\n")
        for name, paths in (("dtc", ("README.license", "BSD-2-Clause", "GPL", "libfdt/fdt.c")),
                            ("keycodemapdb", ("LICENSE.BSD", "LICENSE.GPL2", "data/keymaps.csv"))):
            project = wraps / name
            project.mkdir()
            git(project, "init", "--quiet", "--object-format=sha1")
            (project / ".gitattributes").write_text(".gitattributes export-ignore\n")
            for path in paths:
                (project / path).parent.mkdir(exist_ok=True)
                (project / path).write_text(name)
            revision = commit(project, ".")
            (wraps / f"{name}.wrap").write_text(f"[wrap-git]\nrevision = {revision}\n")
        (self.reims / "pc-bios").mkdir()
        for path in ("LICENSE", "COPYING", "COPYING.LIB", "pc-bios/README"):
            (self.reims / path).write_text(path)
        (self.reims / ".gitignore").write_text("cache\n")
        base = commit(self.reims, ".")
        (self.reims / "cache").touch()
        (self.reims / "adapter.c").write_text("patched")
        git(self.reims, "add", "adapter.c")
        tree = git(self.reims, "write-tree")

        self.repo = repo = root / "goldberry"
        engine = repo / "native/guest-engine"
        self.script = engine / "release/sources.sh"
        self.script.parent.mkdir(parents=True)
        here = Path(__file__).parent
        shutil.copy2(here / "release/sources.sh", self.script)
        shutil.copy2(here / "prepare.py", engine)
        (self.script.parent / "engine.properties").write_text("version=1.0.0\nabi=1\n")
        (engine / "sources.ini").write_text(
            f"[reims]\nrevision = {base}\n[port]\npatch = shared-engine.patch\ntree = {tree}\n")
        (engine / "shared-engine.patch").write_text(git(self.reims, "diff", "--cached") + "\n")
        (engine / "probe").mkdir()
        (engine / "probe/run.sh").touch()
        for path in ("LICENSE", "NOTICE", "native/guest-engine/README.md", "native/guest-engine/build.sh"):
            (repo / path).write_text(path)
        git(repo, "init", "--quiet")
        commit(repo, ".")
        (engine / ".secrets").touch()

    def invoke(self):
        return subprocess.run([self.script, self.reims, self.out], text=True, capture_output=True)

    def test_archives_only_locked_sources_and_notices(self):
        result = self.invoke()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual([self.asset], list(self.out.iterdir()))
        with tarfile.open(self.asset) as archive:
            self.assertEqual(b"patched", archive.extractfile("sources/reims/adapter.c").read())
            for path in ("dtc/libfdt/fdt.c", "keycodemapdb/data/keymaps.csv"):
                name = Path(path).parts[0]
                self.assertEqual(name.encode(), archive.extractfile("sources/reims/subprojects/" + path).read())
                self.assertIn(f"sources/reims/subprojects/{name}/.gitattributes", archive.getnames())
            for path in ("LICENSE", "NOTICE", "README", "reims/COPYING", "native/guest-engine/README.md",
                         "native/guest-engine/sources.ini", "native/guest-engine/shared-engine.patch",
                         "native/guest-engine/probe/run.sh", "native/guest-engine/release/sources.sh"):
                self.assertIn("sources/" + path, archive.getnames())
            for name in archive.getnames():
                self.assertTrue({".git", ".secrets", "cache"}.isdisjoint(Path(name).parts))

    def test_rejects_untracked_release_identity(self):
        git(self.repo, "rm", "--cached", "native/guest-engine/release/engine.properties")
        commit(self.repo, "NOTICE")
        self.assertIn("engine.properties", self.invoke().stderr)
        self.assertFalse(self.asset.exists())

    def test_rejects_changed_sources_and_keeps_existing_assets(self):
        source = self.reims / "subprojects/dtc/README.license"
        source.write_text("modified")
        self.assertIn("differs from the pinned inputs", self.invoke().stderr)
        self.assertFalse(self.asset.exists())
        source.write_text("dtc")
        self.asset.write_text("keep")
        self.assertNotEqual(0, self.invoke().returncode)
        self.assertEqual("keep", self.asset.read_text())
