"""Inspect the application's analysis results, initial heap and arm64 code before linking."""

from bisect import bisect_right
import csv
from struct import unpack_from

from linked import commands, symbols
from macho import require_arm64


MAC_LINKER = "jdk.internal.foreign.abi.aarch64.macos.MacOsAArch64Linker"
REQUIRED_METHODS = {
    "sun.nio.fs.UnixChannelFactory.open",
    "sun.nio.fs.MacOSXFileSystemProvider.newFileSystem",
    "sun.nio.ch.KQueuePoller.poll",
    MAC_LINKER + ".arrangeDowncall",
}
# Only platform implementations in the JDK. An app may legitimately have
# its own Linux-named classes, constants and resources in a portable JAR.
HOST_PREFIXES = ("sun.nio.fs.Linux", "sun.nio.ch.EPoll", "sun.nio.ch.Linux", "jdk.net.Linux",
                 "sun.nio.fs.Windows", "sun.nio.ch.Windows", "sun.nio.ch.WEPoll", "jdk.net.Windows",
                 "java.io.WinNTFileSystem", "sun.security.mscapi.", "jdk.internal.foreign.abi.x64.",
                 "jdk.internal.foreign.abi.aarch64.linux.")


def inspect_analysis(reports):
    """Read the current build's private reports. Never infer execution from raw object strings."""
    def single(pattern):
        matches = list(reports.glob(pattern))
        if len(matches) != 1:
            raise ValueError(f"Expected one Native Image report matching {pattern}")
        return matches[0]

    with single("call_tree_methods_*.csv").open(newline="", encoding="utf-8") as stream:
        reader = csv.DictReader(stream)
        if not {"Name", "Type"}.issubset(reader.fieldnames or ()):
            raise ValueError("Cannot read Native Image method report")
        found = set()
        for row in reader:
            if not row["Type"] or not row["Name"]:
                raise ValueError("Incomplete method in Native Image report")
            method = row["Type"] + "." + row["Name"]
            if row["Type"].startswith(HOST_PREFIXES):
                raise ValueError(f"Host method reachable in Darwin image: {method}")
            if method in REQUIRED_METHODS:
                found.add(method)
        if missing := REQUIRED_METHODS - found:
            raise ValueError(f"Missing target method evidence: {sorted(missing)}")

    with single("histogram_*.txt").open(encoding="utf-8") as stream:
        if (stream.readline().strip() != "=== Total ==="
                or stream.readline().split() != ["Count", "Size", "Size%", "Cum%", "Class"]):
            raise ValueError("Cannot read Native Image heap histogram")
        linkers = 0
        for line in stream:
            if line.startswith("==="):
                break
            if not line.strip():
                continue
            fields = line.split(maxsplit=4)
            if len(fields) != 5 or not fields[0].isdigit():
                raise ValueError("Invalid image heap histogram entry")
            name = fields[-1].strip()
            if name.startswith(HOST_PREFIXES):
                raise ValueError(f"Host type in Darwin image heap: {name}")
            if name == MAC_LINKER:
                linkers += int(fields[0])
        if not linkers:
            raise ValueError("Cannot verify Apple Silicon FFM linker in image heap")
    return {"reachable_target_methods": sorted(found), "heap_mac_linkers": linkers}


def _text_symbols(data):
    """Use the object's section ordinal and VM address, not the file offset, for n_value."""
    require_arm64(data, 1)
    table = text = None
    ordinal = 0
    for cmd, pos, size in commands(data):
        if cmd == 2 and size == 24:
            table = unpack_from("<4I", data, pos + 8)
        elif cmd == 0x19:
            if size < 72 or size != 72 + 80 * unpack_from("<I", data, pos + 64)[0]:
                raise ValueError("Invalid segment for runtime inspection")
            for section in range(pos + 72, pos + size, 80):
                ordinal += 1
                name, addr, length, offset = unpack_from("<16s16xQQI", data, section)
                if name.rstrip(b"\0") == b"__text":
                    if text or offset + length > len(data):
                        raise ValueError("Invalid runtime code section")
                    text = ordinal, addr, length, offset
    if not text or not table:
        raise ValueError("Missing runtime code or symbols")
    number, base, length, offset = text
    entries = [(name, addr) for name, kind, section, _, addr in symbols(data, table, 0, len(data))
               if section == number and kind in (0xE, 0xF)]
    ends = sorted({addr for _, addr in entries} | {base + length})
    if ends[0] < base or ends[-1] > base + length:
        raise ValueError("Symbol outside runtime code")

    def body(addr):
        if addr == ends[-1]:
            raise ValueError("Missing runtime method body")
        size = ends[bisect_right(ends, addr)] - addr
        if (addr | size) & 3:
            raise ValueError("Unaligned arm64 method")
        return unpack_from(f"<{size // 4}I", data, offset + addr - base)

    return entries, body


def _signed(value, bits):
    sign = 1 << (bits - 1)
    return (value & (sign - 1)) - (value & sign)


