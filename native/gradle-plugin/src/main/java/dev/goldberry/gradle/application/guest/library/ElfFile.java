package dev.goldberry.gradle.application.guest.library;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Loader metadata from little-endian ELF64 program headers. Stripped files need no section table.
record ElfFile(int machine, int type, List<String> needed, String soname, List<String> rpath, List<String> runpath,
        List<String> versions, String interpreter, boolean pie) {
    private static final int MAX_ENTRIES = 4096;
    private static final int MAX_STRING = 4096;
    private static final int PT_LOAD = 1, PT_DYNAMIC = 2, PT_INTERP = 3;
    private static final long DT_NEEDED = 1, DT_STRTAB = 5, DT_STRSZ = 10, DT_SONAME = 14, DT_RPATH = 15, DT_RUNPATH = 29;
    private static final long DT_FLAGS_1 = 0x6ffffffb, DT_VERNEED = 0x6ffffffe, DT_VERNEEDNUM = 0x6fffffff;
    private static final long DT_DEPAUDIT = 0x6ffffefb, DT_AUDIT = 0x6ffffefc, DT_AUXILIARY = 0x7ffffffd, DT_FILTER = 0x7fffffff;

    /// Returns null for ordinary data, but rejects malformed or unsupported ELF metadata.
    static ElfFile read(Path file) throws IOException {
        try (var channel = FileChannel.open(file)) {
            var data = new Region(channel, 0, channel.size());
            if (data.size < 4 || data.read(0, 4).getInt() != 0x464c457f) {
                return null;
            }
            return parse(data);
        } catch (IOException e) {
            throw new IOException("Cannot inspect ELF " + file + ": " + e.getMessage(), e);
        }
    }

    private static ElfFile parse(Region data) throws IOException {
        var header = data.read(0, 64);
        require(header.get(4) == 2 && header.get(5) == 1, "Expected little-endian ELF64");
        require(header.get(6) == 1 && header.getInt(20) == 1 && header.getShort(52) == 64, "Invalid ELF header");
        int type = Short.toUnsignedInt(header.getShort(16));
        int machine = Short.toUnsignedInt(header.getShort(18));
        int count = Short.toUnsignedInt(header.getShort(56));
        require(header.getShort(54) == 56 && count <= MAX_ENTRIES, "Invalid program header table");
        var headers = data.read(header.getLong(32), count * 56);
        var loads = new ArrayList<Segment>();
        Segment dynamic = null;
        String interpreter = null;
        for (int i = 0; i < headers.limit(); i += 56) {
            var segment = data.slice(headers.getLong(i + 8), headers.getLong(i + 32));
            long address = headers.getLong(i + 16);
            switch (headers.getInt(i)) {
                case PT_LOAD -> {
                    long memory = headers.getLong(i + 40);
                    require(address >= 0 && segment.size <= memory && memory <= Long.MAX_VALUE - address,
                            "Invalid PT_LOAD");
                    loads.add(new Segment(address, segment));
                }
                case PT_DYNAMIC -> {
                    require(dynamic == null && segment.size <= MAX_ENTRIES * 16 && segment.size % 16 == 0,
                            "Invalid PT_DYNAMIC");
                    dynamic = new Segment(address, segment);
                }
                case PT_INTERP -> {
                    require(interpreter == null && segment.size <= MAX_STRING, "Invalid PT_INTERP");
                    interpreter = segment.string(0);
                    require(!interpreter.isEmpty(), "Empty PT_INTERP");
                }
            }
        }
        require(!loads.isEmpty(), "Missing PT_LOAD");
        if (dynamic == null) {
            require(type != 3, "Missing PT_DYNAMIC");
            return new ElfFile(machine, type, List.of(), null, List.of(), List.of(), List.of(), interpreter, false);
        }

        var table = resolve(loads, dynamic.address);
        require(table.start == dynamic.region.start, "Inconsistent PT_DYNAMIC address");
        var entries = table.read(0, (int) dynamic.region.size);
        var tags = new HashMap<Long, Long>();
        var names = new ArrayList<Long>();
        while (true) {
            require(entries.hasRemaining(), "Missing DT_NULL");
            long tag = entries.getLong();
            long value = entries.getLong();
            if (tag == 0) {
                break;
            }
            if (tag == DT_DEPAUDIT || tag == DT_AUDIT || tag == DT_AUXILIARY || tag == DT_FILTER) {
                throw new IOException("Unsupported ELF audit or filter dependency");
            }
            if (tag == DT_NEEDED) {
                names.add(value);
            } else if (tag == DT_STRTAB || tag == DT_STRSZ || tag == DT_SONAME || tag == DT_RPATH
                    || tag == DT_RUNPATH || tag == DT_VERNEED || tag == DT_VERNEEDNUM || tag == DT_FLAGS_1) {
                require(tags.put(tag, value) == null, "Duplicate dynamic tag " + tag);
            }
        }
        require(tags.containsKey(DT_STRTAB) && tags.containsKey(DT_STRSZ), "Missing dynamic string table");
        var strings = resolve(loads, tags.get(DT_STRTAB)).slice(0, tags.get(DT_STRSZ));
        require(strings.read(0, 1).get() == 0, "Invalid dynamic string table");
        var needed = new ArrayList<String>();
        for (var name : names) {
            var dependency = strings.string(name);
            require(!dependency.isEmpty(), "Empty DT_NEEDED");
            needed.add(dependency);
        }
        var soname = tags.containsKey(DT_SONAME) ? strings.string(tags.get(DT_SONAME)) : null;
        var rpath = paths(strings, tags.get(DT_RPATH));
        var runpath = paths(strings, tags.get(DT_RUNPATH));
        var versions = versions(loads, strings, tags);
        long flags = tags.getOrDefault(DT_FLAGS_1, 0L);
        require((flags & 0x800) == 0, "Unsupported DF_1_NODEFLIB");
        boolean pie = (flags & 0x08000000) != 0;
        return new ElfFile(machine, type, List.copyOf(needed), soname, rpath, runpath, versions, interpreter, pie);
    }

    private static List<String> paths(Region strings, Long offset) throws IOException {
        return offset == null ? List.of() : List.of(strings.string(offset).split(":", -1));
    }

    private static List<String> versions(List<Segment> loads, Region strings, Map<Long, Long> tags) throws IOException {
        require(tags.containsKey(DT_VERNEED) == tags.containsKey(DT_VERNEEDNUM), "Incomplete DT_VERNEED");
        if (!tags.containsKey(DT_VERNEED)) {
            return List.of();
        }
        var records = resolve(loads, tags.get(DT_VERNEED));
        long count = tags.get(DT_VERNEEDNUM);
        require(count > 0 && count <= MAX_ENTRIES, "Invalid DT_VERNEEDNUM");
        var versions = new ArrayList<String>();
        long offset = 0;
        for (int i = 0; i < count; i++) {
            var record = records.read(offset, 16);
            int names = Short.toUnsignedInt(record.getShort(2));
            require(record.getShort(0) == 1 && names > 0 && versions.size() + names <= MAX_ENTRIES, "Invalid Verneed");
            long auxiliary = offset + next(record.getInt(8), false);
            for (int j = 0; j < names; j++) {
                var entry = records.read(auxiliary, 16);
                versions.add(strings.string(Integer.toUnsignedLong(entry.getInt(8))));
                auxiliary += next(entry.getInt(12), j + 1 == names);
            }
            offset += next(record.getInt(12), i + 1 == count);
        }
        return List.copyOf(versions);
    }

    private static long next(int delta, boolean last) throws IOException {
        require(last ? delta == 0 : delta >= 16, "Invalid version record link");
        return delta;
    }

    private record Segment(long address, Region region) {}

    // Dynamic pointers are virtual addresses. Only file-backed bytes of a PT_LOAD can contain metadata.
    private static Region resolve(List<Segment> loads, long address) throws IOException {
        for (var load : loads) {
            long delta = address - load.address;
            if (address >= load.address && delta < load.region.size) {
                return load.region.slice(delta, load.region.size - delta);
            }
        }
        throw new IOException("Dynamic address outside PT_LOAD");
    }

    private record Region(FileChannel file, long start, long size) {
        Region slice(long offset, long length) throws IOException {
            require(offset >= 0 && length >= 0 && offset <= size - length, "ELF range out of bounds");
            return new Region(file, start + offset, length);
        }

        ByteBuffer read(long offset, int length) throws IOException {
            var source = slice(offset, length);
            var buffer = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
            while (buffer.hasRemaining()) {
                require(file.read(buffer, source.start + buffer.position()) > 0, "Truncated ELF");
            }
            return buffer.flip();
        }

        String string(long offset) throws IOException {
            require(offset >= 0 && offset < size, "String offset out of bounds");
            var bytes = read(offset, (int) Math.min(MAX_STRING, size - offset));
            for (int i = 0; i < bytes.limit(); i++) {
                if (bytes.get(i) == 0) {
                    var text = StandardCharsets.UTF_8.newDecoder().decode(bytes.limit(i)).toString();
                    require(text.chars().noneMatch(Character::isISOControl), "Control character in ELF string");
                    return text;
                }
            }
            throw new IOException("Unterminated or oversized ELF string");
        }
    }

    private static void require(boolean condition, String message) throws IOException {
        if (!condition) {
            throw new IOException(message);
        }
    }
}
