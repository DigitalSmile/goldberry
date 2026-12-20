from hashlib import sha256
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from zipfile import ZipFile


class AbiExportTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix="Counter ABI ")
        self.addCleanup(tmp.cleanup)
        self.kit = Path(tmp.name)
        self.script = shutil.copy2(Path(__file__).with_name("native-build.sh"), self.kit)
        (self.kit / "cross").mkdir()
        shutil.copy2(Path(__file__).with_name("compatibility.py"), self.kit / "cross")
        self.output = self.kit / "Darwin-arm64-25i6.zip"
        self.jdk = self.kit / "graalvm.jdk/Contents/Home"
        (self.jdk / "bin").mkdir(parents=True)
        (self.jdk / "release").write_text('GRAALVM_VERSION="25.6.5.1"\nJAVA_VERSION="25.0.5.1"\n'
                                          'IMPLEMENTOR="GraalVM Community"\nOS_ARCH="aarch64"\nOS_NAME="Darwin"\n')
        manifest = shutil.copy2(Path(__file__).with_name("target-files.txt"), self.kit)
        self.targets = Path(manifest).read_text().splitlines()
        for name in self.targets:
            if name != "release":
                path = self.jdk / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(name.encode())
        self.cache = self.kit / "fixture"
        self.cache.mkdir()
        self.tools = self.kit / "tools"
        self.tools.mkdir()
        self.env = dict(os.environ, JAVA_HOME=str(self.jdk), GRAALVM_HOME=str(self.jdk),
                        PATH=str(self.tools) + os.pathsep + os.defpath, FIXTURE=str(self.cache))
        self.tool("uname", 'echo "Darwin arm64"')
        for name in ("curl", "wget"):
            self.tool(name, ': > "$FIXTURE/download"; exit 99')
        self.tool("javac", 'test "$1" = Probe.java && touch Probe.class', self.jdk / "bin")
        self.tool("native-image", """
            if [ "$1" = --version ]; then echo 'native-image 25i6'; exit 0; fi
            test -f Probe.class
            for arg in "$@"; do
                case "$arg" in
                    -H:CAPCacheDir=*) cache=${arg#*=} ;;
                    -H:QueryCodeDir=*) queries=${arg#*=} ;;
                    -H:+NewCAPCache) new=yes ;;
                    -H:+ExitAfterCAPCache) stop=yes ;;
                esac
            done
            test "$new" = yes && test "$stop" = yes
            test "$cache" = "$PWD/cache"
            cp -R "$FIXTURE" "$cache"
            for file in "$cache"/*Directives.cap; do
                stem=$(basename "$file" .cap)
                echo "#include \\"$JAVA_HOME/include/jni.h\\"" > "$queries/$stem.c"
            done
            echo 'Exiting image generation because of -H:+ExitAfterCAPCache'
        """, self.jdk / "bin")
        self.files = {name + "Directives.cap": name.encode() for name in (
            "AArch64LibCHelper", "AMD64LibCHelper", "Builtin", "JNIHeader",
            "Locale", "RISCV64LibCHelper")}
        self.files["DarwinDirectives.cap"] = b""
        self.files["PosixDirectives.cap"] = (
            b":ConstantInfo:MAP_JIT:PropertyInfo:value=2048\n"
            b":StructInfo:struct___darwin_mcontext64:PropertyInfo:size=808\n")
        for name, data in self.files.items():
            (self.cache / name).write_bytes(data)
        (self.cache / "unused.cap").write_bytes(b"unrelated")

    def tool(self, name, script, directory=None):
        path = (directory or self.tools) / name
        path.write_text("#!/bin/sh\nset -eu\n" + script + "\n")
        path.chmod(0o755)

    def export(self, mode="--export-abi"):
        (self.cache / "download").unlink(missing_ok=True)
        result = subprocess.run([self.script, mode], env=self.env, text=True,
                                capture_output=True, timeout=15)
        self.assertFalse(list(self.kit.glob(".native.*")))
        self.assertFalse((self.cache / "download").exists(), "Attempted to download GraalVM")
        return result

    def test_local_archive_contains_only_probe_data_and_verified_digests(self):
        result = self.export()
        self.assertEqual(0, result.returncode, result.stderr)
        with ZipFile(self.output) as archive:
            self.assertCountEqual(archive.namelist(), [*self.files, "SHA256SUMS", "TARGET.sha256", "QUERIES.sha256"])
            digest = sha256(b'#include "$JAVA_HOME/include/jni.h"\n').hexdigest()
            self.assertCountEqual(archive.read("QUERIES.sha256").decode().splitlines(),
                                  [f"{digest}  {name}" for name in self.files])
            for name, data in self.files.items():
                self.assertEqual(data, archive.read(name))
            expected = [f"{sha256(data).hexdigest()}  {name}" for name, data in self.files.items()]
            self.assertCountEqual(archive.read("SHA256SUMS").decode().splitlines(), expected)
            target = [f"{sha256((self.jdk / name).read_bytes()).hexdigest()}  {name}" for name in self.targets]
            self.assertEqual(archive.read("TARGET.sha256").decode().splitlines(), target)

    def test_both_export_modes_prefer_graalvm_home_over_java_home_and_path(self):
        self.env["JAVA_HOME"] = str(self.kit / "other")
        other = self.kit / "other/bin"
        other.mkdir(parents=True)
        for name in ("javac", "native-image"):
            self.tool(name, "exit 97", other)
            self.tool(name, "exit 98")
        for mode in ("--export-abi", "--export-abi-local"):
            with self.subTest(mode=mode):
                result = self.export(mode)
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertTrue(self.output.is_file())
                self.output.unlink()

    def test_mac_bundle_root_resolves_to_contents_home(self):
        self.env["GRAALVM_HOME"] = str(self.jdk.parents[1])
        del self.env["JAVA_HOME"]
        result = self.export()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue(self.output.is_file())

    def test_java_home_supplies_both_tools_when_graalvm_home_is_unset(self):
        del self.env["GRAALVM_HOME"]
        self.tool("javac", "exit 98")
        self.tool("native-image", "exit 98")
        result = self.export()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue(self.output.is_file())

    def test_path_lookup_uses_javac_beside_native_image(self):
        del self.env["GRAALVM_HOME"], self.env["JAVA_HOME"]
        self.tool("javac", "exit 98")
        self.env["PATH"] = os.pathsep.join((str(self.tools), str(self.jdk / "bin"), os.defpath))
        result = self.export()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue(self.output.is_file())

    def test_missing_compiler_fails_offline_with_setup_hint(self):
        del self.env["GRAALVM_HOME"], self.env["JAVA_HOME"]
        self.env["PATH"] = str(self.tools)
        for name in ("dirname", "mktemp", "rm", "grep"):
            (self.tools / name).symlink_to(shutil.which(name))
        result = self.export()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("GRAALVM_HOME", result.stderr)
        self.assertFalse(self.output.exists())

    def test_incomplete_or_non_darwin_inputs_never_publish(self):
        for name, replacement in (("DarwinDirectives.cap", None), ("BuiltinDirectives.cap", b""),
                                  ("PosixDirectives.cap", b"Linux")):
            with self.subTest(name=name):
                path = self.cache / name
                if replacement is None:
                    path.unlink()
                else:
                    path.write_bytes(replacement)
                self.assertNotEqual(0, self.export().returncode)
                self.assertFalse(self.output.exists())
                path.write_bytes(self.files[name])

    def test_rejects_intel_mac(self):
        self.tool("uname", 'echo "Darwin x86_64"')
        result = self.export("--export-abi")
        self.assertIn("Apple Silicon", result.stderr)
        self.assertNotEqual(0, result.returncode)
        self.assertFalse(self.output.exists())

    def test_other_community_jdk_25_exports_its_own_version_and_new_queries(self):
        release = self.jdk / "release"
        release.write_text(release.read_text().replace("25.6.5.1", "25.4.4.1.1"))
        extra = self.cache / "AdditionalDirectives.cap"
        extra.write_bytes(b"measurement")
        result = self.export()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertFalse(self.output.exists())
        with ZipFile(self.kit / "Darwin-arm64-25.4.4.1.1.zip") as archive:
            self.assertEqual(archive.read(extra.name), extra.read_bytes())
            expected = f"{sha256(extra.read_bytes()).hexdigest()}  {extra.name}"
            self.assertIn(expected, archive.read("SHA256SUMS").decode().splitlines())
            self.assertIn(f"{sha256(release.read_bytes()).hexdigest()}  release",
                          archive.read("TARGET.sha256").decode().splitlines())

    def test_rejects_wrong_or_malformed_release(self):
        release = self.jdk / "release"
        original = release.read_text()
        for before, after in (("25.6.5.1", "25.6x5.1"), ("25.6.5.1", "25..6"), ("25.6.5.1", "25"),
                              ("25.0.5.1", "26"),
                              ("GraalVM Community", "other"), ("Darwin", "Linux"), ("aarch64", "x86_64")):
            with self.subTest(value=after):
                release.write_text(original.replace(before, after))
                result = self.export()
                self.assertNotEqual(0, result.returncode)
                self.assertFalse(list(self.kit.glob("*.zip")))

    def test_missing_target_file_never_publishes(self):
        (self.jdk / "jmods/java.base.jmod").unlink()
        result = self.export()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("java.base.jmod", result.stderr)
        self.assertFalse(self.output.exists())

    def test_existing_export_survives(self):
        self.output.write_bytes(b"previous")
        result = self.export()
        self.assertNotEqual(0, result.returncode)
        self.assertEqual(b"previous", self.output.read_bytes())


if __name__ == "__main__":
    unittest.main()
