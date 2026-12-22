package com.example.hello;

import java.io.IOException;
import java.lang.foreign.Linker;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.spi.SelectorProvider;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.Executors;

import dev.goldberry.bind.runtime.BoundModel;

/// Runs the relocated native Counter on the destination runner. The expected target comes
/// from the CI matrix, independently of the platform reported by the compiled application.
public final class CounterSmoke {
    private static final int SOCKET_TIMEOUT = 10_000;

    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !args[0].equals("--smoke")) {
            throw new IllegalArgumentException("Expected --smoke <target-id>");
        }
        var target = args[1];
        checkRuntime(target);
        checkFiles();
        checkLoopback();
        var app = new Hello();
        if (!Hello.class.getModule().isNamed() || !app.models().stream().allMatch(BoundModel.class::isInstance)) {
            throw new AssertionError("Expected a modular Counter with woven models");
        }
        // Check the packaged KDL and CSS, the initial paint, the bound label and the Reset action.
        app.verifyCounter();
        System.out.println("Goldberry E2E passed: " + target);
    }

    static void checkRuntime(String target) {
        var os = System.getProperty("os.name");
        var arch = System.getProperty("os.arch");
        var files = FileSystems.getDefault().provider().getClass().getSimpleName();
        var selector = SelectorProvider.provider().getClass().getSimpleName();
        var linker = Linker.nativeLinker().getClass().getSimpleName();
        System.out.printf("Runtime %s %s, %s, %s, %s%n", os, arch, files, selector, linker);
        var matches = switch (target) {
            case "linux-x64", "linux-aarch64" -> os.equals("Linux") && files.equals("LinuxFileSystemProvider")
                    && selector.equals("EPollSelectorProvider")
                    && (target.equals("linux-x64")
                    ? arch.equals("amd64") && linker.equals("SysVx64Linker")
                    : arch.equals("aarch64") && linker.equals("LinuxAArch64Linker"));
            case "windows-x64" -> os.startsWith("Windows") && arch.equals("amd64")
                    && files.equals("WindowsFileSystemProvider") && selector.equals("WEPollSelectorProvider")
                    && linker.equals("Windowsx64Linker");
            case "macos-aarch64" -> os.equals("Mac OS X") && arch.equals("aarch64")
                    && files.equals("MacOSXFileSystemProvider") && selector.equals("KQueueSelectorProvider")
                    && linker.equals("MacOsAArch64Linker");
            default -> throw new IllegalArgumentException("Unknown target " + target);
        };
        if (!matches) throw new AssertionError("Unexpected runtime for " + target);
    }

    static void checkFiles() throws IOException {
        var dir = Files.createTempDirectory("Counter E2E ");
        var source = dir.resolve("файл.txt");
        var moved = dir.resolve("新 name.txt");
        try {
            Files.writeString(source, "first", StandardOpenOption.CREATE_NEW);
            Files.writeString(source, " second", StandardOpenOption.APPEND);
            Files.move(source, moved);
            if (!Files.readString(moved).equals("first second")) throw new AssertionError("Append or rename failed");
            Files.writeString(moved, "ok", StandardOpenOption.TRUNCATE_EXISTING);
            if (!Files.readString(moved).equals("ok")) throw new AssertionError("Truncate failed");
        } finally {
            Files.deleteIfExists(source);
            Files.deleteIfExists(moved);
            Files.delete(dir);
        }
    }

    static void checkLoopback() throws Exception {
        try (var threads = Executors.newVirtualThreadPerTaskExecutor();
             var server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(SOCKET_TIMEOUT);
            var reply = threads.submit(() -> {
                try (var client = new Socket()) {
                    client.connect(server.getLocalSocketAddress(), SOCKET_TIMEOUT);
                    client.setSoTimeout(SOCKET_TIMEOUT);
                    client.getOutputStream().write('A');
                    return client.getInputStream().read();
                }
            });
            try (var peer = server.accept()) {
                peer.setSoTimeout(SOCKET_TIMEOUT);
                if (peer.getInputStream().read() != 'A') throw new AssertionError("Lost loopback request");
                peer.getOutputStream().write('B');
            }
            if (reply.get() != 'B') throw new AssertionError("Lost loopback reply");
        }
    }
}
