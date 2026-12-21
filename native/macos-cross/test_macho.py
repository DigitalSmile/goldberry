from pathlib import Path
from struct import pack, pack_into, unpack_from
import tempfile
import unittest

from cross import inspect_application
from emit import DARWIN, emit
from macho import PAGE_SIZE, inspect_image, macos_object


TEXT = 32 + 72
HEAP = TEXT + 80
SYMTAB = HEAP + 80
PAYLOAD = SYMTAB + 24
SYMBOL = PAYLOAD + 24


def image():
    # Like Native Image, place code before the heap on disk but after it in memory.
    strings = b"\0_run_main\0"
    header = pack("<8I", 0xFEEDFACF, 0x100000C, 0, 1, 2, PAYLOAD - 32, 0, 0)
    segment = pack("<II16x4Q4I", 0x19, 72 + 160, 4096, 16, PAYLOAD, 16, 7, 7, 2, 0)
    text = pack("<16s16sQQ8I", b"__text", b"__TEXT", 4104, 8, PAYLOAD, 2,
                PAYLOAD + 16, 1, 0x80000000, 0, 0, 0)
    heap = pack("<16s16sQQI28x", b"__svm_heap", b"__DATA", 4096, 8, PAYLOAD + 8)
    table = pack("<6I", 2, 24, SYMBOL, 1, SYMBOL + 16, len(strings))
    payload = b"\0" * 16 + pack("<II", 0, 0x2C000000)
    symbol = pack("<IBBHQ", 1, 0xF, 1, 0, 4108)
    return header + segment + text + heap + table + payload + symbol + strings


