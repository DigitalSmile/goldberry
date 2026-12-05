package dev.goldberry.instance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.ServerSocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/// Two launches of one application, in one JVM over a temporary directory:
/// the first holds the claim, and the second hands its arguments over and is
/// told to exit.
@DisplayName("a single-instance claim")
class SingleInstanceTest {

    @Test
    @Timeout(20)
    @DisplayName("hands a second launch's arguments to the first, whole and in order")
    void handsOver(@TempDir Path directory) throws InterruptedException {
        var heard = new LinkedBlockingQueue<List<String>>();
        try (var first = SingleInstance.acquire(directory, List.of("--first")).orElseThrow()) {
            first.onArguments(Runnable::run, heard::add);

            var second = SingleInstance.acquire(directory, List.of("tessera://invite/42", "--minimised", "фото.png"));
            assertTrue(second.isEmpty(), "the second launch is told the first is running");
            assertEquals(List.of("tessera://invite/42", "--minimised", "фото.png"), heard.poll(10, TimeUnit.SECONDS));

            SingleInstance.acquire(directory, List.of());
            assertEquals(List.of(), heard.poll(10, TimeUnit.SECONDS), "an empty command line still arrives");
        }
    }

    @Test
    @Timeout(10)
    @DisplayName("a second launch waits for the first to bind its socket")
    void waitsForTheListener(@TempDir Path directory) throws Exception {
        var socket = SingleInstance.socketFor(directory);
        assumeTrue(socket.startsWith(directory), "use the temporary test directory for the socket");
        try (var lockFile = FileChannel.open(
                        directory.resolve("instance.lock"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                var _ = lockFile.lock();
                var first = ServerSocketChannel.open(StandardProtocolFamily.UNIX)) {
            var second = new FutureTask<>(() -> SingleInstance.acquire(directory, List.of("a document")));
            var launch = Thread.ofVirtual().start(second);
            try {
                while (!second.isDone() && launch.getState() != Thread.State.TIMED_WAITING) {
                    Thread.sleep(Duration.ofMillis(1));
                }
                assertFalse(second.isDone(), "the launch should retry while the socket is still unbound");

                first.bind(UnixDomainSocketAddress.of(socket));
                assertTrue(second.get(5, TimeUnit.SECONDS).isEmpty());
                try (var client = first.accept();
                        var input = new DataInputStream(Channels.newInputStream(client))) {
                    assertEquals(1, input.readInt());
                    assertEquals("a document", new String(input.readNBytes(input.readInt()), StandardCharsets.UTF_8));
                    assertEquals(-1, input.read());
                }
            } finally {
                second.cancel(true);
            }
        } finally {
            Files.deleteIfExists(socket);
        }
    }

    @Test
    @Timeout(20)
    @DisplayName("hands over through a short socket name when the directory is too deep for a socket beside the lock")
    void deepDirectory(@TempDir Path root) throws IOException, InterruptedException {
        var directory = root.resolve("a".repeat(60)).resolve("dev.goldberry.test." + "b".repeat(36));
        var socket = SingleInstance.socketFor(directory);
        assertFalse(socket.startsWith(directory), "the socket moved out of the deep directory");
        assertTrue(socket.getFileName().toString().matches("goldberry-[0-9a-f]{16}\\.sock"), socket::toString);
        assertEquals(socket, SingleInstance.socketFor(directory), "both launches find the same socket");

        var heard = new LinkedBlockingQueue<List<String>>();
        try (var first = SingleInstance.acquire(directory, List.of()).orElseThrow()) {
            if (socket.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                assertEquals(
                        PosixFilePermissions.fromString("rwx------"),
                        Files.getPosixFilePermissions(socket.getParent()));
            }
            first.onArguments(Runnable::run, heard::add);
            assertTrue(SingleInstance.acquire(directory, List.of("tessera://invite/7"))
                    .isEmpty());
            assertEquals(List.of("tessera://invite/7"), heard.poll(10, TimeUnit.SECONDS));
        }
        assertFalse(Files.exists(socket), "closing removes the socket wherever it was");
    }

    @Test
    @DisplayName("keeps the socket beside the lock when the path fits")
    void shallowDirectory(@TempDir Path directory) {
        assumeTrue(directory.resolve("instance.sock").toString().length() <= SingleInstance.MAX_SOCKET_PATH_BYTES);
        assertEquals(directory.resolve("instance.sock"), SingleInstance.socketFor(directory));
    }

    @Test
    @Timeout(20)
    @DisplayName("keeps arguments that arrive before anyone listens, and hands them over when someone does")
    void early(@TempDir Path directory) throws InterruptedException {
        try (var first = SingleInstance.acquire(directory, List.of()).orElseThrow()) {
            SingleInstance.acquire(directory, List.of("one"));
            var heard = new LinkedBlockingQueue<List<String>>();
            // The hand-over is read on a thread of its own; give it a moment to land.
            Thread.sleep(200);
            first.onArguments(Runnable::run, heard::add);
            assertEquals(List.of("one"), heard.poll(10, TimeUnit.SECONDS));
        }
    }

    @Test
    @Timeout(20)
    @DisplayName("lets the next launch be the first once closed, and a dead copy's socket is no obstacle")
    void closes(@TempDir Path directory) {
        var first = SingleInstance.acquire(directory, List.of()).orElseThrow();
        first.close();
        first.close();
        var next = SingleInstance.acquire(directory, List.of());
        assertTrue(next.isPresent(), "the claim is free again");
        try (var claim = next.get()) {
            assertEquals(directory, claim.directory());
        }
    }

    @Test
    void releasesTheLockWhenSocketSetupFails(@TempDir Path directory) throws IOException {
        var socket = SingleInstance.socketFor(directory);
        assumeTrue(socket.startsWith(directory), "use the temporary test directory for the socket");
        Files.createDirectory(socket);
        var existingFile = Files.createFile(socket.resolve("existing"));

        assertThrows(UncheckedIOException.class, () -> SingleInstance.acquire(directory, List.of()));

        Files.delete(existingFile);
        Files.delete(socket);
        try (var claim = SingleInstance.acquire(directory, List.of()).orElseThrow()) {
            assertEquals(directory, claim.directory());
        }
    }

    @Test
    @DisplayName("names a directory per application, and refuses an id that is not a file name")
    void directories() {
        var path = SingleInstance.directoryFor("dev.example.chat");
        assertEquals("dev.example.chat", path.getFileName().toString());
        assertThrows(IllegalArgumentException.class, () -> SingleInstance.directoryFor("../escape"));
        assertThrows(IllegalArgumentException.class, () -> SingleInstance.directoryFor("."));
        assertThrows(IllegalArgumentException.class, () -> SingleInstance.directoryFor(".."));
        assertThrows(IllegalArgumentException.class, () -> SingleInstance.directoryFor(" "));
    }
}
