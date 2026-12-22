from pathlib import Path
from struct import pack
import tempfile
import unittest

from image_drift import inspect_analysis, inspect_runtime_code
from macho import inspect_image


FLAGS = {"O_TRUNC": 1024, "O_APPEND": 8}
OPEN = "_UnixChannelFactory_open_fixture"
POLL = "_KQueuePoller_poll_fixture"
DEFAULT = "_DefaultPollerProvider_defaultReadPollers_fixture"
CPU = "_Runtime_availableProcessors_fixture"
RET = 0xd65f03c0


def poller_code(first=0x320003e1, second=0x52800021):
    # Two BL calls to pollerCount immediately preceded by the W1 defaults.
    return [("_Poller$Pollers_fixture", [first, 0x94000004, second, 0x94000002, RET]),
            ("_Poller$Pollers_pollerCount_fixture", [RET])]


def file_code(trunc=1024, append=8):
    # Shortened arm64 UnixChannelFactory.open with both observed CBZ paths.
    return [
        0x39401044, 0x12001c84, 0x340001a4,  # read
        0x39401444, 0x12001c84, 0x34000144,  # write
        0x39401c45, 0x12001ca5, 0x34000105, 0x11000084 | trunc << 10,
        0x39401845, 0x12001ca5, 0x340000a5, 0x11000084 | append << 10,
        0xb9008fe4, RET,                     # save flags
        0x17fffffa,                          # branch to append test
        0xb9008fe4, 0x17fffffd,              # save flags and branch to return
    ]


def counter(methods):
    # Give __text a nonzero virtual address and reverse the symbol table.
    code, names, records = bytearray(), bytearray(b"\0"), []
    for name, words in [("_main", [RET]), *methods]:
        records.append(pack("<IBBHQ", len(names), 0xf if name == "_main" else 0xe, 1, 0, 4104 + len(code)))
        names.extend(name.encode() + b"\0")
        code.extend(pack(f"<{len(words)}I", *words))
    offset = 32 + 72 + 160 + 24
    end = offset + len(code)
    header = pack("<8I", 0xfeedfacf, 0x100000c, 0, 1, 2, offset - 32, 0, 0)
    segment = pack("<II16x4Q4I", 0x19, 232, 4096, len(code) + 8, offset, len(code) + 8, 7, 7, 2, 0)
    text = pack("<16s16sQQ8I", b"__text", b"__TEXT", 4104, len(code), offset, 2,
                end + 8, 1, 0x80000000, 0, 0, 0)
    heap = pack("<16s16sQQI28x", b"__svm_heap", b"__DATA", 4096, 8, end)
    table = pack("<6I", 2, 24, end + 16, len(records), end + 16 + 16 * len(records), len(names))
    payload = code + pack("<QII", 0, 0, 0x2c000000)
    return header + segment + text + heap + table + payload + b"".join(reversed(records)) + names


class RuntimeAnalysisTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.root = Path(work.name)
        self.methods = self.root / "call_tree_methods_counter_time.csv"
        self.methods.write_text(
            "Id,Name,Type\n"
            "1,open,sun.nio.fs.UnixChannelFactory\n"
            "2,newFileSystem,sun.nio.fs.MacOSXFileSystemProvider\n"
            "3,poll,sun.nio.ch.KQueuePoller\n"
            "4,arrangeDowncall,jdk.internal.foreign.abi.aarch64.macos.MacOsAArch64Linker\n"
            "5,linux,com.example.LinuxExample\n")
        self.heap = self.root / "histogram_time.txt"
        self.heap.write_text(
            "=== Total ===\n Count Size Size% Cum% Class\n"
            "1 24 0.0% 0.1% jdk.internal.foreign.abi.aarch64.macos.MacOsAArch64Linker\n"
            "=== Other ===\n Count Size Size% Cum% Class\n"
            "1 24 0.0% 0.1% jdk.internal.foreign.abi.aarch64.macos.MacOsAArch64Linker\n")

    def test_reads_only_total_heap_counts_and_matches_jdk_owners(self):
        report = inspect_analysis(self.root)
        self.assertEqual(1, report["heap_mac_linkers"])
        self.assertEqual(4, len(report["reachable_target_methods"]))

    def test_host_method_or_heap_instance_blocks_even_with_all_target_methods(self):
        for path, before, after, message in (
                (self.methods, "com.example.LinuxExample", "sun.nio.ch.EPollPoller", "Host method"),
                (self.methods, "com.example.LinuxExample", "jdk.internal.foreign.abi.aarch64.linux.LinuxAArch64Linker", "Host method"),
                (self.methods, "com.example.LinuxExample", "sun.nio.ch.WEPollPoller", "Host method"),
                (self.methods, "com.example.LinuxExample", "sun.security.mscapi.SunMSCAPI", "Host method"),
                (self.heap, "=== Other", "1 8 0% 0% sun.nio.fs.LinuxFileSystemProvider\n=== Other", "Host type"),
                (self.heap, "=== Other", "1 8 0% 0% sun.nio.fs.WindowsFileSystemProvider\n=== Other", "Host type"),
                (self.heap, "aarch64.macos.MacOsAArch64Linker", "x64.sysv.SysVx64Linker", "Host type"),
                (self.heap, "=== Other", "1 8 0% 0% jdk.internal.foreign.abi.aarch64.linux.LinuxAArch64Linker\n=== Other", "Host type"),
                (self.methods, "KQueuePoller", "OtherPoller", "Missing target method"),
                (self.heap, "MacOsAArch64Linker", "OtherLinker", "FFM linker")):
            original = path.read_text()
            with self.subTest(after=after), self.assertRaisesRegex(ValueError, message):
                path.write_text(original.replace(before, after))
                inspect_analysis(self.root)
            path.write_text(original)

    def test_missing_or_ambiguous_reports_are_unverified(self):
        (self.root / "histogram_other.txt").touch()
        with self.assertRaisesRegex(ValueError, "Expected one"):
            inspect_analysis(self.root)
        self.methods.unlink()
        with self.assertRaisesRegex(ValueError, "Expected one"):
            inspect_analysis(self.root)