class MachOTest(unittest.TestCase):
    @staticmethod
    def aligned():
        # Preserve a 25i6-like gap between the commands and the first payload.
        page = PAGE_SIZE
        data = bytearray(image()[:PAYLOAD]) + bytearray(page * 3 - PAYLOAD)
        data += image()[PAYLOAD + 16:].replace(b"_run_main", b"_main\0\0\0\0")
        pack_into("<4Q", data, 32 + 24, page, 2 * page, page, 2 * page)
        pack_into("<QQIII", data, TEXT + 32, 2 * page, page, page, 14, 3 * page)
        pack_into("<QQII", data, HEAP + 32, page, page, 2 * page, 14)
        pack_into("<III", data, SYMTAB + 8, 3 * page + 8, 1, 3 * page + 24)
        pack_into("<Q", data, 3 * page + 16, 2 * page + 4)
        return bytes(data)

    def test_platform_command_preserves_payload_and_symbol_offsets(self):
        original = self.aligned()
        tagged = macos_object(original)
        self.assertEqual((3, PAYLOAD - 32 + 24), unpack_from("<II", tagged, 16))
        self.assertEqual((0x32, 24, 1, 14 << 16, 0, 0), unpack_from("<6I", tagged, PAYLOAD))
        self.assertEqual(original[PAYLOAD + 24:], tagged[PAYLOAD + 24:])
        self.assertEqual(inspect_image(original, "_main"), inspect_image(tagged, "_main"))
        with self.assertRaisesRegex(ValueError, "Unexpected load command"):
            macos_object(tagged)

    def test_platform_command_requires_aligned_sections_and_free_space(self):
        for index, value, error in ((TEXT + 52, 16, "alignment"), (HEAP + 40, 123, "heap size"),
                                    (PAYLOAD, 1, "padding")):
            data = bytearray(self.aligned())
            pack_into("<I", data, index, value)
            with self.subTest(index=index), self.assertRaisesRegex(ValueError, error):
                macos_object(data)
        data = bytearray(self.aligned())
        pack_into("<II", data, 16, 3, PAYLOAD - 32 + 16)
        pack_into("<4I", data, PAYLOAD, 0x26, 16, PAYLOAD + 20, 8)
        with self.assertRaisesRegex(ValueError, "padding"):
            macos_object(data)

    def test_counter_needs_both_app_markers_and_foreign_registrations(self):
        log = "128 downcalls and 25 upcalls registered for foreign access"
        data = image() + b"com.example.hello.Hello\0Goldberry counter smoke passed\0libgoldberry.dylib\0"
        with self.assertRaisesRegex(ValueError, "Counter"):
            inspect_application(image(), log, "_run_main", counter=True)
        for bad in ("", log.replace("25", "0"), log.replace("128", "0")):
            with self.assertRaisesRegex(ValueError, "FFM"):
                inspect_application(data, bad, "_run_main", counter=True)
        result = inspect_application(data + b"LinuxFileSystemProvider", log, "_run_main", counter=True)
        self.assertEqual((128, 25), (result["downcalls"], result["upcalls"]))
        self.assertEqual(["LinuxFileSystemProvider"], result["class_names_present"])
        self.assertFalse(result["linked"])
        self.assertFalse(result["executed"])

    def test_executable_requires_file_and_socket_smoke_checks(self):
        log = "128 downcalls and 25 upcalls registered for foreign access"
        data = image().replace(b"_run_main", b"_main\0\0\0\0")
        data += b"com.example.hello.Hello\0Goldberry counter smoke passed\0libgoldberry.dylib\0"
        for check in ("file", "socket"):
            with self.assertRaisesRegex(ValueError, "Missing " + check):
                inspect_application(data, log, "_main", counter=True)
            data += f"Goldberry {check} smoke passed\0".encode()
        self.assertEqual("_main", inspect_application(data, log, "_main", counter=True)["entry"])

    def test_gradle_executable_has_no_fixture_markers_but_still_requires_native_resources(self):
        log = "1 downcalls and 2 upcalls registered for foreign access"
        data = image().replace(b"_run_main", b"_main\0\0\0\0")
        with self.assertRaisesRegex(ValueError, "libgoldberry.dylib"):
            inspect_application(data, log, "_main")
        report = inspect_application(data + b"libgoldberry.dylib", log, "_main")
        self.assertEqual("_main", report["entry"])

    def test_unsafe_deferred_selector_initialization_is_rejected(self):
        data = image() + b"java.nio.channels.spi.SelectorProvider.Holder.INSTANCE must be initialized during image generation"
        with self.assertRaisesRegex(ValueError, "selector initialization"):
            inspect_application(data, "", "_run_main", counter=True)

    def test_image(self):
        self.assertEqual({"architecture": "arm64", "filetype": "MH_OBJECT", "entry": "_run_main",
                          "text_bytes": 8, "heap_bytes": 8, "relocations": 1, "symbols": 1, "imports": []},
                         inspect_image(image()))

    def test_imports_use_only_undefined_external_symbols(self):
        obj = bytearray(image())
        name = b"_Java_sun_nio_ch_KQueue_poll\0"
        obj[SYMBOL + 16:SYMBOL + 16] = pack("<IBBHQ", 11, 1, 0, 0, 0)
        obj += name
        pack_into("<III", obj, SYMTAB + 12, 2, SYMBOL + 32, 11 + len(name))
        self.assertEqual([name[:-1].decode()], inspect_image(obj)["imports"])

    def test_executable_and_shared_entries_are_distinct(self):
        direct = image().replace(b"_run_main", b"_main\0\0\0\0")
        self.assertEqual("_main", inspect_image(direct, "_main")["entry"])
        with self.assertRaisesRegex(ValueError, "Missing external _main"):
            inspect_image(image(), "_main")
        with self.assertRaisesRegex(ValueError, "Missing external _run_main"):
            inspect_image(direct, "_run_main")

    def test_launcher_only_imports_run_main(self):
        with tempfile.TemporaryDirectory() as tmp:
            obj = Path(tmp) / "launcher.o"
            emit(DARWIN, obj)
            with self.assertRaises(ValueError):
                inspect_image(obj.read_bytes())

    def test_truncation(self):
        obj = image()
        for end in range(len(obj)):
            with self.subTest(end=end), self.assertRaises(ValueError):
                inspect_image(obj[:end])

    def test_rejects_invalid_object_layout(self):
        for offset, value in (
            (4, 0x1000007), (12, 6),                     # x64, MH_DYLIB
            (16, 3), (36, 0), (32 + 64, 3),              # command and section counts
            (32 + 48, 0xFFFF), (TEXT + 48, PAYLOAD - 1),  # segment and section extents
            (TEXT + 40, 0), (HEAP + 40, 0), (HEAP, 0),   # missing text or heap
            (HEAP + 48, PAYLOAD), (HEAP + 64, 1),        # alias or zero-fill
            (TEXT + 56, SYMBOL), (TEXT + 60, 0),         # aliased or absent relocations
            (PAYLOAD + 16, 7), (HEAP + 32, 0),           # invalid relocation or heap address
            (SYMTAB + 8, 0), (SYMTAB + 12, 2), (SYMTAB + 20, 10),
            (SYMBOL, 11), (SYMBOL + 8, 4), (SYMBOL + 8, 4112),
        ):
            with self.subTest(offset=offset, value=value), self.assertRaises(ValueError):
                obj = bytearray(image())
                pack_into("<I", obj, offset, value)
                inspect_image(obj)

    def test_entry_must_be_a_public_definition_in_text(self):
        for kind, section in ((1, 0), (0xE, 1), (0x1F, 1), (0xF, 2), (0xF, 3)):
            with self.subTest(kind=kind, section=section), self.assertRaises(ValueError):
                obj = bytearray(image())
                pack_into("<BB", obj, SYMBOL + 4, kind, section)
                inspect_image(obj)
        with self.assertRaises(ValueError):
            inspect_image(image().replace(b"_run_main", b"_not_main"))


if __name__ == "__main__":
    unittest.main()
