"""Check restore source selection and the Cargo invocation without a network or Rust."""

import os
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from build_restore import build_restore
from prepare import git
from test_prepare import commit


class RestoreBuildTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name).resolve()
        self.source = self.root / "upstream"
        self.source.mkdir()
        git(self.source, "init", "--quiet", "--object-format=sha1")
        self.destination = self.root / "new checkout"
        self.args = self.root / "cargo.args"
        cargo = self.root / "cargo"
        cargo.write_text("""#!/bin/sh
set -eu
printf '%s\\n' "$@" > "$CALL"
test -z "${REIMS_VGPU_VERSION:-}"
test "$CARGO_TARGET_DIR" = "$(dirname "$5")/target"
test "$PWD" != "$CHECKOUT"
""")
        cargo.chmod(0o755)

    def build(self, revision, local=None):
        manifest = self.root / "sources.ini"
        manifest.write_text(
            f"[restore]\nurl = {self.source if local is None else 'unused'}\nrevision = {revision}\n"
            f"[reims]\nrevision = {'a' * 40}\n")
        with patch.dict(os.environ, PATH=f"{self.root}{os.pathsep}{os.environ['PATH']}",
                        CALL=str(self.args), CHECKOUT=str(self.destination), REIMS_VGPU_VERSION="override"):
            build_restore(self.destination, manifest, local)

    def test_builds_only_the_pinned_restore_workspace(self):
        git(self.source, "update-index", "--add", "--cacheinfo", f"160000,{'a' * 40},vendor/qemu")
        (self.source / "Cargo.toml").touch()
        revision = commit(self.source, "Cargo.toml")
        git(self.source, "update-index", "--cacheinfo", f"160000,{'b' * 40},vendor/qemu")
        commit(self.source, "Cargo.toml")
        self.build(revision, local=self.source)
        self.assertEqual(revision, git(self.destination, "rev-parse", "HEAD"))
        manifest = self.destination / "crates" / "reims-restore" / "Cargo.toml"
        self.assertEqual(["build", "--release", "--locked", "--manifest-path", str(manifest)],
                         self.args.read_text().splitlines())

    def test_rejects_a_different_engine_before_invoking_cargo(self):
        git(self.source, "update-index", "--add", "--cacheinfo", f"160000,{'b' * 40},vendor/qemu")
        (self.source / "Cargo.toml").touch()
        with self.assertRaisesRegex(ValueError, "vendor/qemu gitlink"):
            self.build(commit(self.source, "Cargo.toml"))
        self.assertFalse(self.args.exists())

    def test_rejects_a_file_in_place_of_the_gitlink(self):
        (self.source / "vendor").mkdir()
        (self.source / "vendor/qemu").write_text("a" * 40)
        with self.assertRaisesRegex(ValueError, "vendor/qemu gitlink"):
            self.build(commit(self.source, "vendor/qemu"))
        self.assertFalse(self.args.exists())
