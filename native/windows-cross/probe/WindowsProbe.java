package dev.goldberry.prototype.windows.probe;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.util.concurrent.TimeUnit.SECONDS;

import java.io.File;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousServerSocketChannel;
import java.nio.channels.Selector;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executors;

/// Exercises Windows JDK providers and the Win64 calling convention on the target.
public final class WindowsProbe {
    public static void main(String[] args) throws Throwable {
        var os = System.getProperty("os.name");
        var arch = System.getProperty("os.arch");
        if (!os.startsWith("Windows") || !arch.equals("amd64")) {
            throw new AssertionError("Expected Windows x64, got " + os + " " + arch);
        }
        if (!File.separator.equals("\\") || File.separatorChar != '\\'
                || !File.pathSeparator.equals(";") || File.pathSeparatorChar != ';'
                || !System.lineSeparator().equals("\r\n")
                || !File.separator.equals(System.getProperty("file.separator"))
                || !File.pathSeparator.equals(System.getProperty("path.separator"))
                || !System.lineSeparator().equals(System.getProperty("line.separator"))) {
            throw new AssertionError("Expected Windows file, path and line separators");
        }
        var linker = Linker.nativeLinker();
        check(linker, "Windowsx64Linker");
        if (linker.canonicalLayouts().get("long").byteSize() != 4) throw new AssertionError("Expected 32-bit C long");
        Linker.Option.captureCallState("GetLastError", "WSAGetLastError", "errno");
        var capture = Linker.Option.captureStateLayout().memberLayouts();
        var names = capture.stream().map(field -> field.name().orElseThrow()).toList();
        if (!names.equals(List.of("GetLastError", "WSAGetLastError", "errno"))) {
            throw new AssertionError("Unexpected call state " + capture);
        }
        var strong = SecureRandom.getInstanceStrong();
        check(strong.getProvider(), "SunMSCAPI");
        if (!strong.getAlgorithm().equals("Windows-PRNG")) throw new AssertionError(strong.getAlgorithm());
        strong.nextBytes(new byte[16]);
        check(FileSystems.getDefault().provider(), "WindowsFileSystemProvider");
        try (var selector = Selector.open()) {
            check(selector.provider(), "WEPollSelectorProvider");
        }
        files();
        try (var server = AsynchronousServerSocketChannel.open()) {
            check(server.provider(), "WindowsAsynchronousChannelProvider");
            sockets(server);
        }
        sort(linker);
        System.out.println("Windows x64 probe passed");
    }

    private static void check(Object value, String expected) {
        var actual = value.getClass().getSimpleName();
        if (!actual.equals(expected)) throw new AssertionError("Expected " + expected + ", got " + actual);
        System.out.println(actual);
    }

    static void files() throws IOException {
        var dir = Files.createTempDirectory("Windows probe ");
        var original = dir.resolve("файл.txt");
        var moved = dir.resolve("新 name.txt");
        try {
            Files.writeString(original, "Goldberry");
            Files.move(original, moved);
            if (!Files.readString(moved).equals("Goldberry")) throw new AssertionError("Lost file contents");
        } finally {
            Files.deleteIfExists(original);
            Files.deleteIfExists(moved);
            Files.delete(dir);
        }
    }

    static void sockets(AsynchronousServerSocketChannel server) throws Exception {
        server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        var accepted = server.accept();
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var reply = threads.submit(() -> {
                try (var client = new Socket()) {
                    client.connect(server.getLocalAddress(), 10_000);
                    client.setSoTimeout(10_000);
                    return client.getInputStream().read();
                }
            });
            try (var peer = accepted.get(10, SECONDS)) {
                peer.write(ByteBuffer.wrap(new byte[]{42})).get(10, SECONDS);
            }
            if (reply.get() != 42) throw new AssertionError("Lost loopback reply");
        }
    }

    static void sort(Linker linker) throws Throwable {
        var qsort = linker.downcallHandle(linker.defaultLookup().findOrThrow("qsort"),
                FunctionDescriptor.ofVoid(ADDRESS, JAVA_LONG, JAVA_LONG, ADDRESS));
        var compare = MethodHandles.lookup().findStatic(WindowsProbe.class, "compare",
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
