package dev.goldberry.prototype;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// Inspects an AMD64 COFF object for a Native Image executable before the Windows link.
record WindowsObject(int sections, int textBytes, int symbols, int undefined, int relocations, int unwindRecords) {
    private record Section(int index, int size, int data, int relocations) {}

    public static void main(String[] args) throws IOException {
        if (args.length != 2) throw new IllegalArgumentException("Expected object and Windows JDK");
        var object = Path.of(args[0]);
        var names = new HashSet<String>();
        var result = inspect(Files.readAllBytes(object), names);
        require(result.unwindRecords > 0, "Missing Windows unwind data");
        var libraries = Path.of(args[1], "lib");
        var exports = new HashSet<>(Files.readAllLines(libraries.resolve("svm/clibraries/windows-amd64/jvm.lib.symbols")));
        for (var lib : List.of("java", "net", "extnet", "nio", "zip", "prefs", "sunmscapi",
                "management", "management_ext")) {
            exports.addAll(Files.readAllLines(libraries.resolve("static/windows-amd64/" + lib + ".lib.symbols")));
        }
        verifyProviders(names, exports, object.getFileName().toString());
        System.out.println(result);
    }

    static void verifyProviders(Set<String> names, Set<String> exports, String object) throws IOException {
        for (var name : names) {
            if (name.startsWith("Java_")) require(exports.contains(name), "Unknown Windows JNI symbol " + name);
            require(!name.startsWith("LinuxFileSystem") && !name.startsWith("UnixFileSystem")
                    && !name.startsWith("NativePRNG") && !name.startsWith("EPoll") && !name.startsWith("SysVx64Linker")
                    && !name.startsWith("MacOSXFileSystem") && !name.startsWith("KQueue")
                    && !name.startsWith("MacOsAArch64Linker") && !name.startsWith("LinuxAArch64Linker"),
                    "Host provider in Windows object " + name);
        }
        for (var prefix : List.of("WindowsFileSystemProvider_", "Windowsx64Linker_", "Java_java_io_WinNTFileSystem_",
                "Java_sun_security_provider_NativeSeedGenerator_nativeGenerateSeed")) {
            require(names.stream().anyMatch(name -> name.startsWith(prefix)), "Missing Windows symbol " + prefix);
        }
        // Native Image can eliminate the entire poller or process environment from a small application.
        // The two reference programs deliberately exercise both, so require them even if all traces disappear.
        var reference = object.equals("probe.obj") || object.equals("counter.obj");
        if (reference || names.stream().anyMatch(name -> name.startsWith("Poller_") || name.startsWith("Poller$")
                || name.startsWith("DefaultPollerProvider_"))) {
            require(names.stream().anyMatch(name -> name.startsWith("WEPollPoller_")), "Missing Windows symbol WEPollPoller_");
        }
        if (reference || names.stream().anyMatch(name -> name.startsWith("ProcessEnvironment_")
                || name.startsWith("ProcessEnvironment$"))) {
            require(names.contains("Java_java_lang_ProcessEnvironment_environmentBlock"), "Missing Windows environmentBlock");
        }
        for (var symbol : List.of("WSAGetLastError", "JNI_OnLoad_sunmscapi", "Java_sun_security_mscapi_PRNG_getContext",
                "Java_sun_security_mscapi_PRNG_generateSeed", "Java_sun_security_mscapi_PRNG_releaseContext")) {
            require(names.contains(symbol), "Missing Windows symbol " + symbol);
        }
        if (object.equals("probe.obj")) {
            require(names.stream().anyMatch(name -> name.startsWith("Iocp_")), "Missing IOCP");
        } else if (object.equals("counter.obj")) {
            require(names.stream().anyMatch(name -> name.startsWith("Counter_bindings_"))
                    && names.stream().anyMatch(name -> name.startsWith("Counter$Commands_actions_")),
                    "Missing woven Counter bindings or actions");
        }
    }

    static WindowsObject inspect(byte[] bytes) throws IOException {
        return inspect(bytes, new HashSet<>());
    }

