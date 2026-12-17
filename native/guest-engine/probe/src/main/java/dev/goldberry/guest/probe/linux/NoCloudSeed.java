package dev.goldberry.guest.probe.linux;

import static java.lang.foreign.FunctionDescriptor.of;
import static java.lang.foreign.FunctionDescriptor.ofVoid;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;

/// Creates a private NoCloud CD for the offline Linux x64 probe using libarchive.
public final class NoCloudSeed {
    private static final int MAX_USER_DATA = 1 << 20;
    static final String NETWORK = "version: 2\nethernets: {}\n";

    private final Arena arena;
    private final SymbolLookup library;

    @SuppressWarnings("restricted")
    private NoCloudSeed(Arena arena) {
        this.arena = arena;
        library = SymbolLookup.libraryLookup("libarchive.so.13", arena);
    }

    /// Writes a new CIDATA image. Supply a stable identifier and trusted UTF-8
    /// cloud-init input up to 1 MiB. Existing files are never replaced.
    public static void write(Path output, String instanceId, String userData) throws IOException {
        if (!instanceId.matches("[a-zA-Z0-9][a-zA-Z0-9._-]{0,127}")) {
            throw new IllegalArgumentException("Invalid NoCloud instance ID");
        }
        if (userData.isBlank() || userData.length() > MAX_USER_DATA || userData.indexOf(0) >= 0
                || !UTF_8.newEncoder().canEncode(userData) || userData.getBytes(UTF_8).length > MAX_USER_DATA) {
            throw new IllegalArgumentException("Invalid or oversized NoCloud user data");
        }
        byte[] image;
        try (var arena = Arena.ofConfined()) {
            image = new NoCloudSeed(arena).image(instanceId, userData);
        } catch (IOException e) {
            throw e;
        } catch (Throwable e) {
            throw new IOException("Cannot create NoCloud ISO using libarchive.so.13", e);
        }
        var temp = Files.createTempFile(output.toAbsolutePath().getParent(), ".seed-", ".iso");
        try {
            Files.write(temp, image);
            Files.createLink(output, temp);
        } finally {
            Files.delete(temp);
        }
    }

    @SuppressWarnings("restricted")
    private MethodHandle bind(String name, FunctionDescriptor descriptor) {
        return Linker.nativeLinker().downcallHandle(library.findOrThrow("archive_" + name), descriptor);
    }

    private byte[] image(String instanceId, String userData) throws Throwable {
        var archive = (MemorySegment) bind("write_new", of(ADDRESS)).invokeExact();
        if (archive.equals(MemorySegment.NULL)) {
            throw new IOException("Cannot allocate ISO writer");
        }
        try {
            check((int) bind("write_set_format_iso9660", of(JAVA_INT, ADDRESS)).invokeExact(archive));
            check((int) bind("write_set_options", of(JAVA_INT, ADDRESS, ADDRESS))
                    .invokeExact(archive, arena.allocateFrom("iso9660:volume-id=CIDATA")));
            var buffer = arena.allocate(2L * MAX_USER_DATA);
            var used = arena.allocate(JAVA_LONG);
            check((int) bind("write_open_memory", of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS))
                    .invokeExact(archive, buffer, buffer.byteSize(), used));
            add(archive, "meta-data", "instance-id: '" + instanceId + "'\n");
            add(archive, "user-data", userData);
            add(archive, "network-config", NETWORK);
            check((int) bind("write_close", of(JAVA_INT, ADDRESS)).invokeExact(archive));
            return buffer.asSlice(0, used.get(JAVA_LONG, 0)).toArray(JAVA_BYTE);
        } finally {
            bind("write_free", of(JAVA_INT, ADDRESS)).invoke(archive);
        }
    }

    private void add(MemorySegment archive, String name, String text) throws Throwable {
        var entry = (MemorySegment) bind("entry_new", of(ADDRESS)).invokeExact();
        if (entry.equals(MemorySegment.NULL)) {
            throw new IOException("Cannot allocate ISO entry");
        }
        try {
            var data = arena.allocateFrom(text);
            long size = data.byteSize() - 1; // Exclude the C string terminator.
            bind("entry_set_pathname", ofVoid(ADDRESS, ADDRESS)).invokeExact(entry, arena.allocateFrom(name));
            bind("entry_set_mode", ofVoid(ADDRESS, JAVA_INT)).invokeExact(entry, 0100644);
            bind("entry_set_size", ofVoid(ADDRESS, JAVA_LONG)).invokeExact(entry, size);
            check((int) bind("write_header", of(JAVA_INT, ADDRESS, ADDRESS)).invokeExact(archive, entry));
            long written = (long) bind("write_data", of(JAVA_LONG, ADDRESS, ADDRESS, JAVA_LONG))
                    .invokeExact(archive, data, size);
            if (written != size) {
                throw new IOException("Incomplete ISO entry " + name);
            }
        } finally {
            bind("entry_free", ofVoid(ADDRESS)).invokeExact(entry);
        }
    }

    private static void check(int status) throws IOException {
        if (status != 0) {
            throw new IOException("libarchive ISO writer returned " + status);
        }
    }
}
