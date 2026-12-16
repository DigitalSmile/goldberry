"""Exercise both host branches of build.sh with local tool fixtures."""

import os
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory
import unittest


class BuildTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name).resolve()
        self.reims = self.root / "reims"
        self.reims.mkdir()
        self.build = self.root / "build"
        self.script = shutil.copy2(Path(__file__).with_name("build.sh"), self.root)
        (self.root / "prepare.py").write_text(
            'import sys\nassert sys.argv[1] == "--check"\n'
            'assert sys.argv[2] == ' + repr(str(self.reims)) + '\n')
        self.tool("uname", 'if [ "$1" = -s ]; then echo "$OS"; else echo "$CPU"; fi')
        self.tool("reims/configure", """
            echo "$@" > config.args
            echo '#define CONFIG_TCG 1' > x86_64-softmmu-config-target.h
            cp x86_64-softmmu-config-target.h aarch64-softmmu-config-target.h
            if [ "$OS" = Darwin ] && [ "$FAULT" != hvf ]; then
                echo '#define CONFIG_HVF 1' >> aarch64-softmmu-config-target.h
            fi
        """)
        self.tool("ninja", 'echo "$@" > ninja.args')
        self.tool("lipo", '[ "$2 $3" = "-verify_arch arm64" ]')
        self.tool("otool", 'if [ "$FAULT" != framework ]; then echo /Hypervisor.framework/Hypervisor; fi')
        self.tool("nm", """
            if [ "$OS" = Darwin ]; then echo _main; else echo main; fi
            if [ "$FAULT" = export ]; then echo qemu_init; fi
        """)

    def tool(self, name, commands):
        tool = self.root / name
        tool.write_text("#!/bin/sh\nset -eu\n" + commands + "\n")
        tool.chmod(0o755)

    def invoke(self, host="Darwin", cpu="arm64", fault="", output=None):
        env = dict(os.environ, OS=host, CPU=cpu, FAULT=fault, JOBS="2",
                   PATH=f"{self.root}{os.pathsep}{os.environ['PATH']}")
        return subprocess.run([self.script, self.reims, output or self.build],
                              env=env, text=True, capture_output=True)

    def test_linux_uses_tcg_only(self):
        result = self.invoke("Linux", "x86_64")
        self.assertEqual(0, result.returncode, result.stderr)
        options = (self.build / "config.args").read_text().split()
        self.assertIn("--disable-hvf", options)
        self.assertIn("--enable-tcg", options)
        self.assertIn("--disable-download", options)
        self.assertIn("libqemu-system-x86_64.so", (self.build / "ninja.args").read_text())

    def test_apple_silicon_requires_hvf_and_tcg(self):
        result = self.invoke()
        self.assertEqual(0, result.returncode, result.stderr)
        options = (self.build / "config.args").read_text().split()
        self.assertIn("--enable-hvf", options)
        self.assertIn("--enable-tcg", options)
        self.assertEqual(["-j", "2", "libqemu-img.dylib", "libqemu-system-x86_64.dylib",
                          "libqemu-system-aarch64.dylib"], (self.build / "ninja.args").read_text().split())

    def test_missing_hvf_or_unexpected_exports_fail_the_build(self):
        for fault, message in (("hvf", "Missing HVF"), ("framework", "Hypervisor.framework"),
                               ("export", "Expected only _main")):
            with self.subTest(fault=fault):
                result = self.invoke(fault=fault, output=self.root / fault)
                self.assertNotEqual(0, result.returncode)
                self.assertIn(message, result.stderr)

    def test_refuses_translated_shell_and_overlapping_directories(self):
        self.assertIn("Unsupported host", self.invoke(cpu="x86_64").stderr)
        inside = self.reims / "build"
        self.assertIn("outside", self.invoke(output=inside).stderr)
        self.assertFalse(inside.exists())
        self.build.mkdir()
        (self.build / "keep").touch()
        self.assertIn("empty directory", self.invoke().stderr)
        self.assertFalse((self.build / "config.args").exists())
