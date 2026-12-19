package dev.goldberry.guest.probe;

import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import dev.goldberry.guest.probe.ambrosia.Ambrosia;
import dev.goldberry.guest.probe.protocol.BuildSession;
import dev.goldberry.guest.probe.protocol.LinuxJob;
import dev.goldberry.guest.probe.protocol.WorkerSession;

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
        return start(Duration.ofSeconds(60), false, argv);
    }

    boolean session(String job, String profile) throws IOException, InterruptedException {
        var session = new WorkerSession(job, System.out);
        var engine = builder("engine", profile).start();
        return session.run(engine, System.in, System.err);
    }

    void installLinux(Path staging, LinuxMachine machine) throws IOException, InterruptedException {
        try (var tool = startIn(staging, Duration.ofMinutes(1), false, machine.command("disk"))) {
            tool.expectExit(0);
        }
        try (var worker = startIn(staging, Duration.ofMinutes(15), false, machine.command("install"))) {
            var reply = worker.process().getInputStream().readNBytes(6);
            worker.expectExit(0);
            if (!new String(reply, StandardCharsets.US_ASCII).equals("READY\n")) {
                throw new IOException("Linux provisioning failed. Readiness bytes [" + HexFormat.of().formatHex(reply)
                        + "]. See " + staging.resolve("console.log"));
            }
        }
    }

    void linuxJob(LinuxJob job, LinuxMachine machine, List<String> image) throws IOException, InterruptedException {
        if (!job.target().equals(machine.image.target())) {
            throw new IllegalArgumentException("Linux machine does not match the job target");
        }
        if (job.project()) {
            // Gradle owns redaction and persistence for application builds.
            linuxJob(job, machine, image, System.out);
        } else {
            try (var log = Files.newOutputStream(Path.of("gradle.log"), StandardOpenOption.CREATE_NEW)) {
                linuxJob(job, machine, image, log);
            }
        }
    }

    private void linuxJob(LinuxJob job, LinuxMachine machine, List<String> image, OutputStream log)
            throws IOException, InterruptedException {
        var session = new BuildSession(UUID.randomUUID());
        var timeout = Duration.ofMinutes(job == LinuxJob.JVM ? 30 : 90);
        var command = new ArrayList<>(List.of(machine.command("engine"), session.boot().toString(),
                job == LinuxJob.JVM ? "JVM" : "NATIVE"));
        command.addAll(image);
        var incoming = Path.of("incoming");
        var result = Path.of("result");
        if (Files.exists(result, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Use a new Linux job directory");
        }
        var engine = builder(command.toArray(String[]::new)).redirectError(ProcessBuilder.Redirect.INHERIT);
        try (session; var worker = guard(session.start(engine), timeout, command.getFirst())) {
            int status = session.exchange(worker.process(), job, Path.of("workspace"), incoming, log);
            worker.expectExit(0);
            if (status != 0) {
                throw new IOException("Guest Wrapper exited with status " + status + ". See gradle.log.");
            }
        } catch (CancellationException cancelled) {
            System.err.println(cancelled.getMessage());
            return;
        } catch (EOFException failure) {
            throw new IOException("Linux agent disconnected. See console.log and gradle.log.", failure);
        }
        Files.move(incoming, result, StandardCopyOption.ATOMIC_MOVE);
        System.out.println("Linux guest powered off. Collected the application and report in result/.");
    }

    void ambrosia(Ambrosia profile) throws IOException, InterruptedException {
        var id = profile.restoredId();
        boolean traceReset = id.isPresent() && !profile.hvf();
        try (var worker = id.isPresent()
                ? start(Duration.ofMinutes(profile.hvf() ? 15 : 60), traceReset, profile.command(), "ambrosia",
                        Long.toUnsignedString(id.getAsLong()))
                : start(profile.command(), "ambrosia")) {
            // TCG emits several million calls during first boot. Drain them in
            // parallel with the UART so neither pipe blocks the guest.
            var reset = traceReset ? observeReset(worker.process()) : CompletableFuture.completedFuture(null);
            var serial = worker.process().inputReader(StandardCharsets.UTF_8);
            profile.checkSerial(serial);
            if (id.isPresent()) {
                System.out.println(profile.command() + " Ambrosia handed off to macOS. Waiting for first reset.");
            } else {
                // Firmware halts on the blank disk. Ask the QEMU multiplexer to quit (Ctrl-A x).
                var console = worker.process().getOutputStream();
                console.write(new byte[]{1, 'x'});
                console.flush();
            }
            // Keep draining the UART until -no-reboot exits or the hang guard fires.
            serial.transferTo(Writer.nullWriter());
            worker.expectExit(0);
            if (traceReset) {
                reset.join();
                System.out.println(profile.command() + " guest requested PSCI SYSTEM_RESET.");
            }
        }
        System.out.println(profile.command() + (id.isPresent()
                ? " kernel handoff and worker exit observed. Restore finalization required."
                : " Ambrosia firmware reached the blank root disk. No OS installed."));
    }

    private static CompletableFuture<Void> observeReset(Process process) {
        return CompletableFuture.runAsync(() -> {
            try (var trace = process.errorReader(StandardCharsets.UTF_8)) {
                Ambrosia.checkReset(trace);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, Thread::startVirtualThread);
    }

    ProcessBuilder builder(String... argv) {
        var command = new ArrayList<>(launcher);
        command.addAll(List.of(argv));
        var builder = new ProcessBuilder(command);
        if (argv[0].equals(LinuxMachine.forCommand(argv[0]).command("engine"))) {
            // QEMU otherwise puts its writable snapshot in the host's /var/tmp.
            builder.environment().put("TMPDIR", Path.of("").toAbsolutePath().toString());
        }
        // The Linux launcher sets this marker for an internal JVM re-exec.
        // An independent child needs to read its own module and FFM options.
        builder.environment().remove("_JPACKAGE_LAUNCHER");
        return builder;
    }

    private Worker start(Duration timeout, boolean traceReset, String... argv) throws IOException {
        return startIn(Path.of("."), timeout, traceReset, argv);
    }

    private Worker startIn(Path directory, Duration timeout, boolean traceReset, String... argv) throws IOException {
        var builder = builder(argv).directory(directory.toFile());
        if (!traceReset) {
            builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        }
        return guard(builder.start(), timeout, argv[0]);
    }

    private static Worker guard(Process process, Duration timeout, String operation) {
        CompletableFuture.delayedExecutor(timeout.toSeconds(), TimeUnit.SECONDS).execute(() -> {
            if (process.isAlive()) {
                System.err.println(operation + " exceeded the " + timeout.toSeconds() + " second hang guard.");
                process.destroyForcibly();
            }
        });
        return new Worker(process, operation);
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
