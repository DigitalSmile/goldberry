package dev.goldberry.instance;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.UncheckedIOException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.Channel;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.log.Logs;

/// One running copy of an application: the first launch holds a lock, and a
/// second launch hands its arguments to the first and exits.
///
/// ```java
/// var instance = SingleInstance.acquire("dev.example.chat", List.of(args));
/// if (instance.isEmpty()) {
///     return; // the running copy has the arguments now
/// }
/// instance.get().onArguments(ui, arguments -> openLinks(arguments));
/// ```
///
/// Plain Java: a [FileLock] on a file in a directory of the application's
/// own, and a Unix-domain socket beside it, which every desktop Java supports,
/// Windows 10 and later included. Nothing native and nothing to install.
///
/// Direct callers receive the arguments as sent, including paths and flags.
/// The running copy discards incomplete messages and gives each connection
/// two seconds to deliver its arguments.
///
/// An application launched through [dev.goldberry.Goldberry] that names a
/// [dev.goldberry.Application#singleInstance()] id receives URLs and existing
/// files through [dev.goldberry.Application#onOpenUrl]. The launcher resolves
/// file paths in the sending process.
///
/// Read more: [Windows, popups and the host](https://goldberry.dev/docs/guide/windows.html#the-low-level-path).
public final class SingleInstance implements AutoCloseable {

    private static final Logger LOG = Logs.of(SingleInstance.class);

    /// Bounds shared by the sender and receiver.
    private static final int MAX_ARGUMENTS = 1024;

    private static final int MAX_ARGUMENT_BYTES = 1 << 20;

    private static final Duration HANDOVER_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration HANDOVER_RETRY = Duration.ofMillis(10);

    /// The longest socket path, in bytes, kept beside the lock: under every
    /// platform's limit for a Unix-domain address (104 bytes on macOS, 108 on
    /// Linux and Windows), terminator included.
    static final int MAX_SOCKET_PATH_BYTES = 100;

    private static final Set<PosixFilePermission> OWNER_ONLY = PosixFilePermissions.fromString("rwx------");

    // On POSIX, closing a second channel to the lock file can release this process's lock.
    private static final Map<Path, SingleInstance> LOCAL = new HashMap<>();

    private final Path directory;
    private final FileChannel lockFile;
    private final FileLock lock;
    private final ServerSocketChannel server;
    private final Path socket;
    private volatile @Nullable SocketChannel incoming;
    private volatile @Nullable Delivery delivery;
    private final List<List<String>> early = new ArrayList<>();

    private record Delivery(Executor executor, Consumer<List<String>> listener) {}

    private SingleInstance(
            Path directory, FileChannel lockFile, FileLock lock, ServerSocketChannel server, Path socket) {
        this.directory = directory;
        this.lockFile = lockFile;
        this.lock = lock;
        this.server = server;
        this.socket = socket;
        Thread.ofVirtual().name("goldberry-single-instance").start(this::accept);
    }

    /// Claims the application `id`, in [#directoryFor(String)]'s directory.
    ///
    /// A concurrent launch waits briefly for the current owner's socket to
    /// become ready. It can take the claim if the owner releases the lock.
    ///
    /// @param id        the application, as a reverse domain name or any name
    ///                  of letters, digits, dots, dashes and underscores
    /// @param arguments what to hand the running copy when there is one
    /// @return this process's claim when it is the first, or empty when
    ///         another copy holds it and has been handed `arguments`
    /// @throws IllegalArgumentException if a handoff exceeds 1,024 arguments
    ///                                  or 1 MiB of UTF-8 in any one argument
    /// @throws UncheckedIOException when the directory cannot be made, or the
    ///                              running copy cannot be reached
    public static Optional<SingleInstance> acquire(String id, List<String> arguments) {
        return acquire(directoryFor(id), arguments, true);
    }

