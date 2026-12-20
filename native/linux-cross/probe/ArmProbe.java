package dev.goldberry.prototype.linux.probe;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.Selector;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.Executors;

/// Exercises architecture-sensitive behavior on Linux ARM64 and an explicit x64 control.
public final class ArmProbe {
    public static void main(String[] args) throws Throwable {
        var control = args.length == 1 && args[0].equals("--x64-control");
        if (!control && args.length != 0) throw new IllegalArgumentException("Expected [--x64-control]");
        var arch = System.getProperty("os.arch");
        var linker = Linker.nativeLinker();
        var abi = linker.getClass().getSimpleName();
        try (var selector = Selector.open()) {
            var provider = selector.provider().getClass().getSimpleName();
            System.out.println(System.getProperty("os.name") + " " + arch + " " + abi + " " + provider);
            if (!System.getProperty("os.name").equals("Linux") || !provider.equals("EPollSelectorProvider")
                    || !arch.equals(control ? "amd64" : "aarch64")
                    || !abi.equals(control ? "SysVx64Linker" : "LinuxAArch64Linker")) {
                throw new AssertionError("Unexpected Linux platform or providers");
            }
        }
        files();
        sockets();
        sort(linker);
        System.out.println("Linux probe passed: NOFOLLOW_LINKS, mapped atomic, virtual socket, qsort callback");
    }

    private static void files() throws IOException {
        var dir = Files.createTempDirectory("arm-probe-");
        var file = dir.resolve("file");
        var link = dir.resolve("link");
        try {
            Files.writeString(file, "ABCD");
            Files.createSymbolicLink(link, file.getFileName());
            try (var channel = FileChannel.open(file, READ, WRITE, NOFOLLOW_LINKS);
                 var arena = Arena.ofConfined()) {
                var mapped = channel.map(FileChannel.MapMode.READ_WRITE, 0, Integer.BYTES, arena);
                if (!JAVA_INT.varHandle().compareAndSet(mapped, 0L, 0x44434241, 0x44434245)) {
                    throw new AssertionError("Mapped little-endian compare-and-set failed");
                }
                mapped.force();
            }
            if (!Files.readString(link).equals("EBCD")) throw new AssertionError("Mapped write lost");
            try (var _ = FileChannel.open(link, READ, NOFOLLOW_LINKS)) {
                throw new AssertionError("NOFOLLOW_LINKS followed a symlink");
            } catch (IOException expected) {
                // Linux x64 and ARM64 encode O_NOFOLLOW differently.
            }
        } finally {
            Files.deleteIfExists(link);
            Files.deleteIfExists(file);
            Files.delete(dir);
        }
    }

    private static void sockets() throws Exception {
        try (var threads = Executors.newVirtualThreadPerTaskExecutor();
             var server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(10_000);
            var reply = threads.submit(() -> {
                try (var client = new Socket()) {
                    client.connect(server.getLocalSocketAddress(), 10_000);
                    client.setSoTimeout(10_000);
                    client.getOutputStream().write('A');
                    return client.getInputStream().read();
                }
            });
            try (var peer = server.accept()) {
                peer.setSoTimeout(10_000);
                if (peer.getInputStream().read() != 'A') throw new AssertionError("Lost request");
                peer.getOutputStream().write('B');
            }
            if (reply.get() != 'B') throw new AssertionError("Lost reply");
        }
    }

    private static void sort(Linker linker) throws Throwable {
        var qsort = linker.downcallHandle(linker.defaultLookup().find("qsort").orElseThrow(),
                FunctionDescriptor.ofVoid(ADDRESS, JAVA_LONG, JAVA_LONG, ADDRESS));
        var compare = MethodHandles.lookup().findStatic(ArmProbe.class, "compare",
                MethodType.methodType(int.class, MemorySegment.class, MemorySegment.class));
        try (var arena = Arena.ofConfined()) {
            var callback = linker.upcallStub(compare, FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS), arena);
            var values = arena.allocateFrom(JAVA_INT, 7, -2, 3);
            qsort.invokeExact(values, 3L, JAVA_INT.byteSize(), callback);
            if (!Arrays.equals(values.toArray(JAVA_INT), new int[]{-2, 3, 7})) {
                throw new AssertionError("qsort callback failed");
            }
        }
    }

    private static int compare(MemorySegment left, MemorySegment right) {
        return Integer.compare(left.reinterpret(Integer.BYTES).get(JAVA_INT, 0),
                right.reinterpret(Integer.BYTES).get(JAVA_INT, 0));
    }
}