def _field_test(words, i):
    # LDRB Wt, [Xn, #field]; AND Wt, Wt, #0xff; CBZ Wt, skip
    load, mask, branch = words[i:i + 3]
    reg = load & 31
    if (load & 0xffc00000 == 0x39400000 and reg != 31
            and mask == 0x12001c00 | reg << 5 | reg
            and branch & 0xff00001f == 0x34000000 | reg):
        return (load >> 5) & 31, (load >> 10) & 4095
    return None


def _skips_add(words, cbz):
    # An untaken flag skips exactly the ADD. The compiler can use a cold
    # branch back to the continuation, optionally duplicating a stack store.
    skip = cbz + _signed(words[cbz] >> 5, 19)
    resume = cbz + 2
    if not 0 <= skip < len(words):
        return False
    if skip == resume:
        return True
    if words[skip] == words[resume] and words[skip] & 0xffc003e0 == 0xb90003e0:
        skip += 1
        resume += 1
    return (skip < len(words) and words[skip] >> 26 == 0b000101
            and skip + _signed(words[skip], 26) == resume)


def _file_flags(words):
    # Recognize the read/write tests, then truncateExisting and append on
    # the same Flags object. Infer the header size and registers from code.
    # Darwin's O_TRUNC equals Linux's O_APPEND, so literal searches are unsafe.
    layouts = set()
    matches = []
    for i in range(len(words) - 8):
        first = _field_test(words, i)
        if first is None:
            continue
        base, field = first
        if _field_test(words, i + 3) == (base, field + 1):
            layouts.add((base, field))
        if (base, field - 3) not in layouts or _field_test(words, i + 4) != (base, field - 1):
            continue
        trunc, append = words[i + 3], words[i + 7]
        reg = trunc & 31
        # Both ADD Wd, Wd, #imm12 instructions must update the same flags.
        if (reg != 31 and reg != base and reg not in (words[i] & 31, words[i + 4] & 31)
                and all(w & 0xffc003ff == 0x11000000 | reg << 5 | reg for w in (trunc, append))
                and _skips_add(words, i + 2) and _skips_add(words, i + 6)):
            matches.append({"O_APPEND": (append >> 10) & 4095, "O_TRUNC": (trunc >> 10) & 4095})
    if len(matches) != 1:
        raise ValueError("Cannot verify UnixChannelFactory.open flag branches in arm64 code")
    return matches[0]


def _calls(addr, words):
    # BL imm26 uses a signed displacement in instructions from this PC.
    for i, word in enumerate(words):
        if word >> 26 == 0b100101:
            yield i, addr + 4 * (i + _signed(word, 26))


def _check_pollers(entries, body):
    cpus = {addr for name, addr in entries if name.startswith(b"_Runtime_availableProcessors_")}
    counts = {addr for name, addr in entries if name.startswith(b"_Poller$Pollers_pollerCount_")}
    defaults = []
    for name, addr in entries:
        if name.startswith((b"_DefaultPollerProvider_defaultReadPollers_", b"_DefaultPollerProvider_defaultPollerMode_")):
            if any(target in cpus for _, target in _calls(addr, body(addr))):
                raise ValueError("Linux poller policy calls Runtime.availableProcessors in the image")
            raise ValueError("Unverified DefaultPollerProvider override in arm64 code")
        if name.startswith(b"_Poller$Pollers_"):
            words = body(addr)
            for i, target in _calls(addr, words):
                if target in counts:
                    defaults.append(words[i - 1] if i else None)
    if not any(name.startswith(b"_KQueuePoller_poll_") for name, _ in entries):
        raise ValueError("Missing KQueuePoller.poll code symbol")
    # In this Counter profile, pollerCount(String,int) takes its second
    # argument in W1. Darwin inherits one reader and one writer. Check
    # the two actual call sites, even if the provider methods were inlined.
    # Accept ORR W1,WZR,#1 and MOVZ W1,#1. These are defaults only, before
    # user overrides via jdk.readPollers and jdk.writePollers.
    if len(counts) != 1 or len(defaults) != 2 or any(w not in (0x320003e1, 0x52800021) for w in defaults):
        raise ValueError("Cannot verify both Darwin pollerCount defaults in arm64 code")


def inspect_runtime_code(data: bytes, flags: dict[str, int]) -> dict:
    """Inspect a structurally checked Counter object. Unknown code shapes fail closed."""
    entries, body = _text_symbols(data)
    opens = [addr for name, addr in entries if name.startswith(b"_UnixChannelFactory_open_")]
    if len(opens) != 1:
        raise ValueError("Missing or ambiguous UnixChannelFactory.open code symbol")
    observed = _file_flags(body(opens[0]))
    for key, actual in observed.items():
        if flags.get(key) != actual:
            raise ValueError(f"UnixChannelFactory.open emitted {key}={actual}, target requires {flags.get(key)}")
    _check_pollers(entries, body)
    return {"open_flags": observed, "kqueue_poll": True, "default_read_pollers": 1, "default_write_pollers": 1}
