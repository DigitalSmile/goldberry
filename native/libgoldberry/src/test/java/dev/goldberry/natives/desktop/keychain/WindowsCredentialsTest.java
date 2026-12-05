package dev.goldberry.natives.desktop.keychain;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

class WindowsCredentialsTest {

    @Test
    void isolatesTargetsEvenWhenWindowsFoldsCase() throws ReflectiveOperationException {
        try (var windows = new FakeStore()) {
            var credentials = windows.credentials();
            credentials.store("Notes", "owner", "Notes (owner)", new byte[] {1}, SecretStore.BYTES);
            credentials.store("notes", "owner", "notes (owner)", new byte[] {2}, SecretStore.BYTES);

            assertArrayEquals(new byte[] {1}, credentials.load("Notes", "owner").orElseThrow());
            assertArrayEquals(new byte[] {2}, credentials.load("notes", "owner").orElseThrow());
            assertTrue(credentials.delete("Notes", "owner"));
            assertTrue(credentials.load("Notes", "owner").isEmpty());
            assertArrayEquals(new byte[] {2}, credentials.load("notes", "owner").orElseThrow());
        }
    }

    @Test
    void readsAndDeletesOnlyVerifiedLegacyEntries() throws ReflectiveOperationException {
        try (var windows = new FakeStore()) {
            var credentials = windows.credentials();
            windows.put("Notes:owner", "owner", "Notes (owner)", new byte[] {1});

            assertArrayEquals(new byte[] {1}, credentials.load("Notes", "owner").orElseThrow());
            assertTrue(credentials.load("notes", "owner").isEmpty());
            assertFalse(credentials.delete("notes", "owner"));

            credentials.store("Notes", "owner", "Notes (owner)", new byte[] {2}, SecretStore.BYTES);
            assertArrayEquals(new byte[] {2}, credentials.load("Notes", "owner").orElseThrow());
            assertTrue(credentials.delete("Notes", "owner"));
            assertTrue(credentials.load("Notes", "owner").isEmpty());

            windows.put("Notes:owner", "owner", "Different label", new byte[] {3});
            assertTrue(credentials.load("Notes", "owner").isEmpty());
            assertFalse(credentials.delete("Notes", "owner"));
        }
    }

    private static final class FakeStore implements AutoCloseable {

        private final Arena arena = Arena.ofConfined();
        private final Map<String, MemorySegment> entries = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        WindowsCredentials credentials() throws ReflectiveOperationException {
            return new WindowsCredentials(
                    bind("write", int.class, MemorySegment.class, int.class),
                    bind("read", int.class, MemorySegment.class, int.class, int.class, MemorySegment.class),
                    bind("delete", int.class, MemorySegment.class, int.class, int.class),
                    MethodHandles.empty(MethodType.methodType(void.class, MemorySegment.class)));
        }

        private MethodHandle bind(String name, Class<?> result, Class<?>... arguments)
                throws ReflectiveOperationException {
            return MethodHandles.lookup()
                    .findVirtual(FakeStore.class, name, MethodType.methodType(result, arguments))
                    .bindTo(this);
        }

        @SuppressWarnings("restricted")
        private int write(MemorySegment credential, int flags) {
            var blob = credential.get(ADDRESS, WindowsCredentials.BLOB);
            var size = credential.get(JAVA_INT, WindowsCredentials.BLOB_SIZE);
            put(
                    wide(credential.get(ADDRESS, WindowsCredentials.TARGET_NAME)),
                    wide(credential.get(ADDRESS, WindowsCredentials.USER_NAME)),
                    wide(credential.get(ADDRESS, WindowsCredentials.COMMENT)),
                    blob.reinterpret(size).toArray(JAVA_BYTE));
            return 1;
        }

        private int read(MemorySegment target, int type, int flags, MemorySegment out) {
            var credential = entries.get(wide(target));
            if (credential == null) {
                return 0;
            }
            out.set(ADDRESS, 0, credential);
            return 1;
        }

        private int delete(MemorySegment target, int type, int flags) {
            return entries.remove(wide(target)) == null ? 0 : 1;
        }

        void put(String target, String user, String label, byte[] secret) {
            var credential = arena.allocate(WindowsCredentials.SIZE, ADDRESS.byteAlignment());
            credential.set(ADDRESS, WindowsCredentials.TARGET_NAME, arena.allocateFrom(target, UTF_16LE));
            credential.set(ADDRESS, WindowsCredentials.USER_NAME, arena.allocateFrom(user, UTF_16LE));
            credential.set(ADDRESS, WindowsCredentials.COMMENT, arena.allocateFrom(label, UTF_16LE));
            credential.set(JAVA_INT, WindowsCredentials.BLOB_SIZE, secret.length);
            credential.set(ADDRESS, WindowsCredentials.BLOB, arena.allocateFrom(JAVA_BYTE, secret));
            entries.put(target, credential);
        }

        @SuppressWarnings("restricted")
        private static String wide(MemorySegment address) {
            return address.reinterpret(4096).getString(0, UTF_16LE);
        }

        @Override
        public void close() {
            arena.close();
        }
    }
}
