from hashlib import sha256
from io import BytesIO
from pathlib import Path, PureWindowsPath
import shutil
import subprocess
import tarfile
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import cross
import gradle_build
from compatibility import INPUTS, compare_queries, darwin_source, identity, linux_host_arch, pair, query_manifest, target_manifest


class AbiImportTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.work = Path(tmp.name)
        self.queries = self.work / "queries"
        self.queries.mkdir()
        # Native Image can ask for the same property twice. Darwin itself has no rows.
        self.row = b"NativeCodeInfo:BuiltinDirectives:PointerToInfo:struct_JNIEnv__:PropertyInfo:size=8\r"
        self.files = {
            "BuiltinDirectives.cap": self.row * 2,
            "DarwinDirectives.cap": b"",
            "JNIHeaderDirectives.cap": b"NativeCodeInfo:JNIHeaderDirectives:ConstantInfo:JNI_ABORT:PropertyInfo:size=4\r",
            "LocaleDirectives.cap": b"NativeCodeInfo:LocaleDirectives:ConstantInfo:SVM_LOCALE_INITIALIZATION_OUT_OF_MEMORY:PropertyInfo:size=4\r",
            "PosixDirectives.cap": (
                b"NativeCodeInfo:PosixDirectives:ConstantInfo:MAP_JIT:PropertyInfo:value=800\r"
                b"NativeCodeInfo:PosixDirectives:ConstantInfo:MAP_JIT:PropertyInfo:signedness=$SIGNED$\r"
                b"NativeCodeInfo:PosixDirectives:StructInfo:struct___darwin_mcontext64:PropertyInfo:size=816\r"),
        }
        for arch, size in (("AArch64", 21), ("AMD64", 65), ("RISCV64", 7)):
            name = arch + "LibCHelperDirectives"
            self.files[name + ".cap"] = f"NativeCodeInfo:{name}:StructInfo:CPUFeatures:PropertyInfo:size={size}\r".encode()
        for name, rows in self.files.items():
            keys = [row.partition(b"=")[0] for row in rows.splitlines()]
            (self.queries / name).with_suffix(".c").write_bytes(
                b"".join(b'    printf("' + key + b'=%lu\\n", x);\n' for key in keys))

    def archive(self, files, manifest=None):
        path = self.work / "abi.zip"
        with ZipFile(path, "w") as z:
            for name, rows in files.items():
                z.writestr(name, rows)
            if manifest is None:
                manifest = "".join(f"{sha256(rows).hexdigest()}  {name}\n" for name, rows in files.items())
            z.writestr("SHA256SUMS", manifest)
        return path

    def test_import_preserves_empty_files_and_matching_duplicate_rows(self):
        cache = self.work / "cache"
        cross.import_abi(self.archive(self.files), self.queries, cache)
        self.assertEqual(self.files, {p.name: p.read_bytes() for p in cache.iterdir()})

    def test_rows_must_match_even_with_fresh_checksums(self):
        for case, rows in (("missing", self.row), ("extra", self.row * 3),
                           ("conflicting", self.row + self.row.replace(b"=8", b"=4")),
                           ("invalid", self.row.replace(b"=8", b"=unknown") * 2)):
            with self.subTest(case=case), self.assertRaisesRegex(ValueError, "ABI (keys|value)"):
                archive = self.archive({**self.files, "BuiltinDirectives.cap": rows})
                cross.import_abi(archive, self.queries, self.work / case)

    def test_manifest_requires_one_correct_digest_per_file(self):
        lines = [f"{sha256(rows).hexdigest()}  {name}\n" for name, rows in self.files.items()]
        for case, manifest in (("missing", lines[1:]), ("extra", lines + lines[:1]),
                               ("wrong", ["0" * 64 + lines[0][64:]] + lines[1:])):
            with self.subTest(case=case), self.assertRaisesRegex(ValueError, "checksums"):
                archive = self.archive(self.files, "".join(manifest))
                cross.import_abi(archive, self.queries, self.work / case)

    def test_archive_rejects_unexpected_members(self):
        files = self.files.copy()
        files["nested/DarwinDirectives.cap"] = files.pop("DarwinDirectives.cap")
        with self.assertRaisesRegex(ValueError, "archive contents"):
            cross.import_abi(self.archive(files), self.queries, self.work / "cache")


    def test_new_directives_are_selected_from_generated_queries(self):
        name = "ExtraDirectives.cap"
        data = self.row.replace(b"BuiltinDirectives", b"ExtraDirectives")
        (self.queries / "ExtraDirectives.c").write_bytes(b'printf("' + data.split(b"=")[0] + b'=%lu");')
        archive = self.archive({**self.files, name: data})
        result = cross.import_abi(archive, self.queries, self.work / "cache")
        self.assertTrue(result["match"])
        self.assertEqual((self.work / "cache" / name).read_bytes(), data)

    def test_query_fingerprint_ignores_job_paths_but_tracks_expressions(self):
        archive = self.archive(self.files)
        code = (self.queries / "PosixDirectives.c").read_bytes()

        def fingerprint(folder, expression):
            job = self.work / folder
            queries = shutil.copytree(self.queries, job / "queries")
            header = f'#include "{job}/jdk/include/jni.h"\n'.encode()
            (queries / "PosixDirectives.c").write_bytes(header + code.replace(b", x);", expression))
            return compare_queries(archive, queries, job / "cache")["query_sha256"]

        baseline = fingerprint("first", b", x);")
        self.assertEqual(baseline, fingerprint("second location", b", x);"))
        self.assertNotEqual(baseline, fingerprint("third", b", y);"))

    def test_windows_c_query_normalizes_private_jdk_includes_and_newlines(self):
        home = PureWindowsPath(r"C:\Build dir\jdk")
        code = (b'#include "C:\\Build dir\\jdk\\include\\jni.h"\r\n'
                b'#include "C:/Build dir/jdk/lib/svm/include.h"\r\n'
                b'#include "C:\\Build dir\\jdk-copy\\include\\jni.h"\r\n'
                b'printf("x=%lu\\n", x / y);\r\n')
        expected = (b'#include "$JAVA_HOME/include/jni.h"\n'
                    b'#include "$JAVA_HOME/lib/svm/include.h"\n'
                    b'#include "C:\\Build dir\\jdk-copy\\include\\jni.h"\n'
                    b'printf("x=%lu\\n", x / y);\n')
        self.assertEqual(expected, darwin_source(code, [home], windows=True))

    def test_windows_c_query_converts_system_header_paths_but_preserves_expressions(self):
        code = (b'#include <sys\\types.h>\r\n#include <mach-o\\dyld.h>\r\n'
                b'#include <Foundation\\Foundation.h>\r\n#include "other\\file.h"\r\n'
                b'printf("x=\\n");\r\n')
        expected = (b'#include <sys/types.h>\n#include <mach-o/dyld.h>\n'
                    b'#include <Foundation/Foundation.h>\n#include "other\\file.h"\n'
                    b'printf("x=\\n");\n')
        self.assertEqual(expected, darwin_source(code, [], windows=True))
        self.assertEqual(code, darwin_source(code, [], windows=False))
        self.assertNotEqual(expected, darwin_source(code.replace(b"types.h", b"time.h"), [], windows=True))

    def test_export_detects_changed_expression_even_when_rows_match(self):
        archive = self.archive(self.files)
        measured = self.work / "measured"
        measured.mkdir()
        for name in self.files:
            (measured / name).touch()
        with ZipFile(archive, "a") as z:
            z.writestr("TARGET.sha256", "".join(f"{'a' * 64}  {name}\n" for name in INPUTS))
            z.writestr("QUERIES.sha256", query_manifest(self.queries, self.work / "jdk", measured))
        self.assertEqual(INPUTS, target_manifest(archive).keys())
        self.assertTrue(cross.import_abi(archive, self.queries, self.work / "good")["has_mac_query_fingerprints"])
        source = self.queries / "PosixDirectives.c"
        source.write_bytes(source.read_bytes().replace(b", x);", b", y);"))
        result = compare_queries(archive, self.queries, self.work / "bad")
        self.assertFalse(result["match"])
        self.assertEqual([], result["extra_rows"] + result["missing_rows"])
        self.assertEqual(["PosixDirectives.cap"], result["changed_queries"])
        with self.assertRaisesRegex(ValueError, "PosixDirectives.cap"):
            cross.import_abi(archive, self.queries, self.work / "bad")
        self.assertFalse((self.work / "bad").exists())

    def test_unidentified_measurements_cannot_fall_back_to_legacy(self):
        archive = self.archive(self.files)
        with self.assertRaisesRegex(ValueError, "Unknown legacy"):
            target_manifest(archive)
        with ZipFile(archive, "a") as z:
            z.writestr("TARGET.sha256", "".join(f"{'a' * 64}  {name}\n" for name in INPUTS))
        with self.assertRaisesRegex(ValueError, "Missing C query"):
            target_manifest(archive)

    def test_gradle_only_supplements_the_exact_earlier_exports(self):
        for pin, extra in (("FIRST_ABI", {"lib/libnet.dylib": cross.LIBNET}),
                           ("LIBNET_ABI", {})):
            missing = {**cross.MANAGEMENT, **extra}
            archive = self.archive(self.files)
            with ZipFile(archive, "a") as z:
                z.writestr("TARGET.sha256", "".join(f"{'a' * 64}  {name}\n" for name in INPUTS - missing.keys()))
                z.writestr("QUERIES.sha256", "")
            with self.subTest(pin=pin), self.assertRaisesRegex(ValueError, "management_ext"):
                gradle_build.measured_inputs(archive)
            with patch.object(cross, pin, cross.checksum(archive)):
                actual = gradle_build.measured_inputs(archive)
                self.assertEqual(INPUTS, actual.keys())
                self.assertEqual(missing, {name: actual[name] for name in missing})
                with ZipFile(archive, "a") as z:
                    z.comment = b"changed"
                with self.assertRaisesRegex(ValueError, "management_ext"):
                    gradle_build.measured_inputs(archive)

    def test_query_report_names_missing_and_extra_rows_and_never_stages_a_partial_cache(self):
        archive = self.archive({**self.files, "BuiltinDirectives.cap": self.row.replace(b"JNIEnv", b"Other")})
        cache = self.work / "cache"
        result = compare_queries(archive, self.queries, cache)
        self.assertFalse(result["match"])
        self.assertEqual(2, result["missing_rows"][0]["copies"])
        self.assertIn("Other", result["extra_rows"][0]["key"])
        self.assertFalse(cache.exists())

    def test_manifest_rejects_missing_duplicate_and_unexpected_paths(self):
        rows = [f"{'a' * 64}  {name}\n" for name in sorted(INPUTS)]
        for entries in (rows[:-1], rows + rows[:1], rows + ["b" * 64 + "  ../release\n"]):
            archive = self.archive(self.files)
            with ZipFile(archive, "a") as z:
                z.writestr("TARGET.sha256", "".join(entries))
            with self.assertRaisesRegex(ValueError, "target"):
                target_manifest(archive)


