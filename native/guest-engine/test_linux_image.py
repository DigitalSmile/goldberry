"""Exercise the offline Linux image recipe with a small fake JDK and Wrapper cache."""

import os
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
from tempfile import TemporaryDirectory
import unittest


@unittest.skipUnless(sys.platform == "linux" and os.uname().machine == "x86_64", "Linux x64 only")
class LinuxImageTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.script = Path(__file__).resolve().parent / "probe/linux/image.sh"
        self.jdk = self.root / "jdk"
        self.cache = self.root / "gradle"
        self.agent = self.root / "agent.jar"
        self.agent.touch()
        self.image = self.root / "initramfs"
        self.jdk.mkdir()
        (self.jdk / "release").write_text('JAVA_VERSION="25.0.4.1.1"\n')

    def build(self, *args):
        return subprocess.run([self.script, self.agent, self.image, *args], capture_output=True, text=True,
                              env=dict(os.environ, JAVA_HOME=str(self.jdk), GRADLE_USER_HOME=str(self.cache)))

    def test_native_requires_the_pinned_toolchain_and_a_fresh_destination(self):
        for mode in ("--native", "--cloud"):
            result = self.build(mode)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("GraalVM Community 25.4.4.1.1", result.stderr)
            self.assertFalse(self.image.exists())
        self.assertEqual(2, self.build("--unknown").returncode)
        self.image.write_text("earlier image")
        self.assertEqual(2, self.build("--native").returncode)
        self.assertEqual("earlier image", self.image.read_text())

    def native_inputs(self):
        with (self.jdk / "release").open("a") as release:
            release.write('IMPLEMENTOR="GraalVM Community"\nGRAALVM_VERSION="25.4.4.1.1"\n'
                          'JAVA_RUNTIME_VERSION="25.0.4.1.1+1-jvmci-25.4-b23"\n'
                          'OS_ARCH="x86_64"\nOS_NAME="Linux"\nLIBC="gnu"\n')
        for directory in ("bin", "conf", "lib", "include", "jmods"):
            (self.jdk / directory).mkdir()
        tool = self.jdk / "bin/native-image"
        tool.touch()
        tool.chmod(0o755)
        properties = self.script.parents[4] / "gradle/wrapper/gradle-wrapper.properties"
        url = next(line for line in properties.read_text().splitlines() if line.startswith("distributionUrl="))
        dist = Path(url).stem
        wrapper = self.cache / "wrapper/dists" / dist / "hash"
        (wrapper / dist.removesuffix("-bin")).mkdir(parents=True)
        (wrapper / (dist + ".zip.ok")).touch()
        (self.cache / "gradle.properties").write_text("private")
        return tool

    @unittest.skipUnless(all(shutil.which(tool) for tool in ("dpkg-query", "gcc", "flock", "tar")),
                         "requires the Linux toolchain")
    def test_cloud_payload_keeps_the_guest_os_and_uses_its_own_cache_entry(self):
        self.native_inputs()
        result = self.build("--cloud")
        self.assertEqual(0, result.returncode, result.stderr)
        payload = Path(result.stdout.strip())
        with tarfile.open(payload) as archive:
            names = set(archive.getnames())
            self.assertTrue({"agent.jar", "jdk/bin/native-image", "usr/bin/gcc", "usr/include/zlib.h"} <= names)
            self.assertTrue(any(n.startswith("home/build/.gradle/wrapper/") and n.endswith(".zip.ok") for n in names))
            self.assertTrue(names.isdisjoint({"init", "bin/busybox", "etc/passwd", "usr/bin/env", "usr/lib/locale",
                                              "usr/lib/x86_64-linux-gnu/libc.so.6", "home/build/.gradle/gradle.properties"}))
        self.assertEqual(result.stdout, self.build("--cloud").stdout)
        payload.chmod(0o600)
        payload.write_bytes(b"incomplete")
        self.assertIn("Damaged native image", self.build("--cloud").stderr)

    @unittest.skipUnless(all(shutil.which(tool) for tool in ("busybox", "cpio", "dpkg-query", "gcc", "flock")),
                         "requires the Linux image build tools")
    def test_native_adds_a_working_compiler_and_omits_user_settings(self):
        tool = self.native_inputs()
        for native in (False, True):
            result = self.build("--native") if native else self.build()
            self.assertEqual(0, result.returncode, result.stderr)
            target = self.root / ("native" if native else "jvm")
            target.mkdir()
            image = Path(result.stdout.strip()) if native else self.image
            with image.open("rb") as stream:
                subprocess.run(["cpio", "--quiet", "-id"], stdin=stream, cwd=target, check=True)
            self.assertFalse((target / "home/build/.gradle/gradle.properties").exists())
            self.assertEqual(native, (target / "usr/bin/gcc").exists())
            self.assertEqual(native, (target / "jdk/jmods").exists())
            if not native:
                image.unlink()
        binary = self.root / "probe"
        subprocess.run([target / "usr/bin/gcc", f"--sysroot={target}", "-x", "c", "-", "-lz", "-o", binary],
                       input="#include <zlib.h>\nint main(void) { return !zlibVersion(); }\n",
                       env=dict(PATH=str(target / "usr/bin")), text=True, check=True)
        subprocess.run([binary], check=True)

        cloud = self.build("--cloud")
        self.assertEqual(0, cloud.returncode, cloud.stderr)
        self.assertNotEqual(image.parent, Path(cloud.stdout.strip()).parent)
        original = image.stat().st_ino
        (self.root / "Counter.java").write_text("application edit")
        relative = self.root / "agent-link.jar"
        relative.symlink_to(self.agent)
        self.agent = relative
        again = self.build("--native")
        self.assertEqual(0, again.returncode, again.stderr)
        self.assertEqual(image, Path(again.stdout.strip()))
        self.assertEqual(original, image.stat().st_ino)
        tool.write_text("different Native Image compiler")
        changed = self.build("--native")
        self.assertEqual(0, changed.returncode, changed.stderr)
        self.assertNotEqual(image, Path(changed.stdout.strip()))
        tool.write_text("")
        image.chmod(0o600)
        image.write_bytes(b"incomplete")
        damaged = self.build("--native")
        self.assertNotEqual(0, damaged.returncode)
        self.assertIn("Damaged native image", damaged.stderr)
        self.image.chmod(0o770)
        unsafe = self.build("--native")
        self.assertNotEqual(0, unsafe.returncode)
        self.assertIn("write access", unsafe.stderr)
