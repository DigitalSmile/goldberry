package dev.goldberry.guest.probe;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import dev.goldberry.guest.probe.protocol.BuildSession;
import dev.goldberry.guest.probe.protocol.LinuxJob;
import dev.goldberry.guest.probe.workspace.Workspace;

/// Signals the supervisor alone while a stand-in engine is booting, running or powering off.
final class LinuxSupervisorTest {
    private static final EngineChecks CHECKS = EngineWorkerTest.checks(LinuxSupervisorTest.class);

    private LinuxSupervisorTest() {}

    public static void main(String[] args) throws Exception {
        if (!args[0].equals("linux-engine") && !args[0].equals("linux-kvm-engine")) {
            CHECKS.linuxJob(LinuxJob.project(":demo:check", UUID.randomUUID().toString()),
                    LinuxMachine.valueOf(args[1]), List.of(args[0]));
            return;
        }
        var phase = args[3];
        if (phase.equals("running") != args[0].equals("linux-kvm-engine")) {
            throw new AssertionError("Unexpected worker for " + phase);
        }
        if (!phase.equals("booting")) {
            var out = new DataOutputStream(System.out);
            var in = new DataInputStream(System.in);
            out.writeUTF(new BuildSession(UUID.fromString(args[1])).greeting());
            out.flush();
            if (!in.readUTF().equals("PROJECT") || in.readUTF().isEmpty() || !in.readUTF().equals(":demo:check")) {
                throw new AssertionError("Unexpected project request");
            }
            Workspace.receive(Path.of("guest-" + phase), in);
            out.writeUTF("STARTED");
            if (phase.equals("running")) {
                var line = "running\n".getBytes(StandardCharsets.UTF_8);
                out.writeInt(line.length);
                out.write(line);
                out.flush();
                if (in.read() == BuildSession.CANCEL) {
                    Files.createFile(Path.of("cancelled"));
                }
                return;
            }
            out.writeInt(0);
            out.writeInt(17);
            out.flush();
            if (in.read() != BuildSession.ACK) {
                throw new AssertionError("Expected receipt before shutdown");
            }
        }
        System.err.println(phase);
        new CountDownLatch(1).await(60, TimeUnit.SECONDS);
        throw new AssertionError("Supervisor left the engine running");
    }

    static void check() throws Exception {
        Files.createDirectory(Path.of("workspace"));
        for (var phase : List.of("booting", "running", "stopping")) {
            var machine = phase.equals("running") ? LinuxMachine.KVM : LinuxMachine.X64;
            var process = CHECKS.builder(phase, machine.name()).redirectErrorStream(true).start();
            try (var supervisor = new EngineChecks.Worker(process, phase)) {
                var reached = CompletableFuture.supplyAsync(() -> process.inputReader().lines().anyMatch(phase::equals),
                        Thread::startVirtualThread);
                if (!reached.get(20, TimeUnit.SECONDS)) {
                    throw new AssertionError("Worker missed " + phase);
                }
                var child = process.children().findFirst().orElseThrow();
                try {
                    supervisor.process().toHandle().destroy();
                    if (!process.waitFor(20, TimeUnit.SECONDS) || child.isAlive()) {
                        throw new AssertionError("Worker survived cancellation while " + phase);
                    }
                } finally {
                    child.destroyForcibly();
                }
            }
        }
        if (!Files.exists(Path.of("cancelled")) || Files.exists(Path.of("gradle.log")) || Files.exists(Path.of("result"))) {
            throw new AssertionError("Expected protocol cancellation, streamed logs and no result");
        }
    }
}
