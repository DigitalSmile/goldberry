package dev.goldberry.instance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.SocketException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/// Launches of one application over a temporary directory. The first holds
/// the claim and later launches hand over their arguments and exit.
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
    @DisplayName("a truncated final argument drops the entire handoff and leaves the listener ready")
    void truncatedArgument(@TempDir Path directory) throws IOException, InterruptedException {
        var heard = new LinkedBlockingQueue<List<String>>();
        try (var first = SingleInstance.acquire(directory, List.of()).orElseThrow()) {
            first.onArguments(Runnable::run, heard::add);
            var address = UnixDomainSocketAddress.of(SingleInstance.socketFor(directory));
            try (var client = SocketChannel.open(address);
                    var out = new DataOutputStream(Channels.newOutputStream(client))) {
                out.writeInt(2);
                out.writeInt(3);
                out.writeBytes("one");
                out.writeInt(8);
                out.writeBytes("file");
            }
            assertTrue(SingleInstance.acquire(directory, List.of("complete")).isEmpty());
            assertEquals(List.of("complete"), heard.take());
        }
    }

    @Test
    @Timeout(10)
    @DisplayName("a paused transfer expires and later launches arrive in order")
    void pausedTransfer(@TempDir Path directory) throws IOException, InterruptedException {
        var heard = new LinkedBlockingQueue<List<String>>();
        try (var first = SingleInstance.acquire(directory, List.of()).orElseThrow();
                var paused = SocketChannel.open(UnixDomainSocketAddress.of(SingleInstance.socketFor(directory)))) {
            first.onArguments(Runnable::run, heard::add);
            sendPrefix(paused);
            assertTrue(SingleInstance.acquire(directory, List.of("one")).isEmpty());
            assertTrue(SingleInstance.acquire(directory, List.of("two")).isEmpty());
            assertEquals(List.of("one"), heard.take());
            assertEquals(List.of("two"), heard.take());
            assertEquals(-1, Channels.newInputStream(paused).read());
        }
    }

    @Test
    @Timeout(10)
    @DisplayName("closing disconnects a paused launch and cancels delivery already queued on the UI thread")
    void closesDuringTransfer(@TempDir Path directory) throws IOException, InterruptedException {
        var queued = new LinkedBlockingQueue<Runnable>();
        var heard = new LinkedBlockingQueue<List<String>>();
        var first = SingleInstance.acquire(directory, List.of()).orElseThrow();
        try (first) {
            first.onArguments(queued::add, heard::add);
            assertTrue(SingleInstance.acquire(directory, List.of("queued")).isEmpty());
            var delivery = queued.take();
            try (var paused = SocketChannel.open(UnixDomainSocketAddress.of(SingleInstance.socketFor(directory)))) {
                sendPrefix(paused);
                first.close();
                delivery.run();
                assertTrue(heard.isEmpty());
                try {
                    assertEquals(-1, Channels.newInputStream(paused).read());
                } catch (SocketException _) {
                    // Closing with unread bytes can reset the socket instead of sending EOF.
                }
            }
        }
    }

    private static void sendPrefix(SocketChannel client) throws IOException {
        var out = new DataOutputStream(Channels.newOutputStream(client));
        out.writeInt(1);
        out.writeInt(6);
        out.writeBytes("par");
    }

    @Test
    @Timeout(10)
    @DisplayName("the sender and receiver agree on argument counts and UTF-8 byte limits")
    void handoffLimits(@TempDir Path directory) throws InterruptedException {
        var heard = new LinkedBlockingQueue<List<String>>();
        try (var first = SingleInstance.acquire(directory, List.of()).orElseThrow()) {
            first.onArguments(Runnable::run, heard::add);
            var names = Collections.nCopies(1024, "a");
            var megabyte = "é".repeat(1 << 19);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> SingleInstance.acquire(directory, Collections.nCopies(1025, "a")));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> SingleInstance.acquire(directory, List.of("ok", megabyte + "a")));
            assertTrue(SingleInstance.acquire(directory, names).isEmpty());
            assertEquals(names, heard.take());
            assertTrue(SingleInstance.acquire(directory, List.of(megabyte)).isEmpty());
            assertEquals(List.of(megabyte), heard.take());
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
    @DisplayName("a socket path that cannot be removed does not keep the file locked")
    void releasesTheLockWhenSocketCleanupFails(@TempDir Path directory) throws IOException {
        var socket = SingleInstance.socketFor(directory);
        assumeTrue(socket.startsWith(directory), "use the temporary test directory for the socket");
        assumeTrue(directory.getFileSystem().supportedFileAttributeViews().contains("posix"));
        try (var _ = SingleInstance.acquire(directory, List.of()).orElseThrow()) {
            Files.delete(socket);
            Files.createDirectory(socket);
            Files.createFile(socket.resolve("keep"));
        }
        try (var channel = FileChannel.open(directory.resolve("instance.lock"), StandardOpenOption.WRITE);
                var lock = channel.tryLock()) {
            assertNotNull(lock);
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

    @Test
    @Timeout(30)
    @DisplayName("a handoff within the JVM keeps the lock against another process until the owner closes")
    void retainsProcessLock(@TempDir Path directory) throws IOException, InterruptedException {
        var heard = new LinkedBlockingQueue<List<String>>();
        try (var first = SingleInstance.acquire(directory, List.of()).orElseThrow()) {
            first.onArguments(Runnable::run, heard::add);
            assertTrue(SingleInstance.acquire(directory.resolve("."), List.of("local"))
                    .isEmpty());
            assertEquals(List.of("local"), heard.take());

            var child = new ProcessBuilder(
                            ProcessHandle.current().info().command().orElseThrow(),
                            "-Djava.io.tmpdir=" + System.getProperty("java.io.tmpdir"),
                            "-cp",
                            System.getProperty("java.class.path"),
                            OtherLaunch.class.getName(),
                            directory.toString())
                    .inheritIO()
                    .start();
            try {
                assertEquals(0, child.waitFor(), "another JVM must hand off to the original owner");
            } finally {
                child.destroyForcibly();
            }
            assertEquals(List.of("child"), heard.take());
        }
        try (var next = SingleInstance.acquire(directory, List.of()).orElseThrow()) {
            assertEquals(directory, next.directory());
        }
    }

    static final class OtherLaunch {
        static void main(String[] args) {
            try (var owner =
                    SingleInstance.acquire(Path.of(args[0]), List.of("child")).orElse(null)) {
                if (owner != null) {
                    throw new AssertionError("the child acquired a live application's lock");
                }
            }
        }
    }
}
