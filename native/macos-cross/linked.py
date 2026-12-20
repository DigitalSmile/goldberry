"""Inspect the thin macOS executable written by the Linux LLD probe."""

from hashlib import sha256
from struct import unpack_from

from macho import PAGE_SIZE, require_arm64


def commands(data):
    """Walk load commands after the caller has checked the Mach-O header."""
    count, length = unpack_from("<II", data, 16)
    pos, end = 32, 32 + length
    if end > len(data):
        raise ValueError("Truncated load commands")
    for _ in range(count):
        if pos + 8 > end:
            raise ValueError("Missing load command")
        cmd, size = unpack_from("<II", data, pos)
        if size < 8 or size % 8 or pos + size > end:
            raise ValueError("Invalid load command size")
        yield cmd, pos, size
        pos += size
    if pos != end:
        raise ValueError("Unexpected load command padding")


def symbols(data, table, start, end):
    """Read nlist_64 records and their names within the given file range."""
    offset, count, strings, length = table
    # Native Image writes names before its nlist records. LLD writes them after.
    if not (start <= offset <= offset + count * 16 <= end <= len(data)
            and start <= strings < strings + length <= end
            and (offset + count * 16 <= strings or strings + length <= offset)):
        raise ValueError("Invalid symbol table extent")
    for pos in range(offset, offset + count * 16, 16):
        index, kind, section, desc, value = unpack_from("<IBBHQ", data, pos)
        if index >= length:
            raise ValueError("Invalid symbol name offset")
        first = strings + index
        yield data[first:data.index(b"\0", first, strings + length)], kind, section, desc, value


def _check_fixups(data, offset, size, imports):
    # LC_DYLD_CHAINED_FIXUPS has its own import ordinals. Require LLD's
    # uncompressed DYLD_CHAINED_IMPORT records to agree with nlist_64.
    if size < 28:
        raise ValueError("Truncated chained fixups")
    version, starts, table, strings, count, fmt, compression = unpack_from("<7I", data, offset)
    if ((version, fmt, compression) != (0, 1, 0) or not count
            or not 28 <= starts <= table <= table + count * 4 <= strings < size):
        raise ValueError("Unexpected chained import format")
    seen = set()
    for pos in range(offset + table, offset + table + count * 4, 4):
        record, = unpack_from("<I", data, pos)
        first = offset + strings + (record >> 9)
        name = data[first:data.index(b"\0", first, offset + size)].decode("ascii")
        if imports.get(name) != record & 0xff:
            raise ValueError(f"Unexpected chained import {name}")
        seen.add(name)
    # LLD may retain this lazy binding helper in the symbol table only.
    if imports.keys() - seen - {"dyld_stub_binder"}:
        raise ValueError("Missing chained imports")


def _signature(data, offset, size, text_size):
    """Verify the single ad hoc CodeDirectory produced by LLD, including the last partial page."""
    if size < 108 or offset + size != len(data):
        raise ValueError("Invalid signature extent")
    magic, length, count, slot, rel = unpack_from(">5I", data, offset)
    if (magic, length, count, slot) != (0xfade0cc0, size, 1, 0) or not 20 <= rel <= size - 88:
        raise ValueError("Expected a single CodeDirectory in the embedded signature")
    base = offset + rel
    magic, length, version, flags, hashes, name, special, pages, limit = unpack_from(">9I", data, base)
    # LLD signs 4 KiB blocks even on a 16 KiB macOS target.
    if ((magic, length, version, flags) != (0xfade0c02, size - rel, 0x20400, 0x20002)
            or unpack_from(">4B", data, base + 36) != (32, 2, 0, 12)
            or unpack_from(">3Q", data, base + 64) != (0, text_size, 1)
            or special or limit != offset or pages != (limit + 4095) // 4096
            or name != 88 or hashes <= name or hashes + 32 * pages != length
            or b"\0" not in data[base + name:base + hashes]):
        raise ValueError("Invalid LLD ad hoc CodeDirectory")
    for i in range(pages):
        pos = base + hashes + i * 32
        if sha256(data[i * 4096:min(limit, (i + 1) * 4096)]).digest() != data[pos:pos + 32]:
            raise ValueError(f"Signature mismatch on page {i}")
    return pages


