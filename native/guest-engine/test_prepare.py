"""Exercise the source lock and port with small, local Git repositories."""

import os
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from prepare import MANIFEST, check, checkout, git, prepare, read_config


def commit(directory, *paths):
    git(directory, "add", *paths)
    git(directory, "-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid",
        "commit", "--quiet", "--no-gpg-sign", "-m", "fixture")
    return git(directory, "rev-parse", "HEAD")


class SourceTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.destination = self.root / "new checkout"

    def test_lock_uses_exact_revisions_and_a_parseable_patch(self):
        lock = read_config(MANIFEST)
        for value in [lock["reims"]["revision"], lock["port"]["tree"],
                      *(lock["utm"][key] for key in ("revision", "system", "plugins", "image", "rcu"))]:
            self.assertRegex(value, r"^[0-9a-f]{40}$")
        changes = git(self.root, "apply", "--numstat", MANIFEST.parent / lock["port"]["patch"])
        self.assertIn("meson.build", changes)

    def test_rejects_floating_revision_before_checkout(self):
        with self.assertRaisesRegex(ValueError, "full Git commit"):
            checkout(self.destination, {"revision": "main"}, self.root)
        self.assertFalse(self.destination.exists())

    def test_never_reuses_an_existing_directory(self):
        self.destination.mkdir()
        with self.assertRaises(FileExistsError):
            prepare(self.destination, self.root / "absent")

    def test_git_never_uses_the_callers_repository_or_index(self):
        elsewhere = self.root / "elsewhere"
        with patch.dict(os.environ, GIT_DIR=str(elsewhere), GIT_INDEX_FILE=str(elsewhere / "index")):
            git(self.root, "init", "--quiet")
            git(self.root, "read-tree", "--empty")
        self.assertFalse(elsewhere.exists())
        self.assertTrue((self.root / ".git/index").is_file())

    def test_pins_all_three_checkouts_and_verifies_the_complete_tree(self):
        source = self.root / "upstream"
        wraps = source / "subprojects"
        wraps.mkdir(parents=True)
        (wraps / ".gitignore").write_text("dtc/\nkeycodemapdb/\n")
        git(source, "init", "--quiet", "--object-format=sha1")
        for name in ("dtc", "keycodemapdb"):
            project = wraps / name
            project.mkdir()
            git(project, "init", "--quiet", "--object-format=sha1")
            (project / "data").write_text(name)
            revision = commit(project, "data")
            (project / "data").write_text("newer")
            commit(project, "data")
            (wraps / f"{name}.wrap").write_text(f"[wrap-git]\nrevision = {revision}\n")
        build = source / "meson.build"
        build.write_text("original\n")
        base = commit(source, "meson.build", "subprojects/*.wrap", "subprojects/.gitignore")
        build.write_text("shared\n")
        patch = self.root / "port.patch"
        patch.write_text(git(source, "diff") + "\n")
        commit(source, "meson.build")
        tree = git(source, "write-tree")
        build.write_text("uncommitted")
        manifest = self.root / "sources.ini"
        manifest.write_text(f"[reims]\nrevision = {base}\n[port]\npatch = port.patch\ntree = {tree}\n")

        prepare(self.destination, source, manifest)
        check(self.destination, manifest)
        self.assertEqual(base, git(self.destination, "rev-parse", "HEAD"))
        self.assertEqual("shared\n", (self.destination / "meson.build").read_text())
        self.assertEqual("uncommitted", build.read_text())
        for name in ("dtc", "keycodemapdb"):
            self.assertEqual(name, (self.destination / "subprojects" / name / "data").read_text())

        dependency = self.destination / "subprojects" / "dtc"
        (dependency / "data").write_text("edited")
        with self.assertRaisesRegex(ValueError, "dtc differs"):
            check(self.destination, manifest)
        commit(dependency, "data")
        with self.assertRaisesRegex(ValueError, "Expected commit"):
            check(self.destination, manifest)
        (self.destination / "meson.build").write_text("edited")
        with self.assertRaisesRegex(ValueError, "Source tree"):
            check(self.destination, manifest)

        patch.write_text(patch.read_text().replace("+shared", "+changed"))
        with self.assertRaisesRegex(ValueError, "Patched tree"):
            prepare(self.root / "changed", source, manifest)
