"""Exercise the supported hosts of build.sh with local tool fixtures."""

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
            if [ "$FAULT" != nettle ]; then
                echo '#define CONFIG_NETTLE' > config-host.h
            fi
            if [ "$FAULT" != machine ]; then
                echo '#define CONFIG_VMAPPLE 1' > aarch64-softmmu-config-devices.h
            fi
            echo '#define CONFIG_TCG 1' > x86_64-softmmu-config-target.h
            cp x86_64-softmmu-config-target.h aarch64-softmmu-config-target.h
            if [ "$OS-$CPU" = Linux-x86_64 ] && [ "$FAULT" != kvm ]; then
                echo '#define CONFIG_KVM 1' >> x86_64-softmmu-config-target.h
            fi
            if [ "$FAULT" = arm-kvm ]; then
                echo '#define CONFIG_KVM 1' >> aarch64-softmmu-config-target.h
            fi
            if [ "$OS" = Darwin ] && [ "$FAULT" != hvf ]; then
                echo '#define CONFIG_HVF 1' >> aarch64-softmmu-config-target.h
            fi
        """)
        self.tool("ninja", 'echo "$@" > ninja.args')
        self.tool("lipo", '[ "$2 $3" = "-verify_arch arm64" ]')
        self.tool("otool", 'if [ "$FAULT" != framework ]; then echo /Hypervisor.framework/Hypervisor; fi')
        self.tool("nm", """
            if [ "$OS" = Darwin ]; then prefix=_; else prefix=; fi
            echo "${prefix}gb_engine_run"
            echo "${prefix}gb_engine_abi_version"
            if [ "$FAULT" != missing ]; then echo "${prefix}gb_engine_capabilities"; fi
            if [ "$FAULT" = export ]; then echo "${prefix}main"; fi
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

    def test_linux_x64_requires_kvm_and_tcg(self):
        result = self.invoke("Linux", "x86_64")
        self.assertEqual(0, result.returncode, result.stderr)
        options = (self.build / "config.args").read_text().split()
        self.assertIn("--disable-hvf", options)
        self.assertIn("--enable-kvm", options)
        self.assertIn("-Doptimization=2", options)
        self.assertIn("--enable-nettle", options)
        self.assertIn("--enable-tcg", options)
        self.assertIn("--disable-download", options)
        self.assertIn("libqemu-system-x86_64.so", (self.build / "ninja.args").read_text())

    def test_linux_arm64_uses_tcg_only(self):
        result = self.invoke("Linux", "aarch64")
        self.assertEqual(0, result.returncode, result.stderr)
        options = (self.build / "config.args").read_text().split()
        self.assertIn("--disable-hvf", options)
        self.assertIn("--disable-kvm", options)
        self.assertIn("--enable-tcg", options)

    def test_linux_x64_requires_kvm_only_for_x86_64(self):
        for fault, message in (("kvm", "Missing KVM for x86_64"), ("arm-kvm", "Unexpected KVM for aarch64")):
            with self.subTest(fault=fault):
                output = self.root / fault
                result = self.invoke("Linux", "x86_64", fault, output)
                self.assertNotEqual(0, result.returncode)
                self.assertIn(message, result.stderr)
                self.assertFalse((output / "ninja.args").exists())

    def test_apple_silicon_requires_hvf_and_tcg(self):
        result = self.invoke()
        self.assertEqual(0, result.returncode, result.stderr)
        options = (self.build / "config.args").read_text().split()
        self.assertIn("--enable-hvf", options)
        self.assertIn("--disable-kvm", options)
        self.assertIn("--enable-nettle", options)
        self.assertIn("--enable-tcg", options)
        self.assertEqual(["-j", "2", "libqemu-img.dylib", "libqemu-system-x86_64.dylib",
                          "libqemu-system-aarch64.dylib"], (self.build / "ninja.args").read_text().split())

    def test_requires_vmapple_and_its_aes_provider_before_linking(self):
        for fault, message in (("nettle", "Missing Nettle"), ("machine", "Missing VMApple")):
            with self.subTest(fault=fault):
                output = self.root / fault
                result = self.invoke("Linux", "x86_64", fault, output)
                self.assertNotEqual(0, result.returncode)
                self.assertIn(message, result.stderr)
                self.assertFalse((output / "ninja.args").exists())

    def test_missing_hvf_fails_the_build(self):
        for fault, message in (("hvf", "Missing HVF"), ("framework", "Hypervisor.framework")):
            with self.subTest(fault=fault):
                result = self.invoke(fault=fault, output=self.root / fault)
                self.assertNotEqual(0, result.returncode)
                self.assertIn(message, result.stderr)

    def test_adapter_rejects_missing_functions_and_leaked_main(self):
        for host, cpu in (("Linux", "x86_64"), ("Darwin", "arm64")):
            for fault in ("missing", "export"):
                with self.subTest(host=host, fault=fault):
                    result = self.invoke(host, cpu, fault, self.root / (host + fault))
                    self.assertNotEqual(0, result.returncode)
                    self.assertIn("Expected only the Goldberry adapter ABI", result.stderr)

    def test_refuses_translated_shell_and_overlapping_directories(self):
        self.assertIn("Unsupported host", self.invoke(cpu="x86_64").stderr)
        inside = self.reims / "build"
        self.assertIn("outside", self.invoke(output=inside).stderr)
        self.assertFalse(inside.exists())
        self.build.mkdir()
        (self.build / "keep").touch()
        self.assertIn("empty directory", self.invoke().stderr)
        self.assertFalse((self.build / "config.args").exists())