def inspect_executable(data: bytes, heap_bytes: int, providers: dict[str, str]) -> dict:
    """Check the linked Counter against the original heap size and known system imports."""
    require_arm64(data, 2)  # MH_EXECUTE
    flags, = unpack_from("<I", data, 24)
    if not flags & 0x80 or flags & 0x100:  # MH_TWOLEVEL, MH_FORCE_FLAT
        raise ValueError("Expected a two-level namespace")
    end = 32 + unpack_from("<I", data, 20)[0]
    segments = {}
    sections = {}
    ordinal = 0
    libraries = []
    required = {2, 0xe, 0x1d, 0x32, 0x80000028, 0x80000034}
    for cmd, pos, size in commands(data):
        if cmd == 0x19:  # LC_SEGMENT_64
            if size < 72:
                raise ValueError("Truncated segment")
            segment, vm, span, start, length, count = unpack_from("<16s4Q8xI", data, pos + 8)
            segment = segment.rstrip(b"\0")
            if segment in segments or size != 72 + count * 80 or start + length > len(data):
                raise ValueError("Invalid segment extent")
            segments[segment] = start, length
            for at in range(pos + 72, pos + size, 80):
                ordinal += 1
                name, owner, address, n, offset, align, kind = unpack_from("<16s16sQQII8xI", data, at)
                name = name.rstrip(b"\0")
                if name not in (b"__text", b"__svm_heap"):
                    continue
                if (name in sections or owner.rstrip(b"\0") != segment or kind & 0xff or not n
                        or offset < max(start, end) or offset + n > start + length
                        or address != vm + offset - start or address + n > vm + span):
                    raise ValueError("Invalid executable section")
                if name == b"__svm_heap" and (segment != b"__DATA" or n != heap_bytes or align < 14
                                             or (offset | address | n) % PAGE_SIZE):
                    raise ValueError("Expected the original 16 KiB aligned image heap")
                if name == b"__text" and (segment != b"__TEXT" or start != 0):
                    raise ValueError("Invalid executable text segment")
                sections[name] = ordinal, address, offset, n
        elif cmd == 0xc:  # LC_LOAD_DYLIB
            if size < 32 or unpack_from("<I", data, pos + 8)[0] != 24:
                raise ValueError("Invalid dylib command")
            path = data[pos + 24:data.index(b"\0", pos + 24, pos + size)].decode("ascii")
            if (path not in providers.values() or path in libraries or ".." in path.split("/")
                    or not path.startswith(("/usr/lib/", "/System/Library/"))):
                raise ValueError(f"Unexpected dependency {path}")
            libraries.append(path)
        elif cmd in required:
            required.remove(cmd)
            if cmd == 2 and size == 24:  # LC_SYMTAB
                table = unpack_from("<4I", data, pos + 8)
            elif cmd == 0xe and size == 32:  # LC_LOAD_DYLINKER
                if unpack_from("<I20s", data, pos + 8) != (12, b"/usr/lib/dyld".ljust(20, b"\0")):
                    raise ValueError("Unexpected dynamic linker")
            elif cmd == 0x32 and size >= 24:  # LC_BUILD_VERSION
                platform, minimum, sdk, tools = unpack_from("<4I", data, pos + 8)
                if (platform, minimum) != (1, 14 << 16) or size != 24 + 8 * tools:
                    raise ValueError("Expected macOS 14.0 deployment target")
            elif cmd == 0x80000028 and size == 24:  # LC_MAIN
                entry, = unpack_from("<Q", data, pos + 8)
            elif cmd == 0x80000034 and size == 16:  # LC_DYLD_CHAINED_FIXUPS
                fixups, fixup_bytes = unpack_from("<II", data, pos + 8)
            elif cmd == 0x1d and size == 16:  # LC_CODE_SIGNATURE
                signature, signature_bytes = unpack_from("<II", data, pos + 8)
            else:
                raise ValueError(f"Invalid load command {cmd:#x}")
        elif cmd not in (0xb, 0x1b, 0x26, 0x29, 0x80000033):
            raise ValueError(f"Unexpected or duplicate load command {cmd:#x}")
    if required or len(sections) != 2 or b"__LINKEDIT" not in segments:
        raise ValueError("Incomplete executable")
    link, length = segments[b"__LINKEDIT"]
    text, address, offset, n = sections[b"__text"]
    heap_offset = sections[b"__svm_heap"][2]
    if (link + length != len(data) or not offset + n <= heap_offset <= link - heap_bytes
            or not link <= fixups <= fixups + fixup_bytes <= table[0] <= signature):
        raise ValueError("Invalid link edit extent")
    found = False
    imports = {}
    for name, kind, section, desc, value in symbols(data, table, link, signature):
        if name == b"_main":
            if (found or kind != 0xf or section != text or not offset <= entry < offset + n
                    or value != address + entry - offset):
                raise ValueError("LC_MAIN does not match _main")
            found = True
        if kind == 1:  # N_UNDF | N_EXT
            symbol = name.decode("ascii")
            index = desc >> 8
            if (section or value or not 1 <= index <= len(libraries)
                    or providers.get(symbol) != libraries[index - 1]):
                raise ValueError(f"Unexpected import {symbol}")
            imports[symbol] = index
    if not found:
        raise ValueError("Missing _main")
    _check_fixups(data, fixups, fixup_bytes, imports)
    pages = _signature(data, signature, signature_bytes, segments[b"__TEXT"][1])
    return {"architecture": "arm64", "filetype": "MH_EXECUTE", "entry": "_main", "minimum_macos": "14.0",
            "heap_bytes": heap_bytes, "heap_offset": heap_offset, "dependencies": libraries,
            "imports": {name: libraries[i - 1] for name, i in imports.items()}, "signature_pages": pages,
            "sha256": sha256(data).hexdigest(), "bytes": len(data), "linked": True, "executed": False}