    /// Claims `directory` as the application's, for a caller that keeps its
    /// own: a test's, or an application's data directory.
    ///
    /// @throws IllegalArgumentException if a handoff exceeds 1,024 arguments
    ///                                  or 1 MiB of UTF-8 in any one argument
    /// @throws UncheckedIOException when the directory cannot be made, or the
    ///                              running copy cannot be reached
    public static Optional<SingleInstance> acquire(Path directory, List<String> arguments) {
        return acquire(directory, arguments, false);
    }

    private static Optional<SingleInstance> acquire(Path directory, List<String> arguments, boolean privateDirectory) {
        Objects.requireNonNull(directory, "directory");
        var handed = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        try {
            if (privateDirectory && isPosix(directory)) {
                createPosixPrivateDirectory(directory);
            } else {
                Files.createDirectories(directory);
            }
            var socket = socketFor(directory);
            var socketParent = socket.getParent();
            if (socketParent != null && !socketParent.equals(directory) && isPosix(socketParent)) {
                createPosixPrivateDirectory(socketParent);
            }
            return claim(directory, socket, handed);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot claim " + directory + " for one running copy", e);
        }
    }

    private static Optional<SingleInstance> claim(Path directory, Path socket, List<String> arguments)
            throws IOException {
        var key = directory.toRealPath();
        var deadline = System.nanoTime() + HANDOVER_TIMEOUT.toNanos();
        List<byte[]> payload = null;
        while (true) {
            var target = socket;
            synchronized (LOCAL) {
                var owner = LOCAL.get(key);
                if (owner != null) {
                    target = owner.socket;
                } else {
                    var first = tryClaim(directory, socket);
                    if (first != null) {
                        LOCAL.put(key, first);
                        return Optional.of(first);
                    }
                }
            }
            if (payload == null) {
                payload = encode(arguments);
            }
            SocketChannel client;
            try {
                client = connect(target, deadline);
            } catch (SocketException e) {
                // The lock can be visible before the socket is ready or just as it closes.
                if (System.nanoTime() - deadline >= 0) {
                    throw e;
                }
                waitForSocket();
                continue;
            }
            try (client) {
                handOver(client, payload);
                return Optional.empty();
            }
        }
    }

    /// Close a losing channel before another local caller can take the lock.
    private static @Nullable SingleInstance tryClaim(Path directory, Path socket) throws IOException {
        var lockFile = FileChannel.open(
                directory.resolve("instance.lock"),
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS);
        try {
            var lock = tryLock(lockFile);
            if (lock != null) {
                return listen(directory, socket, lockFile, lock);
            }
        } catch (IOException | RuntimeException e) {
            closeFailedClaim(lockFile, e);
            throw e;
        }
        lockFile.close();
        return null;
    }

    private static SingleInstance listen(Path directory, Path socket, FileChannel lockFile, FileLock lock)
            throws IOException {
        // The lock is held, so a socket file left here belongs to a previous copy.
        Files.deleteIfExists(socket);
        var server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
        try {
            server.bind(UnixDomainSocketAddress.of(socket));
            return new SingleInstance(directory, lockFile, lock, server, socket);
        } catch (IOException | RuntimeException e) {
            closeFailedClaim(server, e);
            throw e;
        }
    }

    private static SocketChannel connect(Path socket, long deadline) throws IOException {
        var channel = SocketChannel.open(StandardProtocolFamily.UNIX);
        try {
            channel.configureBlocking(false);
            if (!channel.connect(UnixDomainSocketAddress.of(socket))) {
                while (!channel.finishConnect()) {
                    if (System.nanoTime() - deadline >= 0) {
                        throw new SocketTimeoutException("timed out connecting to the running copy");
                    }
                    waitForSocket();
                }
            }
            channel.configureBlocking(true);
            return channel;
        } catch (IOException | RuntimeException e) {
            closeFailedClaim(channel, e);
            throw e;
        }
    }

    private static void waitForSocket() throws InterruptedIOException {
        try {
            Thread.sleep(HANDOVER_RETRY);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            var failure = new InterruptedIOException("interrupted while connecting to the running copy");
            failure.initCause(e);
            throw failure;
        }
    }

