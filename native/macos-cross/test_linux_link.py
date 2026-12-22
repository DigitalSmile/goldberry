from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
from struct import pack
import subprocess
import tarfile
import tempfile
import unittest
from unittest.mock import patch

from compatibility import INPUTS
from linked import symbols
import linux_link as link
from test_linked import executable, PROVIDERS, SYSTEM
from macho import PAGE_SIZE


DARWIN_OPTIONS = ("-arch -platform_version -Z -ignore_auto_link -fatal_warnings -S -dead_strip "
                  "-dead_strip_dylibs -fixup_chains -exported_symbols_list -adhoc_codesign")


def client(records, library=SYSTEM, compatibility=1):
    """One dependency and a string table preceding the symbols, like a GraalVM object."""
    dep = pack("<6I", 12, 128, 24, 0, 2 << 16, compatibility << 16) + library.encode().ljust(104, b"\0")
    names = bytearray(b"\0")
    entries = bytearray()
    for name, desc in records:
        entries.extend(pack("<IBBHQ", len(names), 1, 0, desc, 0))
        names.extend(name.encode() + b"\0")
    start = 32 + len(dep) + 24
    table = pack("<6I", 2, 24, start + len(names), len(records), start, len(names))
    return pack("<8I", 0xfeedfacf, 0x100000c, 0, 6, 2, len(dep) + len(table), 0x80, 0) + dep + table + names + entries


class LinuxLinkTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix="linux link ")
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.output = self.root / "result"

    def test_only_strong_two_level_system_imports_supply_evidence(self):
        found, versions = {}, {}
        link.observe(client([("_read", 256), ("_self", 0), ("_weak", 0x140),
                             ("_flat", 0xfe00), ("_main", 0xff00)]), found, versions)
        link.observe(client([("_fake", 256)], "@rpath/another.dylib"), found, versions)
        self.assertEqual(found, PROVIDERS)
        self.assertEqual(versions, {SYSTEM: (2 << 16, 1 << 16)})
        with self.assertRaisesRegex(ValueError, "ordinal"):
            link.observe(client([("_read", 512)]), found, versions)
        with self.assertRaisesRegex(ValueError, "Conflicting system"):
            link.observe(client([("_read", 256)], link.LIBRARIES[1]), found, versions)
        with self.assertRaisesRegex(ValueError, "compatibility"):
            link.observe(client([("_read", 256)], compatibility=2), found, versions)

    def test_rejects_overlapping_tables_in_both_orders(self):
        for table in ((16, 1, 24, 32), (24, 1, 16, 32)):
            with self.subTest(table=table), self.assertRaisesRegex(ValueError, "extent"):
                list(symbols(bytes(64), table, 0, 64))

    def test_network_imports_come_from_a_measured_client(self):
        self.assertIn("lib/libnet.dylib", link.CLIENTS)
        self.assertLessEqual(link.CLIENTS | set(link.ARCHIVES), INPUTS)
        framework = "/System/Library/Frameworks/CFNetwork.framework/Versions/A/CFNetwork"
        providers = {}
        link.observe(client([("_CFNetworkCopyProxiesForURL", 256)], framework), providers, {})
        self.assertEqual(providers, {"_CFNetworkCopyProxiesForURL": framework})

    def test_management_uses_the_darwin_jni_archive_and_a_measured_system_client(self):
        self.assertIn("lib/static/darwin-aarch64/libmanagement_ext.a", link.ARCHIVES)
        self.assertIn("lib/libmanagement_ext.dylib", link.CLIENTS)
        providers = {}
        link.observe(client([("_pid_for_task", 256)]), providers, {})
        self.assertEqual(providers, {"_pid_for_task": SYSTEM})

    def test_stubs_preserve_install_names_and_escape_symbols(self):
        with self.assertRaisesRegex(ValueError, "No observed imports"):
            link.write_stubs(self.root, {}, {})
        providers = {f"_symbol$from:{i}": lib for i, lib in enumerate(link.LIBRARIES)}
        versions = {lib: (0x10203, 0x10000) for lib in link.LIBRARIES}
        for i, stub in enumerate(link.write_stubs(self.root, providers, versions)):
            text = stub.read_text()
            self.assertIn("install-name: " + link.LIBRARIES[i] + "\n", text)
            self.assertIn("current-version: 1.2.3\ncompatibility-version: 1.0.0", text)
            self.assertIn(f'symbols: ["_symbol$from:{i}"]', text)

    def test_rejects_unverified_inputs_before_linking(self):
        archive = self.root / "untrusted.tar.gz"
        archive.write_bytes(b"unexpected")
        with self.assertRaisesRegex(ValueError, "SHA-256"):
            link.stage_inputs(archive, self.root)
        (self.root / "counter.o").write_bytes(b"unsafe")
        (self.root / "inspection.json").write_text(json.dumps({"jni": "dynamic", "mac_archive_sha256": link.DIGEST}))
        with self.assertRaisesRegex(ValueError, "unchanged"):
            link.stage_object(self.root, self.root)
        self.assertFalse(self.output.exists())

    def test_changed_archive_member_fails_before_it_is_staged(self):
        name = link.ARCHIVES[0]
        archive = self.root / "repacked.tar.gz"
        with tarfile.open(archive, "w:gz") as target:
            member = tarfile.TarInfo("jdk/Contents/Home/" + name)
            member.size = 1
            target.addfile(member, BytesIO(b"x"))
        with self.assertRaisesRegex(ValueError, "differs from the object build: " + name):
            link.stage_inputs(archive, self.root, {name: sha256(b"y").hexdigest()})
        self.assertFalse((self.root / Path(name).name).exists())

    def linker(self, release="Vendor LLD 24.0.0-dev", options=DARWIN_OPTIONS):
        tool = self.root / "ld64.lld"
        tool.write_text("#!/bin/sh\n"
                        f"if [ \"$1\" = --version ]; then echo '{release}'; exit; fi\n"
                        f"if [ \"$1\" = --help ]; then printf '  %s  description\\n' {options}; exit; fi\n"
                        "printf '%s\\n' \"$@\" > ../options\ntest -f ../input || exit 1\n"
                        "while [ \"$1\" != -o ]; do shift; done\ncp ../input \"$2\"\n")
        tool.chmod(0o700)
        return tool

    def test_rejects_wrong_dialect_or_missing_options_before_staging(self):
        for release, options, error in (
                ("Apple ld", DARWIN_OPTIONS, "LLVM"),
                ("Ubuntu LLD 21.1.8 (compatible with GNU linkers)", "--version -S", "Darwin"),
                ("LLD 23", DARWIN_OPTIONS.replace("-fixup_chains", "-no_fixup_chains"), "-fixup_chains"),
                ("LLD 23", DARWIN_OPTIONS.replace("-Z ", ""), "-Z")):
            with self.subTest(release=release, error=error), patch.object(link, "stage_object") as stage:
                with self.assertRaisesRegex(ValueError, error):
                    link.link(None, None, self.linker(release, options), self.output)
                stage.assert_not_called()
                self.assertFalse(self.output.exists())

    def test_publish_only_verified_executable_and_preserve_previous_run(self):
        tool = self.linker()
        source = self.root / "input"
        report = {"sha256": "object", "abi_sha256": "abi", "heap_bytes": PAGE_SIZE, "mac_archive_sha256": "tar",
                  "runtime_code": {"default_read_pollers": 1}}
        with (patch.object(link, "stage_object", return_value=report),
              patch.object(link, "stage_inputs", return_value=([], [], PROVIDERS))):
            with self.assertRaises(subprocess.CalledProcessError):
                link.link(None, source, tool, self.output)
            source.write_bytes(b"not a native image")
            with self.assertRaisesRegex(ValueError, "arm64"):
                link.link(None, source, tool, self.output)
            self.assertFalse(self.output.exists())
            source.write_bytes(executable())
            result = link.link(None, source, tool, self.output)
            self.assertEqual(report["runtime_code"], result["runtime_code"])
            self.assertEqual(result["linker"], "Vendor LLD 24.0.0-dev")
            self.assertEqual(result["linker_sha256"], sha256(tool.read_bytes()).hexdigest())
            with self.assertRaisesRegex(ValueError, "Preserving"):
                link.link(None, source, tool, self.output)
        args = (self.root / "options").read_text().splitlines()
        for flag in ("-Z", "-ignore_auto_link", "-S", "-fatal_warnings", "-adhoc_codesign", "-fixup_chains"):
            self.assertIn(flag, args)
        self.assertNotIn("-undefined", args)
        check = self.output / "link-check"
        self.assertFalse((check / "Counter").stat().st_mode & 0o111)
        self.assertEqual((check / "Counter.sha256").read_text(), sha256(source.read_bytes()).hexdigest() + "  Counter\n")
        self.assertFalse(json.loads((check / "inspection.json").read_text())["executed"])
        self.assertTrue((self.output / "smoke-object.sh").is_file())
        self.assertFalse(list(self.root.glob(".lld-*")))

    def test_gradle_emits_a_checked_executable_without_the_counter_kit(self):
        source = self.root / "input"
        source.write_bytes(executable())
        report = {"sha256": "object", "abi_sha256": "abi", "heap_bytes": PAGE_SIZE, "mac_archive_sha256": "tar",
                  "runtime_code": {"default_read_pollers": 1}}
        with (patch.object(link, "stage_object", return_value=report),
              patch.object(link, "stage_inputs", return_value=([], [], PROVIDERS))):
            link.link(None, source, self.linker(), self.output, application=True)
        binary = self.output / "application"
        self.assertTrue(binary.stat().st_mode & 0o111)
        inspection = json.loads((self.output / "inspection.json").read_text())
        self.assertEqual(inspection["sha256"], sha256(binary.read_bytes()).hexdigest())
        self.assertFalse((self.output / "smoke-object.sh").exists())
