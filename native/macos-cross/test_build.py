import os
from pathlib import Path
import shutil
import struct
import subprocess
import tempfile
import unittest

from build import HERE, MAIN, require_arm64
from emit import DARWIN, LINUX, emit


class CounterKitTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix="Goldberry test ")
        self.addCleanup(tmp.cleanup)
        self.kit = Path(tmp.name)
        self.bin = self.kit / "jdk/bin"
        self.bin.mkdir(parents=True)
        self.env = dict(os.environ, JAVA_HOME=str(self.bin.parent),
                        GRAALVM_HOME=str(self.bin.parent),
                        PATH=str(self.bin) + os.pathsep + os.environ["PATH"])
        self.contents = self.kit / "Counter.app/Contents"
        (self.contents / "MacOS").mkdir(parents=True)
        (self.contents / "Resources/modules").mkdir(parents=True)
        (self.contents / "Info.plist").touch()

    def tool(self, name, script):
        path = self.bin / name
        path.write_text("#!/bin/sh\n" + script + "\n")
        path.chmod(0o755)

    def test_mach_o_rejects_another_cpu_or_file_type(self):
        for cpu, kind in ((0x1000007, 1), (0x100000C, 6)):
            with self.assertRaises(ValueError):
                require_arm64(struct.pack("<II4xI16x", 0xFEEDFACF, cpu, kind), 1)
        with self.assertRaises(ValueError):
            require_arm64(b"not an object", 1)

    def test_cross_compiled_entry_point(self):
        obj = self.kit / "launcher.o"
        emit(DARWIN, obj)
        data = obj.read_bytes()
        require_arm64(data, 1)
        self.assertIn(b"_run_main\x00", data)

    def test_control_launcher_matches_the_linux_builder_cpu(self):
        for arch, machine in (("x86_64", 62), ("aarch64", 183)):
            with self.subTest(arch=arch):
                obj = self.kit / f"launcher-{arch}.o"
                emit(LINUX[arch], obj)
                data = obj.read_bytes()
                self.assertEqual(b"\x7fELF\x02\x01", data[:6])
                self.assertEqual((1, machine), struct.unpack_from("<HH", data, 16))

    def test_jvm_launch_preserves_paths_and_arguments(self):
        self.tool("java", """printf '%s\\n' "$@" """)
        exe = shutil.copy2(HERE / "Counter", self.contents / "MacOS")
        args = subprocess.check_output([exe, "--smoke", "two words"], env=self.env,
                                       text=True).splitlines()
        self.assertEqual("-XstartOnFirstThread", args[0])
        self.assertIn("--enable-native-access=dev.goldberry.natives", args)
        self.assertEqual(str(self.contents / "Resources/modules"), args[args.index("--module-path") + 1])
        self.assertEqual([MAIN, "--smoke", "two words"], args[-3:])

    def test_wrong_architecture_cannot_publish_native_bundle(self):
        self.tool("uname", 'echo "Darwin arm64"')
        self.tool("xcrun", """printf '%s\\n' "$@"; exit 42""")
        self.tool("native-image", "exit 99")
        script = shutil.copy2(HERE / "native-build.sh", self.kit)
        result = subprocess.run([script], env=self.env, capture_output=True, text=True)
        self.assertEqual(42, result.returncode, result.stderr)
        self.assertEqual(["lipo", str(self.kit / "launcher.o"), "-verify_arch", "arm64"],
                         result.stdout.splitlines())
        self.assertFalse((self.kit / "Counter Native.app").exists())
        self.assertFalse(list(self.kit.glob(".native.*")))

    def test_lts_compiler_stops_before_image_analysis(self):
        self.tool("native-image", 'test "$1" = --version || exit 99; echo "native-image 25.0.2"')
        self.tool("javap", 'echo "// String linkToStatic"')
        builder = self.bin.parent / "lib/svm/builder/svm.jar"
        builder.parent.mkdir(parents=True)
        builder.touch()
        script = shutil.copy2(HERE / "native-build.sh", self.kit)
        for arch in LINUX:
            with self.subTest(arch=arch):
                self.tool("uname", f'echo "Linux {arch}"')
                result = subprocess.run([script, "--linux-control"], env=self.env,
                                        capture_output=True, text=True)
                self.assertEqual(1, result.returncode)
                self.assertIn("linkToNative", result.stderr)
                self.assertIn("GRAALVM_HOME", result.stderr)
                self.assertFalse(list(self.kit.glob(".native.*")))

    def test_mac_build_uses_installed_compiler_with_or_without_ci_flag(self):
        self.tool("uname", 'echo "Darwin arm64"')
        self.tool("xcrun", "exit 0")
        for name in ("curl", "wget"):
            self.tool(name, ': > "$JAVA_HOME/download"; exit 99')
        self.tool("native-image", """
            test "$1" = --version || exit 99
            test "$JAVA_HOME/bin/native-image" = "$0" || exit 98
            test "$GRAALVM_HOME" = "$JAVA_HOME" || exit 97
            exit 47
        """)
        (self.bin.parent / "release").write_text('GRAALVM_VERSION="25.6.5.1"\n')
        script = shutil.copy2(HERE / "native-build.sh", self.kit)
        for flags in ([], ["--use-ci-graalvm"]):
            with self.subTest(flags=flags):
                result = subprocess.run([script, *flags], env=self.env,
                                        capture_output=True, text=True)
                self.assertEqual(47, result.returncode, result.stderr)
                self.assertIn(str(self.bin / "native-image"), result.stdout)
                self.assertFalse((self.bin.parent / "download").exists())
                self.assertFalse(list(self.kit.glob(".native.*")))

    def test_ci_flag_rejects_incompatible_local_compiler_before_build(self):
        self.tool("uname", 'echo "Darwin arm64"')
        for name in ("curl", "wget", "native-image", "xcrun"):
            self.tool(name, "exit 99")
        (self.bin.parent / "release").write_text('GRAALVM_VERSION="25.0.2"\n')
        script = shutil.copy2(HERE / "native-build.sh", self.kit)
        result = subprocess.run([script, "--use-ci-graalvm"], env=self.env,
                                capture_output=True, text=True)
        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("25i6", result.stderr)
        self.assertIn("GRAALVM_HOME", result.stderr)

    def test_probe_follows_path_symlink_to_local_jdk(self):
        tools = self.kit / "tools"
        tools.mkdir()
        (tools / "native-image").symlink_to("../jdk/bin/native-image")
        (self.bin.parent / "release").touch()
        self.tool("native-image", 'echo "$GRAALVM_HOME"; echo "$1"')
        del self.env["GRAALVM_HOME"], self.env["JAVA_HOME"]
        self.env["PATH"] = str(tools) + os.pathsep + os.defpath
        script = shutil.copy2(HERE / "native-build.sh", self.kit)
        result = subprocess.run([script, "--probe"], env=self.env,
                                capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual([str(self.bin.parent), "--target=darwin-aarch64"],
                         result.stdout.splitlines())

    def test_mac_control_builds_the_same_smoke_entry_as_the_cross_build(self):
        self.tool("uname", 'echo "Darwin arm64"')
        self.tool("native-image", """printf '%s\\n' "$@" """)
        script = shutil.copy2(HERE / "native-build.sh", self.kit)
        args = subprocess.check_output([script, "--probe"], env=self.env, text=True).splitlines()
        self.assertEqual(args[args.index("--module") + 1], "com.example.hello/com.example.hello.DarwinCounter")


if __name__ == "__main__":
    unittest.main()
