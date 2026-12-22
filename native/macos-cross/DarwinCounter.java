package com.example.hello;

import java.io.IOException;
import java.lang.foreign.Linker;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.spi.SelectorProvider;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.Executors;

/// Exercises file operations and virtual-thread I/O before running the
/// offscreen counter in the Mac control and the cross-built executable.
public final class DarwinCounter {
    public static void main(String[] args) throws Exception {
        if (List.of(args).contains("--smoke")) {
            System.out.println("Counter runtime " + System.getProperty("os.name") + " "
                    + System.getProperty("os.arch"));
            String files = FileSystems.getDefault().provider().getClass().getName();
            String selector = SelectorProvider.provider().getClass().getName();
            String linker = Linker.nativeLinker().getClass().getName();
            System.out.println("Providers " + files + " " + selector + " " + linker);
            if (System.getProperty("org.graalvm.nativeimage.imagecode") != null
                    && !(files.endsWith(".MacOSXFileSystemProvider")
                    && selector.endsWith(".KQueueSelectorProvider")
                    && linker.endsWith(".MacOsAArch64Linker"))) {
                throw new AssertionError("Unexpected Apple Silicon providers");
            }
            checkFiles();
            System.out.println("Goldberry file smoke passed");
            checkSockets();
            System.out.println("Goldberry socket smoke passed");
        }
        Hello.main(args);
    }

    private static void checkSockets() throws Exception {
        var loopback = InetAddress.getLoopbackAddress();
        var network = NetworkInterface.getByInetAddress(loopback);
        if (network == null || !network.isLoopback()) {
            throw new AssertionError("Expected a loopback network interface");
        }
        try (var threads = Executors.newVirtualThreadPerTaskExecutor();
             var server = new ServerSocket(0, 1, loopback)) {
            int timeout = 10_000;
            server.setSoTimeout(timeout);
            var response = threads.submit(() -> {
                try (var client = new Socket()) {
                    client.connect(server.getLocalSocketAddress(), timeout);
                    client.setSoTimeout(timeout);
                    client.getOutputStream().write('A');
                    return client.getInputStream().read();
                }
            });
            try (var peer = server.accept()) {
                peer.setSoTimeout(timeout);
                if (peer.getInputStream().read() != 'A') {
                    throw new AssertionError("Lost virtual-thread request");
                }
                peer.getOutputStream().write('B');
            }
            if (response.get() != 'B') {
                throw new AssertionError("Lost virtual-thread reply");
            }
        }
    }

    private static void checkFiles() throws IOException {
        var dir = Files.createTempDirectory("counter-files-");
        // A C-locale compiler can otherwise leave an ASCII path encoder in the image.
        var original = dir.resolve("файл");
        var copy = dir.resolve("新 copy");
        var link = dir.resolve("link");
        try {
            Files.writeString(original, "first", StandardOpenOption.CREATE_NEW);
            try {
                Files.writeString(original, "overwritten", StandardOpenOption.CREATE_NEW);
                throw new AssertionError("CREATE_NEW replaced a file");
            } catch (FileAlreadyExistsException expected) {
                // An exclusive create must preserve the original contents.
            }
            Files.writeString(original, " second", StandardOpenOption.APPEND);
            if (!Files.readString(original).equals("first second")) {
                throw new AssertionError("APPEND lost file contents");
            }
            Files.createSymbolicLink(link, original.getFileName());
            if (!Files.readString(link).equals("first second")) {
                throw new AssertionError("Symlink did not resolve");
            }
            try (var _ = Files.newByteChannel(link, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                throw new AssertionError("NOFOLLOW_LINKS followed a symlink");
            } catch (IOException expected) {
                // Darwin rejects opening the symlink itself.
            }
            try (var in = FileChannel.open(original);
                 var out = FileChannel.open(copy, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                long size = in.size();
                for (long offset = 0; offset < size; ) {
                    long written = out.transferFrom(in, offset, size - offset);
                    if (written == 0) throw new AssertionError("File transfer stalled");
                    offset += written;
                }
                out.force(true);
            }
            if (Files.mismatch(original, copy) != -1) {
                throw new AssertionError("File transfer changed contents");
            }
            Files.writeString(original, "ok", StandardOpenOption.TRUNCATE_EXISTING);
            if (!Files.readString(original).equals("ok")) {
                throw new AssertionError("TRUNCATE_EXISTING left a suffix");
            }
        } finally {
            Files.deleteIfExists(link);
            Files.deleteIfExists(copy);
            Files.deleteIfExists(original);
            Files.deleteIfExists(dir);
        }
    }
}
