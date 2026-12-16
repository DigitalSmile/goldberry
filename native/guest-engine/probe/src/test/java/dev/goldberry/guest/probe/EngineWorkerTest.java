package dev.goldberry.guest.probe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/// Exercises the disposable process boundary. The parent never loads an engine.
final class EngineWorkerTest {
    private EngineWorkerTest() {}

    public static void main(String[] args) throws Exception {
        try (var returning = start(".", "fixture", "two words", "", "λ");
                var exiting = start(".", "fixture", "two words", "", "exit")) {
            returning.expectExit(23);
            exiting.expectExit(24);
        }
        System.out.println("C argv, return and exit passed");
        if (args.length == 0) {
            return;
        }
        for (String tool : List.of("qemu-img", "qemu-system-x86_64", "qemu-system-aarch64")) {
            try (var worker = start(args[0], tool, "--version")) {
                var version = new String(worker.process().getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                worker.expectExit(0);
                var prefix = tool.equals("qemu-img") ? "qemu-img version " : "QEMU emulator version ";
                if (!version.startsWith(prefix)) {
                    throw new AssertionError(tool + " returned an unexpected banner: " + version);
                }
                System.out.println(tool + " " + version.substring(prefix.length()).lines().findFirst().orElseThrow());
            }
        }
        try (var first = boot(args[0], args[1])) {
            first.expect('R');
            first.shutdown('A');
        }
        try (var restarted = boot(args[0], args[1]); var peer = boot(args[0], args[1])) {
            restarted.expect('R');
            peer.expect('R');
            // Both guests are waiting for input. One must survive the other's exit.
            restarted.shutdown('B');
            peer.shutdown('C');
        }
        System.out.println("PC boot, ACPI shutdown, fresh restart and concurrent workers passed");
        if (args.length == 3) {
            try (var arm = start(args[0], "qemu-system-aarch64", "-machine", "virt,accel=tcg",
                    "-cpu", "cortex-a57", "-nodefaults", "-display", "none", "-serial", "stdio",
                    "-kernel", args[2])) {
                arm.expect('R');
                arm.shutdown('D');
            }
            System.out.println("AArch64 virt boot, serial echo and PSCI shutdown passed");
        }
    }

    private static Worker boot(String directory, String bios) throws IOException {
        return start(directory, "qemu-system-x86_64", "-L", bios, "-machine", "pc,accel=tcg",
                "-nodefaults", "-display", "none", "-serial", "stdio", "-boot", "a",
                "-drive", "file=boot.img,format=raw,if=floppy,readonly=on");
    }

    private static Worker start(String directory, String... argv) throws IOException {
        var java = Path.of(System.getProperty("java.home"), "bin", "java");
        var command = new ArrayList<>(List.of(java.toString(), "--enable-native-access=ALL-UNNAMED",
                "-cp", System.getProperty("java.class.path"), EngineWorker.class.getName(), directory));
        command.addAll(List.of(argv));
        var process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        CompletableFuture.delayedExecutor(60, TimeUnit.SECONDS).execute(process::destroyForcibly);
        return new Worker(process);
    }

    private record Worker(Process process) implements AutoCloseable {
        void expect(char token) throws IOException {
            int actual = process.getInputStream().read();
            if (actual != token) {
                throw new AssertionError("Expected serial byte " + token + ", got " + actual);
            }
        }

        void shutdown(char token) throws IOException, InterruptedException {
            process.getOutputStream().write(token);
            process.getOutputStream().flush();
            expect(token);
            expectExit(0);
        }

        void expectExit(int status) throws InterruptedException {
            int actual = process.waitFor();
            if (actual != status) {
                throw new AssertionError("Expected status " + status + ", got " + actual);
            }
        }

        @Override
        public void close() {
            process.destroyForcibly();
        }
    }
}
