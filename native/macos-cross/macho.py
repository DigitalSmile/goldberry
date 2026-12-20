"""Check the relocatable Mach-O emitted by Native Image before handing it to a linker."""

from struct import pack, pack_into, unpack_from


PAGE_SIZE = 16384
# LC_BUILD_VERSION for macOS 14. No SDK was used to compile this object.
MACOS_VERSION = pack("<6I", 0x32, 24, 1, 14 << 16, 0, 0)


def macos_object(data: bytes) -> bytes:
    """Add the deployment target in the private 25i6 writer's header padding."""
    inspect_image(data, "_main")
    count, length = unpack_from("<II", data, 16)
    end = 32 + length
    pos = 32
    # Accept only commands whose payload offsets we can check. Every file
    # reference keeps its original offset when the new command is inserted.
    first = len(data)
    for _ in range(count):
        kind, size = unpack_from("<II", data, pos)
        if kind == 0x19:  # LC_SEGMENT_64
            first = min(first, unpack_from("<Q", data, pos + 40)[0])
            for section in range(pos + 72, pos + size, 80):
                name, addr, n, offset, align, rel, nr = unpack_from("<16s16xQQ4I", data, section)
                if align != 14 or addr % PAGE_SIZE or offset % PAGE_SIZE:
                    raise ValueError("Expected 16 KiB section alignment")
                if name.rstrip(b"\0") == b"__svm_heap" and n % PAGE_SIZE:
                    raise ValueError("Unaligned image heap size")
                if nr:
                    first = min(first, rel)
        elif kind == 2:  # LC_SYMTAB
            symbols, strings = unpack_from("<I4xI", data, pos + 8)
            first = min(first, symbols, strings)
        elif kind == 0x26 and size == 16:  # LC_FUNCTION_STARTS
            offset, n = unpack_from("<II", data, pos + 8)
            if offset + n > len(data):
                raise ValueError("Invalid function starts")
            first = min(first, offset)
        else:
            raise ValueError(f"Unexpected load command {kind:#x} in untagged object")
        pos += size
    limit = end + len(MACOS_VERSION)
    if limit > first or any(data[end:limit]):
        raise ValueError("No empty padding for macOS load command")
    result = bytearray(data)
    pack_into("<II", result, 16, count + 1, length + len(MACOS_VERSION))
    result[end:limit] = MACOS_VERSION
    return bytes(result)


def require_arm64(data, kind):
    # Thin 64-bit Mach-O. Distinguish MH_OBJECT from MH_DYLIB.
    if len(data) < 32 or unpack_from("<II4xI", data) != (0xFEEDFACF, 0x100000C, kind):
        raise ValueError(f"Expected arm64 Mach-O of type {kind}")


def inspect_image(data: bytes, entry: str = "_run_main") -> dict:
    """Return structural evidence for a Darwin arm64 Native Image object."""
    if entry not in ("_main", "_run_main"):
        raise ValueError("Unsupported entry point")
    encoded_entry = entry.encode("ascii") + b"\0"
    require_arm64(data, 1)  # MH_OBJECT
    commands, command_bytes = unpack_from("<II", data, 16)
    pos = 32
    end = pos + command_bytes
    if end > len(data):
        raise ValueError("Truncated Mach-O load commands")

    ranges = []

    def payload(start, size):
        if start < end or start + size > len(data):
            raise ValueError("Mach-O data outside the object")
        ranges.append((start, start + size))

    symtab = None
    sections = {}
    ordinal = relocations = 0
    for _ in range(commands):
        if pos + 8 > end:
            raise ValueError("Truncated Mach-O load command")
        cmd, size = unpack_from("<II", data, pos)
        if size < 8 or size % 8 or pos + size > end:
            raise ValueError("Invalid Mach-O load command size")
        if cmd == 0x19:  # LC_SEGMENT_64
            if size < 72:
                raise ValueError("Truncated Mach-O segment")
            vm, span, start, length, count = unpack_from("<4Q8xI", data, pos + 24)
            if size != 72 + count * 80 or start + length > len(data) or (length and start < end):
                raise ValueError("Invalid Mach-O segment extent or section count")
            for section in range(pos + 72, pos + size, 80):
                ordinal += 1  # n_sect is one-based across all segments.
                name, addr, n, offset, rel, nr, flags = unpack_from(
                    "<16s16xQQI4xIII", data, section)
                name = name.rstrip(b"\0")
                kind = flags & 0xFF
                if n and (addr < vm or addr + n > vm + span):
                    raise ValueError("Invalid Mach-O section address")
                if n and kind not in (1, 0xC, 0x12):  # Zero-fill has no file payload.
                    if offset < start or offset + n > start + length:
                        raise ValueError("Mach-O section outside its segment")
                    payload(offset, n)
                if name in (b"__text", b"__svm_heap"):
                    if name in sections or kind or not n:
                        raise ValueError("Invalid Native Image section")
                    sections[name] = ordinal, addr, n
                if nr:
                    payload(rel, nr * 8)
                    for record in range(rel, rel + nr * 8, 8):
                        at, info = unpack_from("<II", data, record)
                        width = 1 << ((info >> 25) & 3)
                        if at + width > n:
                            raise ValueError("Mach-O relocation outside its section")
                    relocations += nr
        elif cmd == 2:  # LC_SYMTAB
            if symtab is not None or size != 24:
                raise ValueError("Invalid Mach-O symbol table command")
            symtab = unpack_from("<IIII", data, pos + 8)
        pos += size

    if pos != end or symtab is None:
        raise ValueError("Invalid load commands or missing symbol table")
    if len(sections) != 2 or not relocations:
        raise ValueError("Expected Native Image __text, __svm_heap and relocations")
    symbols, count, strings, length = symtab
    payload(symbols, count * 16)
    payload(strings, length)
    ranges.sort()
    if any(a[1] > b[0] for a, b in zip(ranges, ranges[1:])):
        raise ValueError("Overlapping Mach-O payloads")
    if not length or data[strings + length - 1]:
        raise ValueError("Unterminated Mach-O string table")

    text, address, text_bytes = sections[b"__text"]
    found = False
    imports = set()
    for pos in range(symbols, symbols + count * 16, 16):
        index, kind, section, value = unpack_from("<IBB2xQ", data, pos)
        if index >= length or section > ordinal or (kind & 0xE == 0xE) != bool(section):
            raise ValueError("Invalid Mach-O symbol index")
        if kind == 1:  # N_UNDF | N_EXT
            start = strings + index
            imports.add(data[start:data.index(b"\0", start)].decode("ascii"))
        if data.startswith(encoded_entry, strings + index, strings + length):
            # N_SECT | N_EXT, defined in the code section, with public visibility.
            if found or kind != 0xF or section != text or not address <= value < address + text_bytes:
                raise ValueError(f"Invalid {entry} definition")
            found = True
    if not found:
        raise ValueError(f"Missing external {entry}")
    return {"architecture": "arm64", "filetype": "MH_OBJECT", "entry": entry,
            "text_bytes": text_bytes, "heap_bytes": sections[b"__svm_heap"][2],
            "relocations": relocations, "symbols": count, "imports": sorted(imports)}
