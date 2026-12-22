from hashlib import sha256
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


class LinkProbeTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix="link probe ")
        self.addCleanup(tmp.cleanup)
        self.kit = Path(tmp.name)
        self.script = shutil.copy2(Path(__file__).with_name("link-object.sh"), self.kit)
        self.out = self.kit / "link-check"
        self.jdk = self.kit / "graalvm.jdk/Contents/Home"
        self.libs = self.jdk / "lib/static/darwin-aarch64"
        svm = self.jdk / "lib/svm/clibraries/darwin-aarch64"
        for folder, names in ((self.libs, "java nio net extnet zip prefs management_ext"), (svm, "jvm libchelper darwin")):
            folder.mkdir(parents=True)
            for name in names.split():
                (folder / f"lib{name}.a").write_bytes(b"archive")
        (self.jdk / "release").write_text('GRAALVM_VERSION="25.6.5.1"\nIMPLEMENTOR="GraalVM Community"\n'
                                          'JAVA_VERSION="25.0.5.1"\n'
                                          'OS_ARCH="aarch64"\nOS_NAME="Darwin"\n')
        self.report = dict(jni="static", architecture="arm64", filetype="MH_OBJECT", entry="_main",
                           sha256=sha256(b"counter").hexdigest())
        (self.kit / "counter.o").write_bytes(b"counter")
        self.env = dict(os.environ, GRAALVM_HOME=str(self.jdk.parents[1]), JAVA_HOME="/missing",
                        PATH=os.pathsep.join((str(self.kit), os.defpath)), KIT=str(self.kit))
        self.tool("uname", 'echo "Darwin arm64"')
        self.tool("codesign", """
            test "${FAIL:-}" != signature
            echo "$1" >> "$KIT/signatures"
        """)
        self.tool("xcrun", r"""
            case "$1" in
                python3) shift; exec python3 "$@" ;;
                lipo) test -s "$2" && test "$3 $4" = "-verify_arch arm64" ;;
                nm) test "${FAIL:-}" != symbol || exit 1; echo _main ;;
                clang)
                    test "${FAIL:-}" != link || exit 1
                    printf '%s\n' "$@" >> "$KIT/flags"
                    while [ "$1" != -o ]; do shift; done
                    printf '#!/bin/sh\ntouch "$KIT/ran"\n' > "$2"
                    chmod +x "$2" ;;
                otool)
                    if test "$2" = -l; then
                        printf 'Section\n sectname __svm_heap\n addr %s\n offset 32768\n size 0x4000\n' "${ADDR:-0x100004000}"
                        exit 0
                    fi
                    test "$2" = -L
                    echo "$3:"
                    echo "    ${DEPENDENCY:-/usr/lib/libSystem.B.dylib} (compatibility version 0)" ;;
                *) exit 1 ;;
            esac
        """)

    def tool(self, name, contents):
        path = self.kit / name
        path.write_text("#!/bin/sh\nset -eu\n" + contents + "\n")
        path.chmod(0o755)

    def probe(self, **changes):
        (self.kit / "inspection.json").write_text(json.dumps(self.report))
        result = subprocess.run([self.script], env={**self.env, **changes},
                                text=True, capture_output=True, timeout=15)
        self.assertFalse(list(self.kit.glob(".link.*")))
        self.assertFalse((self.kit / "ran").exists())
        return result

    def target_files(self):
        return {path.relative_to(self.jdk).as_posix(): sha256(path.read_bytes()).hexdigest()
                for path in [self.jdk / "release", *self.jdk.rglob("*.a")]}

    def test_links_without_executing_and_preserves_previous_result(self):
        result = self.probe()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual((self.out / "Counter").stat().st_mode & 0o111, 0)
        self.assertEqual({p.name for p in self.out.iterdir()}, {"Counter", "dependencies.txt", "Counter.sha256"})
        self.assertEqual((self.out / "Counter.sha256").read_text(),
                         sha256((self.out / "Counter").read_bytes()).hexdigest() + "  Counter\n")
        self.assertEqual(["--force", "--verify"], (self.kit / "signatures").read_text().splitlines())
        flags = (self.kit / "flags").read_text().splitlines()
        self.assertIn(str(self.libs / "libjava.a"), flags)
        self.assertIn(str(self.libs / "libmanagement_ext.a"), flags)
        self.assertFalse(any("undefined" in flag for flag in flags))
        self.assertIn("counter.o", flags)
        self.assertNotIn("-dynamiclib", flags)
        self.assertNotIn("launcher.o", flags)
        (self.out / "Counter").write_bytes(b"previous")
        self.assertNotEqual(self.probe().returncode, 0)
        self.assertEqual((self.out / "Counter").read_bytes(), b"previous")

    def test_rejects_diagnostic_and_altered_objects_before_linking(self):
        for field, value in (("jni", "dynamic"), ("sha256", "0" * 64), ("entry", "_run_main")):
            with self.subTest(field=field):
                previous = self.report[field]
                self.report[field] = value
                self.assertNotEqual(self.probe().returncode, 0)
                self.assertFalse((self.kit / "flags").exists())
                self.report[field] = previous

    def test_requires_matching_mac_jdk_and_complete_archives(self):
        release = self.jdk / "release"
        original = release.read_text()
        for before, after in (("Darwin", "Linux"), ("aarch64", "x86_64"), ("25.6.5.1", "25.0.2")):
            release.write_text(original.replace(before, after))
            self.assertNotEqual(self.probe().returncode, 0)
        release.write_text(original)
        (self.libs / "libnio.a").unlink()
        self.assertNotEqual(self.probe().returncode, 0)
        self.assertFalse((self.kit / "flags").exists())

    def test_another_release_can_link_with_matching_measured_files(self):
        release = self.jdk / "release"
        release.write_text(release.read_text().replace("25.6.5.1", "25.4.4.1.1"))
        self.report["target_files"] = self.target_files()
        result = self.probe()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertTrue((self.out / "Counter").exists())

    def test_checks_release_and_every_archive_even_on_25i6(self):
        self.report["target_files"] = self.target_files()
        for name in self.report["target_files"]:
            with self.subTest(name=name):
                path = self.jdk / name
                original = path.read_bytes()
                path.write_bytes(original + b"changed")
                result = self.probe()
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(name, result.stderr)
                self.assertFalse((self.kit / "flags").exists())
                path.write_bytes(original)

    def test_invalid_manifest_never_falls_back_to_the_legacy_version(self):
        for files in (None, {}, {"release": self.target_files()["release"]}):
            with self.subTest(files=files):
                self.report["target_files"] = files
                self.assertNotEqual(self.probe().returncode, 0)
                self.assertFalse((self.kit / "flags").exists())

    def test_link_errors_and_non_system_dependencies_never_publish(self):
        for args in (dict(FAIL="symbol"), dict(FAIL="link"), dict(FAIL="signature"), dict(ADDR="0x100001000"),
                     dict(DEPENDENCY="/tmp/libcounter.dylib"), dict(DEPENDENCY="@rpath/libjava.dylib")):
            with self.subTest(**args):
                result = self.probe(**args)
                self.assertNotEqual(result.returncode, 0)
                self.assertFalse(self.out.exists())


if __name__ == "__main__":
    unittest.main()