    private static void closeFailedClaim(Channel channel, Throwable failure) {
        try {
            channel.close();
        } catch (IOException e) {
            failure.addSuppressed(e);
        }
    }

    /// The lock, or null when another process holds it, or this one does
    /// through another channel: the JVM refuses a second lock of its own rather
    /// than reporting it held.
    private static @Nullable FileLock tryLock(FileChannel channel) throws IOException {
        try {
            return channel.tryLock();
        } catch (OverlappingFileLockException e) {
            return null;
        }
    }

    /// The socket for the claim on `directory`: beside the lock, or, where
    /// that path is longer than a Unix-domain address may be (a long user name
    /// under Windows' temporary directory, a deep data directory), a short
    /// name in a user-specific temporary directory that only `directory` gives. Both
    /// launches work it out alike, so the second finds the first.
    static Path socketFor(Path directory) {
        var beside = directory.resolve("instance.sock");
        if (fitsSocketAddress(beside)) {
            return beside;
        }
        var name = directory.toAbsolutePath().normalize().toString();
        var temp = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath();
        var file = "goldberry-" + digest(name) + ".sock";
        if (!isPosix(temp)) {
            // Windows already places the temporary directory in the user's profile.
            return temp.resolve(file);
        }
        var userDirectory = "gb-" + digest(System.getProperty("user.home"));
        var preferred = temp.resolve(userDirectory).resolve(file);
        return fitsSocketAddress(preferred) ? preferred : Path.of("/tmp", userDirectory, file);
    }

    private static boolean fitsSocketAddress(Path path) {
        return path.toString().getBytes(StandardCharsets.UTF_8).length <= MAX_SOCKET_PATH_BYTES;
    }

    private static boolean isPosix(Path path) {
        return path.getFileSystem().supportedFileAttributeViews().contains("posix");
    }

    private static void createPosixPrivateDirectory(Path directory) throws IOException {
        Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(OWNER_ONLY));
        var attributes = Files.readAttributes(directory, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        var user = directory
                .getFileSystem()
                .getUserPrincipalLookupService()
                .lookupPrincipalByName(System.getProperty("user.name"));
        if (!attributes.isDirectory() || !attributes.owner().equals(user)) {
            throw new IOException("not a directory owned by the current user: " + directory);
        }
        if (!attributes.permissions().equals(OWNER_ONLY)) {
            Files.setPosixFilePermissions(directory, OWNER_ONLY);
        }
    }

    /// The first 64 bits of `text`'s SHA-256, in hex.
    private static String digest(String text) {
        try {
            var hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java has SHA-256", e);
        }
    }

    /// Where an application's lock and socket live: under `XDG_RUNTIME_DIR`
    /// where the desktop has one, which is per user and cleared at log-out, and
    /// under the user's home directory otherwise.
    ///
    /// @throws IllegalArgumentException if `id` is blank or has a character a
    ///                                  file name may not
    public static Path directoryFor(String id) {
        Objects.requireNonNull(id, "id");
        if (!id.matches("[A-Za-z0-9._-]+") || id.equals(".") || id.equals("..")) {
            throw new IllegalArgumentException(
                    "an application id is letters, digits, dots, dashes and underscores, not \"" + id + "\"");
        }
        var runtime = System.getenv("XDG_RUNTIME_DIR");
        if (runtime != null && !runtime.isBlank()) {
            return Path.of(runtime, "goldberry", id);
        }
        return Path.of(System.getProperty("user.home"), ".goldberry", "instances", id);
    }

    /// Hands every later launch's arguments to `listener` on `executor`: the
    /// UI thread's, for an application that acts on them in its window. Ones
    /// that arrived before this was called are handed over now, in order.
    /// Closing the claim suppresses callbacks that have yet to start.
    public void onArguments(Executor executor, Consumer<List<String>> listener) {
        Objects.requireNonNull(executor, "executor");
        Objects.requireNonNull(listener, "listener");
        Consumer<List<String>> whileOpen = arguments -> {
            if (server.isOpen()) {
                listener.accept(arguments);
            }
        };
        List<List<String>> waiting;
        synchronized (early) {
            delivery = new Delivery(executor, whileOpen);
            waiting = List.copyOf(early);
            early.clear();
        }
        for (var arguments : waiting) {
            executor.execute(() -> whileOpen.accept(arguments));
        }
    }