class RuntimeCodeTest(unittest.TestCase):
    def test_checks_code_not_strings_or_unrelated_cpu_calls(self):
        data = counter([(CPU, [RET]), ("_other", [0x97ffffff, RET]), (POLL, [RET]), *poller_code(),
                        (OPEN, [0xd503201f] + file_code())]) + DEFAULT.encode()
        inspect_image(data, "_main")
        report = inspect_runtime_code(data, FLAGS)
        self.assertEqual(report["open_flags"], FLAGS)
        self.assertTrue(report["kqueue_poll"])
        self.assertEqual((1, 1), (report["default_read_pollers"], report["default_write_pollers"]))

    def test_must_bind_the_right_values_to_both_flags(self):
        for trunc, append, key in ((512, 1024, "O_APPEND"), (8, 1024, "O_APPEND"), (512, 8, "O_TRUNC")):
            with self.subTest(trunc=trunc, append=append), self.assertRaisesRegex(ValueError, key):
                inspect_runtime_code(counter([(OPEN, file_code(trunc, append)), (POLL, [RET])]), FLAGS)

    def test_rejects_broken_branch_register_or_field_and_ambiguous_code(self):
        for index in (6, 8, 9, 10, 11, 12, 13, 16, 17, 18):
            words = file_code()
            words[index] ^= 1
            with self.subTest(index=index), self.assertRaisesRegex(ValueError, "flag branches"):
                inspect_runtime_code(counter([(OPEN, words), (POLL, [RET])]), FLAGS)
        with self.assertRaisesRegex(ValueError, "flag branches"):
            inspect_runtime_code(counter([(OPEN, file_code() * 2), (POLL, [RET])]), FLAGS)

    def test_requires_text_evidence_inside_the_named_method(self):
        for methods, error in (([(OPEN, file_code())], "KQueuePoller"),
                               ([(POLL, file_code())], "UnixChannelFactory"),
                               ([(OPEN, file_code()[:8]), (POLL, file_code()[8:])], "flag branches"),
                               ([(OPEN, file_code()), (OPEN + "2", [RET])], "ambiguous")):
            with self.subTest(error=error), self.assertRaisesRegex(ValueError, error):
                inspect_runtime_code(counter(methods), FLAGS)

    def test_linux_poller_call_and_unknown_override_both_block_the_object(self):
        for body, error in (([0x97ffffff, RET], "Linux poller policy"), ([RET], "Unverified")):
            with self.subTest(body=body), self.assertRaisesRegex(ValueError, error):
                data = counter([(OPEN, file_code()), (POLL, [RET]), (CPU, [RET]), (DEFAULT, body)])
                inspect_runtime_code(data, FLAGS)

    def test_requires_both_default_count_arguments_even_without_overrides(self):
        for evidence in ([], poller_code(first=0x2a0003e1), poller_code(second=0x52800041), poller_code()[:1]):
            with self.subTest(evidence=evidence), self.assertRaisesRegex(ValueError, "pollerCount"):
                data = counter([(OPEN, file_code()), (POLL, [RET]), *evidence])
                inspect_runtime_code(data, FLAGS)
