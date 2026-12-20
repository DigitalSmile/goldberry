from hashlib import sha256
from struct import pack, pack_into
import unittest

from linked import inspect_executable
from macho import PAGE_SIZE

SYSTEM = "/usr/lib/libSystem.B.dylib"
PROVIDERS = {"_read": SYSTEM}
BASE = 1 << 32
ENTRY = PAGE_SIZE - 8
LINK = 2 * PAGE_SIZE
TABLE = LINK + 48
SIGNATURE = LINK + 96


def executable():
    """Minimal LLD layout with one imported symbol and a partial final hash block."""
    pages = (SIGNATURE + 4095) // 4096
    size = 128 + pages * 32
    text = pack("<II16s4Q4I", 0x19, 152, b"__TEXT", BASE, PAGE_SIZE, 0, PAGE_SIZE, 5, 5, 1, 0)
    text += pack("<16s16sQQII24x", b"__text", b"__TEXT", BASE + ENTRY, 8, ENTRY, 2)
    heap = pack("<II16s4Q4I", 0x19, 152, b"__DATA", BASE + PAGE_SIZE, PAGE_SIZE, PAGE_SIZE,
                PAGE_SIZE, 3, 3, 1, 0)
    heap += pack("<16s16sQQII24x", b"__svm_heap", b"__DATA", BASE + PAGE_SIZE, PAGE_SIZE, PAGE_SIZE, 14)
    length = SIGNATURE + size - LINK
    link = pack("<II16s4Q4I", 0x19, 72, b"__LINKEDIT", BASE + LINK, length, LINK, length, 1, 1, 0, 0)
    strings = b"\0_main\0_read\0"
    commands = [
        text, heap, link,
        pack("<6I", 2, 24, TABLE, 2, TABLE + 32, len(strings)),
        pack("<III12x32s", 0xc, 56, 24, SYSTEM.encode()),
        pack("<III20s", 0xe, 32, 12, b"/usr/lib/dyld"),
        pack("<6I", 0x32, 24, 1, 14 << 16, 14 << 16, 0),
        pack("<IIQQ", 0x80000028, 24, ENTRY, 0),
        pack("<4I", 0x80000034, 16, LINK, 48),
        pack("<4I", 0x1d, 16, SIGNATURE, size),
    ]
    header = pack("<8I", 0xfeedfacf, 0x100000c, 0, 2, len(commands), sum(map(len, commands)), 0x200085, 0)
    data = bytearray((header + b"".join(commands)).ljust(LINK, b"\0"))
    data += pack("<9I12s", 0, 28, 32, 36, 1, 1, 0, 0, 1, b"_read")
    data += pack("<IBBHQ", 1, 0xf, 1, 0, BASE + ENTRY)
    data += pack("<IBBHQ", 7, 1, 0, 1 << 8, 0) + strings.ljust(16, b"\0")
    hashes = b"".join(sha256(data[i:i + 4096]).digest() for i in range(0, SIGNATURE, 4096))
    data += pack(">5I4x", 0xfade0cc0, size, 1, 0, 24)
    data += pack(">9I4B24x3Q16s", 0xfade0c02, size - 24, 0x20400, 0x20002, 104, 88, 0, pages,
                 SIGNATURE, 32, 2, 0, 12, 0, PAGE_SIZE, 1, b"Counter")
    return data + hashes


class LinkedTest(unittest.TestCase):
    def test_inspects_the_signed_executable_without_launching_it(self):
        image = bytes(executable())
        result = inspect_executable(image, PAGE_SIZE, PROVIDERS)
        self.assertEqual(result["imports"], PROVIDERS)
        self.assertEqual(result["dependencies"], [SYSTEM])
        self.assertEqual(result["heap_offset"], PAGE_SIZE)
        self.assertEqual(result["signature_pages"], 9)
        self.assertEqual(result["sha256"], sha256(image).hexdigest())
        self.assertTrue(result["linked"])
        self.assertFalse(result["executed"])

    def test_bad_header_entry_heap_or_table(self):
        heap = 32 + 152 + 72
        for offset, value, reason in (
                (4, 0x1000007, "arm64"), (24, 0, "two-level"), (36, 1, "command"),
                (TABLE + 8, ENTRY + 4, "LC_MAIN"), (heap + 52, 12, "aligned"),
                (heap + 48, LINK, "section"), (heap + 40, 0, "section"),
                (TABLE, 999, "symbol name")):
            with self.subTest(offset=offset), self.assertRaisesRegex(ValueError, reason):
                data = executable()
                pack_into("<I", data, offset, value)
                inspect_executable(data, PAGE_SIZE, PROVIDERS)
        with self.assertRaisesRegex(ValueError, "heap"):
            inspect_executable(executable(), PAGE_SIZE * 2, PROVIDERS)

    def test_imports_must_match_both_ordinals_and_known_system_libraries(self):
        for offset, reason in ((TABLE + 23, "Unexpected import"), (LINK + 32, "chained import"),
                               (LINK + 37, "chained import")):
            with self.subTest(offset=offset), self.assertRaisesRegex(ValueError, reason):
                data = executable()
                data[offset] = 2
                inspect_executable(data, PAGE_SIZE, PROVIDERS)
        bad = SYSTEM.replace("/usr/", "/tmp/")
        data = executable().replace(SYSTEM.encode(), bad.encode())
        with self.assertRaisesRegex(ValueError, "dependency"):
            inspect_executable(data, PAGE_SIZE, {"_read": bad})

    def test_detects_damaged_directory_and_changed_payload_including_last_page(self):
        for location in (ENTRY, PAGE_SIZE, SIGNATURE - 1, SIGNATURE, SIGNATURE + 36, -1):
            with self.subTest(location=location), self.assertRaisesRegex(ValueError, "Signature|CodeDirectory"):
                data = executable()
                data[location] ^= 1
                inspect_executable(data, PAGE_SIZE, PROVIDERS)
