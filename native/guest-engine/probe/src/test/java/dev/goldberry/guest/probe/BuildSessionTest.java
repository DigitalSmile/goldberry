package dev.goldberry.guest.probe;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;

import dev.goldberry.guest.probe.agent.GuestAgent;
import dev.goldberry.guest.probe.protocol.BuildSession;
import dev.goldberry.guest.probe.protocol.LinuxJob;
import dev.goldberry.guest.probe.workspace.Workspace;

/// Runs the two protocol ends in separate JVMs with a local stand-in for the Wrapper.
final class BuildSessionTest {
    private static final EngineChecks CHECKS = EngineWorkerTest.checks(BuildSessionTest.class);
    private static final BuildSession JOB = new BuildSession(new UUID(1, 2));

    private BuildSessionTest() {}

    public static void main(String[] args) throws Exception {
        var input = new DataInputStream(System.in);
        var output = new DataOutputStream(System.out);
        var workspace = Path.of(args[0], "guest");
        if (args[1].equals("invalid")) {
            output.writeUTF(JOB.greeting());
            output.flush();
            input.readUTF();
            Workspace.receive(workspace, input);
            output.writeUTF("STARTED");
            output.writeInt(BuildSession.LOG_CHUNK + 1);
            output.flush();
            return;
        }
        try {
            GuestAgent.execute(JOB, input, output, workspace);
        } catch (CancellationException error) {
            if (!args[1].equals("cancel")) {
                throw error;
            }
            System.exit(2);
        }
    }

    static void check() throws Exception {
        for (var job : LinuxJob.values()) {
            var args = List.of(EngineWorker.linuxArguments(Path.of("engine directory"), JOB.boot(), job));
            if (!args.contains("virtio-serial-pci") || !args.get(args.indexOf("-nic") + 1).equals("none")
                    || !args.get(args.indexOf("-m") + 1).equals(job == LinuxJob.NATIVE ? "8192" : "4096")
                    || !args.getLast().endsWith("goldberry.boot=" + JOB.boot())) {
                throw new AssertionError("Unexpected Linux profile for " + job);
            }
        }
        try {
            LinuxJob.forTask(":app:guestNativeCheck --init-script untrusted");
            throw new AssertionError("Accepted arbitrary arguments for a guest job");
        } catch (IOException expected) {
            // The agent accepts only exact task names.
        }
        run(LinuxJob.JVM, """
                mkdir -p app/build/guest-result
                cd app/build/guest-result
                echo jar > app.jar
                echo core > goldberry-core.jar
                echo 'linux-probe linux-x64 :app:guestCheck passed' > report.txt
                """, 0);
        var bundle = """
                mkdir -p app/build/guest-result
                cd app/build/guest-result
                echo executable > counter
                chmod +x counter
                echo primary > libcounter.so
                echo support > libsupport.so
                echo 'linux-probe linux-x64 :app:guestNativeCheck passed' > report.txt
                """;
        run(LinuxJob.NATIVE, bundle, 0);
        run(LinuxJob.NATIVE, "exit 17", 17);
        refuse("invalid", "exit 0", JOB, "log chunk");
        refuse("wrong-guest", "exit 0", new BuildSession(UUID.randomUUID()), "boot ID");
        refuse("empty", bundle + ": > libsupport.so", JOB, "libsupport.so");
        refuse("mode", bundle + "chmod -x counter", JOB, "not executable");
        refuse("extra", bundle + "touch unexpected", JOB, "contents");
        refuse("wrong-report", bundle + "echo 'linux-probe linux-x64 :app:guestCheck passed' > report.txt",
                JOB, "smoke report");
        cancel();
        System.out.println("Agent identity, workspace, Wrapper, results, failure and cancellation passed");
    }

    private static Path fixture(String body) throws IOException {
        var root = Files.createTempDirectory(Path.of("."), "application with spaces ");
        var host = Files.createDirectory(root.resolve("host"));
        var wrapper = Files.writeString(host.resolve("gradlew"), "#!/bin/sh\nset -eu\necho \"$@\" >&2\n" + body + "\n");
        if (!wrapper.toFile().setExecutable(true, true)) {
            throw new IOException("Cannot mark the test Wrapper executable");
        }
        return root;
    }

    private static void run(LinuxJob job, String body, int expected) throws Exception {
        var root = fixture(body);
        try (var worker = CHECKS.start(root.toString(), "normal")) {
            var log = new ByteArrayOutputStream();
            var incoming = root.resolve("incoming");
            int status = JOB.exchange(worker.process(), job, root.resolve("host"), incoming, log);
            worker.expectExit(0);
            var args = log.toString(StandardCharsets.UTF_8);
            if (status != expected || Files.exists(incoming) != (status == 0)
                    || !args.contains("--offline") || !args.contains("-Pgoldberry.guest=true")
                    || !args.strip().endsWith(job.task()) || Files.exists(root.resolve("host/app"))) {
                throw new AssertionError("Unexpected guest job result " + status + ": " + args);
            }
        }
    }

    private static void refuse(String mode, String script, BuildSession job, String message) throws Exception {
        var root = fixture(script);
        try (var worker = CHECKS.start(root.toString(), mode)) {
            job.exchange(worker.process(), LinuxJob.NATIVE, root.resolve("host"), root.resolve("incoming"),
                    new ByteArrayOutputStream());
            throw new AssertionError("Accepted " + mode);
        } catch (IOException failure) {
            if (!failure.getMessage().contains(message)) {
                throw failure;
            }
        }
    }

    private static void cancel() throws Exception {
        var root = fixture("exec sleep 600");
        try (var worker = CHECKS.start(root.toString(), "cancel")) {
            var in = new DataInputStream(worker.process().getInputStream());
            var out = new DataOutputStream(worker.process().getOutputStream());
            if (!JOB.greeting().equals(in.readUTF())) {
                throw new AssertionError("Missing readiness");
            }
            out.writeUTF(LinuxJob.JVM.task());
            Workspace.send(root.resolve("host"), out);
            out.flush();
            if (!"STARTED".equals(in.readUTF())) {
                throw new AssertionError("Missing Wrapper start");
            }
            out.writeByte(BuildSession.CANCEL);
            out.flush();
            worker.expectExit(2);
        }
    }
}
