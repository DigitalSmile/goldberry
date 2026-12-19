"""Check the ARM64 compiler archive boundary without fetching packages."""

import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


@unittest.skipUnless(sys.platform == "linux", "Ubuntu compiler recipe")
class Arm64ToolsTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.script = Path(__file__).resolve().parent / "probe/linux/arm64-tools.sh"
        self.agent = self.root / "agent.jar"
        self.agent.write_bytes(b"agent")
        self.cache = self.root / "tools"
        self.jdk = self.root / "jdk"
        (self.jdk / "bin").mkdir(parents=True)
        native = self.jdk / "bin/native-image"
        native.touch()
        native.chmod(0o755)
        self.release = self.jdk / "release"
        self.release.write_text('IMPLEMENTOR="GraalVM Community"\nGRAALVM_VERSION="25.4.4.1.1"\n'
                                'JAVA_RUNTIME_VERSION="25.0.4.1.1+1-jvmci-25.4-b23"\n'
                                'OS_ARCH="aarch64"\nOS_NAME="Linux"\nLIBC="gnu"\n')
        self.properties = self.root / "gradle-wrapper.properties"
        self.properties.write_text("distributionUrl=https://example.org/gradle-9.9.3-bin.zip\n")
        wrapper = self.root / "wrapper/dists/gradle-9.9.3-bin/hash"
        self.gradle = wrapper / "gradle-9.9.3/bin/gradle"
        self.gradle.parent.mkdir(parents=True)
        self.gradle.touch()
        self.gradle.chmod(0o755)
        (wrapper / "gradle-9.9.3-bin.zip.ok").touch()

    def failure(self):
        result = subprocess.run([self.script, self.agent, self.cache, "--offline"], capture_output=True, text=True,
                                env=dict(os.environ, JAVA_HOME=str(self.jdk), GRADLE_USER_HOME=str(self.root),
                                         GOLDBERRY_WRAPPER_PROPERTIES=str(self.properties)))
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual("", result.stdout)
        self.assertFalse(list(self.cache.rglob("toolchain.tar")))
        return result.stderr

    def test_checks_target_and_wrapper_before_preparing_the_cache(self):
        self.gradle.unlink()
        self.assertIn("Incomplete gradle-9.9.3-bin", self.failure())
        self.release.write_text(self.release.read_text().replace("aarch64", "x86_64"))
        self.assertIn('OS_ARCH="aarch64"', self.failure())
        self.assertFalse(self.cache.exists())

    def test_offline_rejects_missing_tampered_and_linked_packages(self):
        error = self.failure()
        self.assertIn("Missing offline ARM64 package", error)
        package = Path(error.strip().split(": ", 1)[1])
        self.assertEqual(self.cache, package.parent)
        package.write_bytes(b"damaged")
        self.assertIn("Damaged ARM64 package", self.failure())
        package.unlink()
        package.symlink_to(self.root / "outside")
        self.assertIn("Damaged ARM64 package", self.failure())
        self.assertFalse(package.exists())
        self.assertEqual([package], list(self.cache.iterdir()))
