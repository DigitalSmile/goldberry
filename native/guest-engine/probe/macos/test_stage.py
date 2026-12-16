"""Test private dylib staging with text fixtures in place of Mach-O files."""

from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from stage import ENGINES, inspect, stage


def listing(identity, dependencies=(), rpaths=()):
    lines = ["Mach header", "MH_MAGIC_64 ARM64 ALL 0x00 DYLIB 12 1200 NOUNDEFS"]
    commands = [("LC_ID_DYLIB", identity)]
    commands.extend(("LC_LOAD_DYLIB", str(path)) for path in dependencies)
    commands.extend(("LC_RPATH", str(path)) for path in rpaths)
    for index, (kind, value) in enumerate(commands):
        field = "path" if kind == "LC_RPATH" else "name"
        lines.extend([f"Load command {index}", f"     cmd {kind}", " cmdsize 96", f"    {field} {value} (offset 24)"])
    return "\n".join(lines) + "\n"


class StageTest(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name).resolve()
        self.app = self.root / "Engine app"
        self.app.mkdir()
        self.engine = self.app / ENGINES[0]
        for name in ENGINES:
            (self.app / name).write_text(listing("@rpath/" + name))
        read = patch("stage.subprocess.check_output", side_effect=self.otool)
        edit = patch("stage.subprocess.run", side_effect=self.install_name_tool)
        read.start()
        self.edit = edit.start()
        self.addCleanup(read.stop)
        self.addCleanup(edit.stop)

    def otool(self, command, *, text):
        self.assertTrue(text)
        self.assertEqual(["otool", "-arch", "all", "-hvl"], command[:-1])
        return command[-1].read_text()

    def install_name_tool(self, command, *, check):
        self.assertTrue(check)
        self.assertEqual(["install_name_tool", "-id"], command[:2])
        path = command[-1]
        self.assertEqual(self.app, path.parent)
        _, deps, rpaths = inspect(path)
        options = iter(command[3:-1])
        for option in options:
            if option == "-delete_rpath":
                rpaths.remove(next(options))
            else:
                self.assertEqual("-change", option)
                index = deps.index(next(options))
                deps[index] = next(options)
        path.write_text(listing(command[2], deps, rpaths))

    def test_transitive_cycle_and_alias_are_private_and_system_paths_are_unchanged(self):
        brew = self.root / "Homebrew libraries"
        brew.mkdir()
        glib = brew / "libglib.dylib"
        pcre = brew / "libpcre2.dylib"
        alias = self.root / glib.name
        alias.symlink_to(glib)
        glib.write_text(listing(glib, ["@loader_path/libpcre2.dylib"]))
        pcre.write_text(listing(pcre, [alias]))
        systems = ["/usr/lib/libSystem.B.dylib", "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation"]
        self.engine.write_text(listing(self.engine, ["@rpath/libglib.dylib", *systems], [brew]))
        (self.app / ENGINES[1]).write_text(listing("old", [alias]))
        stage(self.app)
        self.assertEqual(5, self.edit.call_count)
        self.assertEqual((f"@loader_path/{self.engine.name}", ["@loader_path/libglib.dylib", *systems], []),
                         inspect(self.engine))
        self.assertEqual(["@loader_path/libpcre2.dylib"], inspect(self.app / glib.name)[1])
        self.assertEqual(["@loader_path/libglib.dylib"], inspect(self.app / pcre.name)[1])
        self.assertEqual(listing(pcre, [alias]), pcre.read_text())

    def test_colliding_sources_are_rejected_before_any_edit(self):
        files = [self.root / directory / "libsame.dylib" for directory in ("one", "two")]
        for path in files:
            path.parent.mkdir()
            path.write_text(listing(path))
        self.engine.write_text(listing("old", files))
        with self.assertRaisesRegex(ValueError, "collision"):
            stage(self.app)
        self.engine.write_text(listing("old", ["@rpath/libsame.dylib"], [path.parent for path in files]))
        with self.assertRaisesRegex(ValueError, "ambiguous"):
            stage(self.app)
        self.edit.assert_not_called()

    def test_unsupported_or_missing_inputs_are_rejected(self):
        dylib = listing("old")
        for invalid in (dylib + dylib, dylib.replace("ARM64", "X86_64"), "no load commands",
                        listing("old", ["@rpath/absent.dylib"]), listing("old", ["@executable_path/lib.dylib"]),
                        listing("old", ["librelative.dylib"]), listing("old", [self.root / "absent.dylib"])):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                self.engine.write_text(invalid)
                stage(self.app)
        self.edit.assert_not_called()

    def test_an_engine_must_be_a_private_copy(self):
        self.engine.unlink()
        with self.assertRaises(ValueError):
            stage(self.app)
        self.engine.symlink_to(self.app / ENGINES[1])
        with self.assertRaises(ValueError):
            stage(self.app)
        self.edit.assert_not_called()

    def test_an_ignored_rewrite_fails_the_post_check(self):
        self.edit.side_effect = None
        with self.assertRaisesRegex(ValueError, "after relocating"):
            stage(self.app)
