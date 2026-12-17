"""Compile the actual port with a stand-in QEMU entry point, without a checkout."""

import os
from pathlib import Path
import shlex
import subprocess
from tempfile import TemporaryDirectory
import unittest


class AdapterTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        temporary = TemporaryDirectory()
        cls.addClassCleanup(temporary.cleanup)
        cls.root = Path(temporary.name)
        patch = Path(__file__).resolve().with_name("shared-engine.patch")
        subprocess.run(["git", "apply", "--include=goldberry-engine.[ch]", patch],
                       cwd=cls.root, check=True)
        cls.probe = cls.compile_probe("img", 1)

    @classmethod
    def compile_probe(cls, name, expected, *defines):
        probe = cls.root / name
        flags = subprocess.check_output(["pkg-config", "--cflags", "--libs", "glib-2.0"], text=True)
        subprocess.run([os.environ.get("CC", "cc"), "-std=gnu11", "-Wall", "-Werror",
                        f"-DEXPECTED={expected}", *defines, "-x", "c", "-", "-o", probe, *shlex.split(flags)],
                       cwd=cls.root, check=True, text=True, input="""
#define main qemu_main
#include "goldberry-engine.c"
#undef main

int qemu_main(int argc, char **argv) {
    return 23;
}

int main(int argc, char **argv) {
    if (gb_engine_abi_version() != 1 || gb_engine_capabilities() != EXPECTED) {
        return 1;
    }
    int32_t status = gb_engine_run(argc - 1, argv + 1);
    if (gb_engine_run(argc - 1, argv + 1) != -2) {
        return 2;
    }
    return status == -1 ? 42 : status;
}
""")
        return probe

    def test_system_features_follow_generated_headers(self):
        for name, target, devices, mask in (
                ("pc", "TARGET_X86_64", "", 2 | 8),
                ("arm", "TARGET_AARCH64", "CONFIG_VMAPPLE", 4 | 8 | 32),
                ("hvf", "TARGET_AARCH64 CONFIG_HVF", "CONFIG_VMAPPLE", 4 | 8 | 16 | 32)):
            with self.subTest(name=name):
                for header, options in (("target.h", target + " CONFIG_TCG"), ("devices.h", devices)):
                    (self.root / header).write_text("".join(f"#define {opt} 1\n" for opt in options.split()))
                probe = self.compile_probe(name, mask, '-DCONFIG_TARGET="target.h"', '-DCONFIG_DEVICES="devices.h"')
                self.assertEqual(23, subprocess.run([probe, name]).returncode)

    def test_accepts_exact_limits_and_rejects_reentry(self):
        for args in (["img", "", "λ"], ["a"] * 256, ["a" * 65535]):
            self.assertEqual(23, subprocess.run([self.probe, *args]).returncode)

    def test_rejects_invalid_argv_before_entering_qemu(self):
        for args in ([], [""], ["a"] * 257, ["a" * 65534, "a"], ["img", b"\xff"]):
            self.assertEqual(42, subprocess.run([self.probe, *args]).returncode)