    /// The directory the claim is in.
    public Path directory() {
        return directory;
    }

    /// Stops listening, abandons any incomplete handoff and lets the next
    /// launch be the first. Idempotent.
    @Override
    public void close() {
        synchronized (LOCAL) {
            if (!LOCAL.values().remove(this)) {
                return;
            }
            try (lockFile;
                    lock) {
                server.close();
                try (var _ = incoming) {
                    Files.deleteIfExists(socket);
                }
            } catch (IOException e) {
                LOG.warn("letting go of the single-instance claim in {} failed", directory, e);
            }
        }
    }

    /// Check the entire message before connecting, so a rejected launch sends no prefix.
    private static List<byte[]> encode(List<String> arguments) {
        if (arguments.size() > MAX_ARGUMENTS) {
            throw new IllegalArgumentException("a handoff accepts at most " + MAX_ARGUMENTS + " arguments");
        }
        var payload = new ArrayList<byte[]>(arguments.size());
        for (var argument : arguments) {
            var bytes = argument.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_ARGUMENT_BYTES) {
                throw new IllegalArgumentException("a handoff argument exceeds " + MAX_ARGUMENT_BYTES + " UTF-8 bytes");
            }
            payload.add(bytes);
        }
        return payload;
    }

    private static void handOver(SocketChannel client, List<byte[]> arguments) throws IOException {
        try (var out = new DataOutputStream(Channels.newOutputStream(client))) {
            out.writeInt(arguments.size());
            for (var bytes : arguments) {
                out.writeInt(bytes.length);
                out.write(bytes);
            }
        }
    }

    /// Takes hand-overs until closed, on its own virtual thread.
    private void accept() {
        while (server.isOpen()) {
            try (var client = server.accept()) {
                incoming = client;
                if (!server.isOpen()) {
                    return;
                }
                deliver(receive(client));
            } catch (IOException | RuntimeException e) {
                if (!server.isOpen()) {
                    return;
                }
                LOG.warn("a second launch's arguments could not be read", e);
            } finally {
                incoming = null;
            }
        }
    }

    /// Bound the entire message so a paused sender cannot hold up the next launch.
    private static List<String> receive(SocketChannel client) throws IOException {
        var timeout = Thread.ofVirtual().name("goldberry-handoff-timeout").start(() -> {
            try {
                Thread.sleep(HANDOVER_TIMEOUT);
                client.close();
            } catch (InterruptedException _) {
                // The read completed.
            } catch (IOException e) {
                LOG.warn("closing a stalled handoff failed", e);
            }
        });
        try (var in = new DataInputStream(Channels.newInputStream(client))) {
            return read(in);
        } finally {
            timeout.interrupt();
        }
    }

    private static List<String> read(DataInputStream in) throws IOException {
        var count = in.readInt();
        if (count < 0 || count > MAX_ARGUMENTS) {
            throw new IOException("a hand-over of " + count + " arguments");
        }
        var arguments = new ArrayList<String>(count);
        for (var i = 0; i < count; i++) {
            var length = in.readInt();
            if (length < 0 || length > MAX_ARGUMENT_BYTES) {
                throw new IOException("an argument of " + length + " bytes");
            }
            var bytes = new byte[length];
            in.readFully(bytes);
            arguments.add(new String(bytes, StandardCharsets.UTF_8));
        }
        return List.copyOf(arguments);
    }

    private void deliver(List<String> arguments) {
        Delivery current;
        synchronized (early) {
            current = delivery;
            if (current == null) {
                early.add(arguments);
                return;
            }
        }
        current.executor().execute(() -> current.listener().accept(arguments));
    }
}