    private static WindowsObject inspect(byte[] bytes, Set<String> names) throws IOException {
        var file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        require(bytes.length >= 20 && file.getChar(0) == 0x8664 && file.getChar(16) == 0
                && (file.getChar(18) & 2) == 0, "Expected a relocatable AMD64 COFF object");
        int count = file.getChar(2);
        int table = file.getInt(8);
        int symbols = file.getInt(12);
        int header = 20 + 40 * count;
        require(table >= header && symbols > 0 && table + 18L * symbols + 4 <= bytes.length,
                "Invalid COFF symbol table");
        int strings = table + 18 * symbols;
        int length = file.getInt(strings);
        require(length >= 4 && length <= bytes.length - strings && bytes[strings + length - 1] == 0,
                "Invalid COFF string table");

        Section text = null;
        Section xdata = null;
        Section pdata = null;
        int relocations = 0;
        for (int i = 1; i <= count; i++) {
            int section = 20 + (i - 1) * 40;
            var name = new String(bytes, section, 8, StandardCharsets.US_ASCII).trim();
            int size = file.getInt(section + 16);
            int data = file.getInt(section + 20);
            int rel = file.getInt(section + 24);
            int flags = file.getInt(section + 36);
            require(size >= 0 && (size == 0 || data >= header && size <= bytes.length - data),
                    "Invalid COFF section " + name);
            int entries = file.getChar(section + 32);
            if ((flags & 0x01000000) != 0) {
                // Extended COFF counts include the leading count record.
                require(entries == 0xffff && rel >= header && rel <= bytes.length - 10
                        && file.getInt(rel) > 0xffff, "Invalid extended COFF relocation count");
                entries = file.getInt(rel) - 1;
                rel += 10;
            }
            require(entries == 0 || rel >= header && rel + 10L * entries <= bytes.length,
                    "Invalid COFF relocation table");
            switch (name) {
                case ".text" -> {
                    require(text == null && (flags & 0x20000020) == 0x20000020 && entries > 0,
                            "Expected executable .text with relocations");
                    text = new Section(i, size, data, rel);
                }
                case ".xdata" -> {
                    require(xdata == null && size >= 4, "Invalid .xdata");
                    xdata = new Section(i, size, data, rel);
                }
                case ".pdata" -> {
                    require(pdata == null && size > 0 && size % 12 == 0 && entries == size / 4,
                            "Invalid .pdata runtime functions");
                    pdata = new Section(i, size, data, rel);
                }
            }
            for (int j = 0; j < entries; j++, rel += 10) {
                int offset = file.getInt(rel);
                int index = file.getInt(rel + 4);
                int type = file.getChar(rel + 8);
                int width = switch (type) {
                    case 1 -> 8; // ADDR64
                    case 2, 3, 4, 11 -> 4; // ADDR32, ADDR32NB, REL32, SECREL
                    case 10 -> 2; // SECTION
                    default -> throw new IOException("Unexpected AMD64 relocation " + type);
                };
                require(index >= 0 && index < symbols && offset >= 0 && offset <= size - width,
                        "Invalid COFF relocation");
            }
            relocations += entries;
        }
        require(text != null, "Missing .text");
        require((xdata == null) == (pdata == null), "Incomplete Windows unwind sections");
        int undefined = 0;
        boolean main = false;
        for (int at = table; at < strings; at += 18) {
            int section = file.getShort(at + 12);
            require(section >= 0 && section <= count && bytes[at + 17] == 0, "Invalid Native Image symbol");
            if (section == 0) undefined++;
            int name = at;
            if (file.getInt(at) == 0) {
                int offset = file.getInt(at + 4);
                require(offset >= 4 && offset < length - 1, "Invalid COFF symbol name");
                name = strings + offset;
            }
            int end = name;
            int limit = name == at ? at + 8 : strings + length;
            while (end < limit && bytes[end] != 0) end++;
            var symbol = new String(bytes, name, end - name, StandardCharsets.US_ASCII);
            names.add(symbol);
            if (section == text.index && bytes[at + 16] == 2 && symbol.equals("main")) {
                int value = file.getInt(at + 8);
                require(value >= 0 && value < text.size, "Invalid main offset");
                main = true;
            }
        }
        require(main, "Missing external main in .text");
        if (pdata != null) {
            for (int offset = 0; offset < pdata.size; offset += 12) {
                long start = resolve(file, pdata, offset, text);
                long end = resolve(file, pdata, offset + 4, text);
                long info = resolve(file, pdata, offset + 8, xdata);
                require(start >= 0 && start < end && end <= text.size, "Invalid .pdata code range");
                require(info >= 0 && info <= xdata.size - 4 && info % 4 == 0, "Invalid .xdata offset");
                int at = xdata.data + (int) info;
                int codes = Byte.toUnsignedInt(bytes[at + 2]);
                int size = 4 + 2 * (codes + (codes & 1)) + (bytes[at] == 0x21 ? 12 : 0);
                require((bytes[at] == 1 || bytes[at] == 0x21) && info + size <= xdata.size, "Invalid UNWIND_INFO");
            }
        }
        return new WindowsObject(count, text.size, symbols, undefined, relocations, pdata == null ? 0 : pdata.size / 12);
    }

    // Native Image emits a sorted ADDR32NB relocation for each 4-byte RUNTIME_FUNCTION field.
    private static long resolve(ByteBuffer file, Section pdata, int offset, Section target) throws IOException {
        int rel = pdata.relocations + offset / 4 * 10;
        int symbol = file.getInt(8) + file.getInt(rel + 4) * 18;
        require(file.getInt(rel) == offset && file.getChar(rel + 8) == 3 && file.getChar(symbol + 12) == target.index,
                "Invalid .pdata relocation");
        return (long) file.getInt(symbol + 8) + file.getInt(pdata.data + offset);
    }

    private static void require(boolean valid, String diagnostic) throws IOException {
        if (!valid) throw new IOException(diagnostic);
    }
}