def release(system="Darwin", arch="aarch64", version="25.8.1", revision="a1234567"):
    return (f'IMPLEMENTOR="GraalVM Community"\nGRAALVM_VERSION="{version}"\nJAVA_VERSION="25.0.6"\n'
            f'OS_NAME="{system}"\nOS_ARCH="{arch}"\n'
            f'SOURCE=".:git:c1234567+ compiler:{revision} substratevm:b1234567"\n')


class PairTest(unittest.TestCase):
    def test_gradle_checks_the_installed_jdk_against_the_running_host(self):
        with (tempfile.TemporaryDirectory() as tmp, patch.object(gradle_build, "os") as host_os,
              patch.object(gradle_build, "measured_inputs", return_value={}),
              patch.object(gradle_build, "stage_compiler", return_value=(Path(tmp), {"blockers": []})) as stage,
              patch.object(gradle_build, "run_builder") as run):
            home = Path(tmp)
            hosts = (("Linux", "aarch64"), ("Linux", "x86_64"), ("Windows", "x86_64"))
            for system, arch in hosts:
                with (self.subTest(system=system, arch=arch), patch("platform.system", return_value=system),
                      patch("platform.machine", return_value=arch)):
                    host_os.name = "nt" if system == "Windows" else "posix"
                    (home / "release").write_text(release(system, arch))
                    gradle_build.build("target.tar.gz", home, "abi.zip", home, ["-cp", "counter.jar"])
                    self.assertEqual(arch, stage.call_args.args[1]["arch"])
                    self.assertEqual(system, stage.call_args.args[1]["os"])
                    self.assertEqual(system == "Windows", run.call_args.kwargs["windows"])
                    self.assertEqual(["-cp", "counter.jar"], run.call_args.kwargs["application"])
                    for other in (release(), release(system, "aarch64" if arch == "x86_64" else "x86_64")):
                        (home / "release").write_text(other)
                        with self.assertRaisesRegex(ValueError, system + " " + arch):
                            gradle_build.build("target.tar.gz", home, "abi.zip", home, [])
            self.assertEqual(len(hosts), stage.call_count)
            self.assertEqual(len(hosts), run.call_count)

    def test_standalone_tools_require_a_supported_linux_host(self):
        for system, cpu in (("Linux", "riscv64"), ("Darwin", "aarch64"), ("Windows", "x86_64")):
            with self.subTest(system=system, cpu=cpu), patch("platform.system", return_value=system), \
                    patch("platform.machine", return_value=cpu), self.assertRaisesRegex(ValueError, "Linux x64 or ARM64"):
                linux_host_arch()

    def test_labels_can_change_but_source_mismatch_is_reported(self):
        host = identity(release("Linux", "x86_64", "25.7.1"), "Linux", "x86_64")
        target = identity(release(), "Darwin", "aarch64")
        self.assertFalse(pair(host, target)["blockers"])
        different = identity(release(version="25.7.1", revision="f1234567"), "Darwin", "aarch64")
        self.assertEqual(["compiler"], pair(host, different)["source_differences"])
        self.assertTrue(pair(host, different)["blockers"])

    def test_wrong_platform_vendor_jdk_or_missing_source_is_rejected(self):
        for old, new in (("Darwin", "Linux"), ("aarch64", "x86_64"), ("Community", "Other"),
                         ("25.0.6", "26.0.1"), ("compiler:", "other:")):
            with self.subTest(old=old), self.assertRaises(ValueError):
                identity(release().replace(old, new), "Darwin", "aarch64")


