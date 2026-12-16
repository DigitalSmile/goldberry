package dev.goldberry.guest.probe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/// Exercises the disposable process boundary. The parent never loads an engine.
record EngineChecks(List<String> launcher) {
    void versions() throws IOException, InterruptedException {
        for (String tool : List.of("qemu-img", "qemu-system-x86_64", "qemu-system-aarch64")) {
            try (var worker = start(tool)) {
                var version = new String(worker.process().getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                worker.expectExit(0);
                var prefix = tool.equals("qemu-img") ? "qemu-img version " : "QEMU emulator version ";
                if (!version.startsWith(prefix)) {
                    throw new AssertionError(tool + " returned an unexpected banner: " + version);
                }
                System.out.println(tool + " " + version.substring(prefix.length()).lines().findFirst().orElseThrow());
            }
        }
    }

    void boot(String profile) throws IOException, InterruptedException {
        try (var first = start(profile)) {
            first.expect('R');
            first.shutdown('A');
        }
        try (var restarted = start(profile); var peer = start(profile)) {
            restarted.expect('R');
            peer.expect('R');
            // Both guests are waiting for input. One must survive the other's exit.
            restarted.shutdown('B');
            peer.shutdown('C');
        }
        System.out.println(profile + " boot, serial echo, shutdown, fresh restart and concurrent workers passed");
    }

    Worker start(String... argv) throws IOException {
        var command = new ArrayList<>(launcher);
        command.addAll(List.of(argv));
        var builder = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT);
        // The Linux launcher sets this marker for an internal JVM re-exec.
        // An independent child needs to read its own module and FFM options.
        builder.environment().remove("_JPACKAGE_LAUNCHER");
        var process = builder.start();
        CompletableFuture.delayedExecutor(60, TimeUnit.SECONDS).execute(process::destroyForcibly);
        return new Worker(process, command.getLast());
    }

    record Worker(Process process, String operation) implements AutoCloseable {
        void expect(char token) throws IOException {
            int actual = process.getInputStream().read();
            if (actual != token) {
                throw new AssertionError(operation + " expected serial byte " + token + ", got " + actual);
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
                throw new AssertionError(operation + " expected status " + status + ", got " + actual);
            }
        }

        @Override
        public void close() {
            process.destroyForcibly();
        }
    }
}