def jmod(*classes):
    data = BytesIO()
    with ZipFile(data, "w") as z:
        for name in classes:
            z.writestr(f"classes/{name}.class", name)
    return data.getvalue()


class TargetTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.work = Path(tmp.name)
        self.archive = self.work / "target.tar.gz"
        self.jdk = self.work / "jdk"

    def test_builder_preserves_host_and_selects_target_constants(self):
        source = Path(__file__).resolve().parent
        subprocess.run(["javac", "-d", self.work, source.parent / "cross/UnixBuilder.java", source / "DarwinBuilder.java",
                        source / "DarwinProviderAudit.java", source / "DarwinRuntimeAudit.java",
                        source / "DarwinBuilderTest.java"], check=True)
        abi = [self.work / "foreign"] if shutil.which("native-image") else []
        subprocess.run(["java", "-cp", self.work, "dev.goldberry.prototype.DarwinBuilderTest", *abi], check=True)

    @unittest.skipUnless(shutil.which("native-image"), "Provider substitutions require GraalVM CE")
    def test_audits_compiled_provider_bodies_and_bindings(self):
        source = Path(__file__).resolve().parent
        subprocess.run(["javac", "--add-modules", "org.graalvm.nativeimage", "-d", self.work,
                        source / "DarwinProviders.java", source / "DarwinProviderAudit.java",
                        source / "DarwinProviderAuditTest.java"], check=True)
        subprocess.run(["java", "-cp", self.work, "dev.goldberry.prototype.DarwinProviderAuditTest",
                        self.work], check=True)

    def test_rejects_unpinned_archive_before_extraction(self):
        self.archive.write_bytes(b"wrong release")
        with self.assertRaisesRegex(ValueError, "SHA-256"):
            cross.stage_target(self.archive, self.work, self.jdk)
        self.assertFalse(self.jdk.exists())

    def test_windows_additional_inputs_still_require_the_pinned_mac_archive(self):
        self.archive.write_bytes(b"wrong release")
        with self.assertRaisesRegex(ValueError, "SHA-256"):
            cross.stage_target(self.archive, self.work, self.jdk, {}, windows=True)
        self.assertFalse((self.work / "target").exists())

    def test_windows_uses_the_private_image_driver_with_a_utf8_argument_file(self):
        argfile = self.work / "image args.txt"
        module_path = "C:\\Work tree\\π\\example.jar;" * 2_000
        args = ["-J-Dsvm.targetName=Mac OS X", "--module-path", module_path, '-Dquoted="a b"']
        cmd = cross.native_command(self.jdk, argfile, args, windows=True)
        self.assertEqual([self.jdk / "lib/svm/bin/native-image.exe", "@" + str(argfile)], cmd)
        self.assertEqual(['"-J-Dsvm.targetName=Mac OS X"', '"--module-path"',
                          '"' + module_path.replace("\\", "\\\\") + '"', '"-Dquoted=\\"a b\\""'],
                         argfile.read_text(encoding="utf-8").splitlines())
        self.assertEqual([self.jdk / "bin/native-image", *args],
                         cross.native_command(self.jdk, argfile, args, windows=False))
        with self.assertRaisesRegex(ValueError, "control characters"):
            cross.native_command(self.jdk, argfile, ["one\ntwo"], windows=True)

    def test_windows_compiler_uses_only_unix_runtime_patches_and_checks_the_private_jvm(self):
        commands = []
        patches, options = cross.windows_builder(lambda *args: commands.append(args), self.work)
        self.assertEqual({"java.base", "java.prefs", "jdk.net", "jdk.sctp"}, set(patches))
        self.assertTrue(all(path.parent == self.work / "overrides" for path in patches.values()))
        self.assertEqual(("dev.goldberry.prototype.WindowsHostBuilder", self.work / "overrides",
                          self.work / "target/jmods", "macos-aarch64"), commands[1][-4:])
        self.assertIn("-Xverify:all", commands[2])
        providers = "-Djava.security.properties=" + (self.work / "overrides/providers.properties").as_uri()
        self.assertIn(providers, commands[2])
        self.assertIn("-J" + providers, options)
        for module, path in patches.items():
            self.assertIn(f"--patch-module={module}={path}", commands[2])
        self.assertIn("--features=dev.goldberry.prototype.unix.UnixFeature", options)
        self.assertIn("--initialize-at-build-time=apple.security.AppleProvider,"
                      "apple.security.AppleProvider$ProviderService", options)
        self.assertIn("--initialize-at-run-time=sun.net.NetHooks", options)
        self.assertIn(f"-J-Dgoldberry.unix.security={self.work / 'target/conf/security/java.security'}", options)

    def test_windows_builder_selects_target_providers_before_analysis(self):
        source = Path(__file__).resolve().parent.parent / "cross"
        subprocess.run(["javac", "-d", self.work, source / "UnixBuilder.java", source / "WindowsHostBuilder.java",
                        source / "WindowsHostBuilderTest.java", source / "WindowsProviderTest.java"], check=True)
        command = ["java", "-cp", self.work, "dev.goldberry.prototype.WindowsProviderTest", self.work]
        subprocess.run(command, check=True)
        overlay = self.work / "test providers.properties"
        subprocess.run(["java", "-Djava.security.properties=" + overlay.as_uri(), *command[1:], "verify"], check=True)

    def test_target_must_match_the_export_before_staging_a_jmod(self):
        with tarfile.open(self.archive, "w:gz") as tar:
            entry = tarfile.TarInfo("graalvm.jdk/Contents/Home/jmods/java.base.jmod")
            entry.size = 3
            tar.addfile(entry, BytesIO(b"bad"))
        with self.assertRaisesRegex(ValueError, "differs from ABI export"):
            cross.stage_target(self.archive, self.work, self.jdk, {"jmods/java.base.jmod": "0" * 64})
        self.assertFalse((self.work / "java.base.jmod").exists())

    def test_static_jni_matches_only_target_manifests(self):
        folder = self.jdk / "lib/static" / cross.TARGET
        folder.mkdir(parents=True)
        for name in cross.JDK_LIBRARIES:
            (folder / f"lib{name}.a.symbols").touch()
        svm = self.jdk / "lib/svm/clibraries" / cross.TARGET
        svm.mkdir(parents=True)
        (svm / "libjvm.a.symbols").touch()
        (folder / "libjava.a.symbols").write_text("dependency:jvm\nJNI_OnLoad_java\n")
        (folder / "libnio.a.symbols").write_text("Java_sun_nio_ch_KQueue_poll\n")
        names = ["_Java_sun_nio_ch_KQueue_poll", "_JNI_OnLoad_java", "_pthread_create"]
        self.assertEqual({"libjava.a": 1, "libnio.a": 1}, cross.check_static_jni(names, self.jdk))
        management = "Java_com_sun_management_internal_OperatingSystemImpl_initialize0"
        (folder / "libmanagement_ext.a.symbols").write_text("JNI_OnLoad_management_ext\n" + management + "\n")
        self.assertEqual({"libmanagement_ext.a": 2},
                         cross.check_static_jni(["_JNI_OnLoad_management_ext", "_" + management], self.jdk))
        with self.assertRaisesRegex(ValueError, "No static JNI"):
            cross.check_static_jni(names[1:], self.jdk)
        host = folder.parent / "linux-amd64"
        host.mkdir()
        (host / "libnio.a.symbols").write_text("Java_sun_nio_ch_EPoll_wait\n")
        (folder / "libunused.a.symbols").write_text("Java_sun_nio_ch_EPoll_wait\n")
        with self.assertRaisesRegex(ValueError, "Missing Darwin JNI.*EPoll_wait"):
            cross.check_static_jni(names + ["_Java_sun_nio_ch_EPoll_wait"], self.jdk)

    def stage_fixture(self, *, windows=False):
        modules = {"java.base": "sun/nio/fs/MacOSXNativeDispatcher",
                   "java.prefs": "java/util/prefs/MacOSXPreferences",
                   "jdk.net": "jdk/net/MacOSXSocketOptions"}
        (self.jdk / "jmods").mkdir(parents=True)
        files = {"bin/java": b"do not install", "lib/other/libnet.a": b"wrong target",
                 "jmods/java.desktop.jmod": jmod("apple/awt/Application")}
        for module, missing in modules.items():
            existing = missing + "$Present"
            name = f"jmods/{module}.jmod"
            (self.jdk / name).write_bytes(jmod(existing))
            files[name] = jmod(missing, existing, "sun/nio/fs/DefaultFileSystemProvider")
        files["release"] = release().encode()
        expected = {}
        for path in INPUTS:
            files.setdefault(path, path.encode())
            if path.endswith((".a", ".a.symbols")):
                expected[self.jdk / path] = files[path]
        files["lib/libjava.a"] = b"alternate copy must not shadow the measured archive"
        if windows:
            files.update({name: name.encode() for name in cross.WINDOWS_INPUTS})
        with tarfile.open(self.archive, "w:gz") as tar:
            for path, data in files.items():
                entry = tarfile.TarInfo("graalvm.jdk/Contents/Home/" + path)
                entry.size = len(data)
                tar.addfile(entry, BytesIO(data))
        manifest = {name: sha256(files[name]).hexdigest() for name in INPUTS}
        return files, modules, manifest, expected

    def test_stages_only_missing_darwin_classes_and_target_libraries(self):
        files, modules, manifest, expected = self.stage_fixture()
        target, actual, digest, differences = cross.stage_target(self.archive, self.work, self.jdk, manifest)
        self.assertEqual(target["graalvm"], "25.8.1")
        self.assertEqual(actual, manifest)
        self.assertEqual(digest, sha256(self.archive.read_bytes()).hexdigest())
        self.assertFalse(any(differences.values()))
        self.assertEqual(expected, {p: p.read_bytes() for p in (self.jdk / "lib").rglob("*") if p.is_file()})
        self.assertEqual({self.work / module / (name + ".class"): name.encode() for module, name in modules.items()},
                         {p: p.read_bytes() for p in self.work.rglob("*.class")})
        self.assertFalse((self.work / "java.desktop.jmod").exists())
        self.assertFalse((self.jdk / "bin/java").exists())

    def test_windows_requires_security_and_sctp_inputs(self):
        _, _, manifest, _ = self.stage_fixture()
        with patch.object(cross, "DIGEST", cross.checksum(self.archive)), self.assertRaisesRegex(
                ValueError, "Missing target inputs"):
            cross.stage_target(self.archive, self.work, self.jdk, manifest, windows=True)

    def test_windows_keeps_the_target_modules_as_data_for_its_own_patch_builder(self):
        files, _, manifest, _ = self.stage_fixture(windows=True)
        with patch.object(cross, "DIGEST", cross.checksum(self.archive)):
            _, hashes, _, _ = cross.stage_target(self.archive, self.work, self.jdk, manifest, windows=True)
        self.assertEqual(INPUTS | cross.WINDOWS_INPUTS, hashes.keys())
        for path in ("jmods/java.base.jmod", *cross.WINDOWS_INPUTS):
            self.assertEqual(files[path], (self.work / "target" / path).read_bytes())
        self.assertFalse(list(self.work.rglob("*.class")))
        self.assertFalse((self.jdk / "bin/java").exists())


if __name__ == "__main__":
    unittest.main()
