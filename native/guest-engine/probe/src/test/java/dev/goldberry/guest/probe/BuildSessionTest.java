package dev.goldberry.guest.probe;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;

import dev.goldberry.guest.probe.agent.GuestAgent;
import dev.goldberry.guest.probe.ffm.SharedEngine.Capability;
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
        if (args[1].equals("old-agent")) {
            output.writeUTF("GBA/1 linux-x64 " + JOB.boot());
            output.flush();
            return;
        }
        if (args[1].equals("no-init-script")) {
            output.writeUTF("GBA/2 linux-x64 " + JOB.boot());
            output.flush();
            if (input.read() != -1) {
                throw new AssertionError("Sent a request to an incompatible agent");
            }
            return;
        }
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
            var arch = args[1].equals("linux-arm64") ? "aarch64" : "amd64";
            GuestAgent.execute(JOB, arch, input, output, workspace);
        } catch (IOException error) {
            if (!args[1].equals("invalid-output") || !error.getMessage().contains(args[2])) {
                throw error;
            }
            System.exit(3);
        } catch (CancellationException error) {
            if (!args[1].equals("cancel")) {
                throw error;
            }
            System.exit(2);
        }
    }

    static void check() throws Exception {
        var home = Path.of("engine directory");
        var temporary = CHECKS.builder("linux-engine").environment().get("TMPDIR");
        if (!Path.of("").toAbsolutePath().toString().equals(temporary)) {
            throw new AssertionError("Snapshots must use the job directory");
        }
        var install = List.of(EngineWorker.installArguments(home, LinuxMachine.X64));
        if (!install.get(install.indexOf("-nic") + 1).equals("none") || !install.contains("tcg,thread=multi")
                || !install.contains("file=tools.tar,format=raw,if=virtio,readonly=on")
                || !install.contains("file=seed.iso,format=raw,media=cdrom,readonly=on")
                || !install.contains("virtserialport,chardev=agent,name=dev.goldberry.provision")) {
            throw new AssertionError("Unsafe Linux installation profile");
        }
        for (var job : List.of("JVM", "NATIVE")) {
            var args = List.of(EngineWorker.linuxArguments(home, JOB.boot(), job, LinuxMachine.X64, null));
            if (!args.contains("virtio-serial-pci") || !args.get(args.indexOf("-nic") + 1).equals("none")
                    || !args.get(args.indexOf("-m") + 1).equals(job.equals("NATIVE") ? "8192" : "4096")
                    || !args.getLast().endsWith("goldberry.boot=" + JOB.boot())) {
                throw new AssertionError("Unexpected Linux profile for " + job);
            }
            var cloud = List.of(EngineWorker.linuxArguments(home, JOB.boot(), job, LinuxMachine.X64, Path.of("a,b/disk.qcow2")));
            if (!cloud.get(cloud.indexOf("-uuid") + 1).equals(JOB.boot().toString()) || !cloud.contains("tcg,thread=multi")
                    || !cloud.getLast().equals("file=a,,b/disk.qcow2,format=qcow2,if=virtio,snapshot=on")
                    || cloud.contains("-initrd") || cloud.contains("-kernel")) {
                throw new AssertionError("Expected an isolated Linux disk for " + job);
            }
        }
        var kvm = LinuxMachine.forCommand("linux-kvm-prepare");
        if (kvm != LinuxMachine.forCommand("linux-kvm-cloud-build") || !kvm.command("install").equals("linux-kvm-install")
                || !kvm.command("engine").equals("linux-kvm-engine") || !kvm.image.target().equals(LinuxJob.X64)
                || !kvm.required.equals(Set.of(Capability.X86_64))
                || !temporary.equals(CHECKS.builder("linux-kvm-engine").environment().get("TMPDIR"))) {
            throw new AssertionError("KVM must select the x64 engine and use the job directory");
        }
        for (var args : List.of(List.of(EngineWorker.installArguments(home, kvm)),
                List.of(EngineWorker.linuxArguments(home, JOB.boot(), "NATIVE", kvm, Path.of("disk.qcow2"))))) {
            if (!args.getFirst().equals("qemu-system-x86_64") || args.indexOf("-accel") != args.lastIndexOf("-accel")
                    || !args.get(args.indexOf("-accel") + 1).equals("kvm") || !args.get(args.indexOf("-cpu") + 1).equals("host")
                    || !args.contains("file:console.log") || !args.contains("stdio,id=agent,signal=off")) {
                throw new AssertionError("KVM must run without emulation fallback and keep the agent port: " + args);
            }
        }
        var armInstall = List.of(EngineWorker.installArguments(home, LinuxMachine.ARM64));
        var arm = List.of(EngineWorker.linuxArguments(home, JOB.boot(), "NATIVE", LinuxMachine.ARM64,
                Path.of("cache/key/disk.qcow2")));
        for (var profile : List.of(armInstall, arm)) {
            if (!profile.getFirst().equals("qemu-system-aarch64") || !profile.contains("virt,gic-version=3")
                    || !profile.contains("cortex-a72")
                    || !profile.contains("tcg,thread=multi") || !profile.get(profile.indexOf("-nic") + 1).equals("none")
                    || !profile.contains("virtio-serial-pci") || !profile.contains("-kernel")) {
                throw new AssertionError("Expected an offline ARM64 guest: " + profile);
            }
        }
        var clean = List.of(EngineWorker.linuxArguments(home, JOB.boot(), "JVM", LinuxMachine.ARM64, null));
        if (!clean.contains("Image") || !clean.contains("initramfs") || !clean.getLast().contains("console=ttyAMA0")
                || clean.contains("-drive") || !arm.get(arm.indexOf("-append") + 1).contains("goldberry.boot=" + JOB.boot())
                || !arm.get(arm.indexOf("-append") + 1).contains("modules_load=rtc-pl031")
                || !armInstall.get(armInstall.indexOf("-append") + 1).contains("ds=nocloud")
                || !armInstall.contains("../Image") || !armInstall.contains("file=seed.iso,format=raw,if=virtio,readonly=on")
                || !arm.contains("cache/Image") || !arm.contains(JOB.boot().toString())
                || !arm.contains("file=cache/key/disk.qcow2,format=qcow2,if=virtio,snapshot=on")
                || !temporary.equals(CHECKS.builder("linux-arm64-engine").environment().get("TMPDIR"))) {
            throw new AssertionError("Unexpected ARM64 kernel, seed or job snapshot");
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
                echo 'goldberry-native-libraries\t1\tlinux-x64' > goldberry-native-libraries.tsv
                echo 'counter\tlibcounter.so\tlibsupport.so' >> goldberry-native-libraries.tsv
                echo 'linux-probe linux-x64 :app:guestNativeCheck passed' > report.txt
                """;
        run(LinuxJob.NATIVE, bundle, 0);
        run(LinuxJob.NATIVE, "exit 17", 17);
        refuse("invalid", "exit 0", JOB, "log chunk");
        refuse("wrong-guest", "exit 0", new BuildSession(UUID.randomUUID()), "boot ID");
        refuse("empty", bundle + ": > libsupport.so", JOB, "libsupport.so");
        refuse("missing-descriptor", bundle + "rm goldberry-native-libraries.tsv",
                JOB, "goldberry-native-libraries.tsv");
        refuse("wrong-descriptor", bundle.replace("\tlinux-x64", "\tlinux-x86"), JOB, "library descriptor");
        refuse("mode", bundle + "chmod -x counter", JOB, "not executable");
        refuse("extra", bundle + "touch unexpected", JOB, "contents");
        refuse("wrong-report", bundle + "echo 'linux-probe linux-x64 :app:guestCheck passed' > report.txt",
                JOB, "smoke report");
        checkProject();
        cancel();
        System.out.println("Agent identity, workspace, Wrapper, results, failure and cancellation passed");
    }

    private static void checkProject() throws Exception {
        var project = LinuxJob.project(":demo-app:desktop:verify_2", UUID.randomUUID().toString());
        for (var task : List.of("run", ":", "::run", ":app:", ":../:run", ":-x", ":app:test --offline",
                ":test\n", ":a/b", ":é", ":" + "x".repeat(1024))) {
            try {
                LinuxJob.project(task, project.id());
                throw new AssertionError("Accepted unsafe task " + task);
            } catch (IOException expected) {
                // The coordinator and agent share this parser.
            }
        }
        for (var id : List.of("linux-probe", "1-2-3-4-5", project.id() + " --info")) {
            try {
                LinuxJob.project(project.task(), id);
                throw new AssertionError("Accepted unsafe job ID " + id);
            } catch (IOException expected) {
                // Even abbreviated UUIDs are invalid.
            }
        }
        var bundle = """
                test "$#" -eq 8
                test "$6" = "-Pgoldberry.job=%s"
                test "$7" = "-Pgoldberry.guestContext=goldberry-guest.properties"
                test "$8" = "%s"
                test -s goldberry-guest.properties
                mkdir -p goldberry-guest-result/distribution/bin goldberry-guest-result/reports
                cd goldberry-guest-result
                echo binary > distribution/bin/application
                echo test > reports/native.xml
                """.formatted(project.id(), project.task());
        run(project, bundle, 0);
        var arm = LinuxJob.project(project.task(), project.id(), "linux-arm64");
        run(arm, bundle, 0);
        refuse("wrong-target", bundle, JOB, arm, "target");
        refuse("linux-arm64", bundle, JOB, project, "target");
        refuse("no-init-script", bundle, JOB, arm, "target");
        try {
            LinuxJob.project(project.task(), project.id(), "linux-aarch64");
            throw new AssertionError("Accepted a classifier as a Linux guest target");
        } catch (IOException expected) {
            // Only the canonical guest selectors belong on the wire.
        }
        rejectFixture("aarch64", "requires linux-x64");
        rejectFixture("arm", "Unsupported Linux guest architecture");
        var automatic = LinuxJob.project(":goldberryPackageGuest", project.id());
        refuse("no-init-script", bundle, JOB, automatic, "guest agent");
        run(automatic, """
                test "$8" = "--init-script"
                test "$9" = "goldberry-guest.init.gradle"
                test "${10}" = ":goldberryPackageGuest"
                mkdir -p goldberry-guest-result/distribution goldberry-guest-result/reports
                echo executable > goldberry-guest-result/distribution/demo
                echo smoke > goldberry-guest-result/reports/smoke.txt
                """, 0);
        run(project, "exit 18", 18);
        refuse("old-agent", bundle, JOB, project, "guest agent");
        refuse("no-binary", bundle + ": > distribution/bin/application", JOB, project, "empty guest distribution");
        refuse("no-test", bundle + ": > reports/native.xml", JOB, project, "empty guest reports");
        refuse("extra-output", bundle + "touch unexpected", JOB, project, "contents");
        rejectOutput(project, bundle + "echo forged > report.txt", "report.txt");
        rejectOutput(project, bundle + "ln -s ../reports/native.xml distribution/link", "Unsupported workspace link");
        rejectOutput(project, "mkdir actual && ln -s actual goldberry-guest-result", "Linked guest output");
    }

    private static void rejectFixture(String arch, String expected) throws Exception {
        var bytes = new ByteArrayOutputStream();
        new DataOutputStream(bytes).writeUTF(LinuxJob.JVM.task());
        var input = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        var reply = new ByteArrayOutputStream();
        try {
            GuestAgent.execute(JOB, arch, input, new DataOutputStream(reply), Path.of("unused"));
            throw new AssertionError("Ran an x64 fixture on " + arch);
        } catch (IOException error) {
            if (error.getMessage() == null || !error.getMessage().contains(expected)) {
                throw error;
            }
        }
        if (arch.equals("aarch64")) {
            var greeting = new DataInputStream(new ByteArrayInputStream(reply.toByteArray())).readUTF();
            if (!greeting.equals("GBA/3 linux-arm64 " + JOB.boot())) {
                throw new AssertionError("Wrong Linux ARM64 greeting");
            }
        } else if (reply.size() != 0) {
            throw new AssertionError("Unrecognized architecture announced readiness");
        }
    }

    private static void rejectOutput(LinuxJob job, String script, String expected) throws Exception {
        var root = fixture(script, job);
        try (var worker = CHECKS.start(root.toString(), "invalid-output", expected)) {
            try {
                JOB.exchange(worker.process(), job, root.resolve("host"), root.resolve("incoming"),
                        new ByteArrayOutputStream());
                throw new AssertionError("Guest exported an unsafe result");
            } catch (EOFException failure) {
                worker.expectExit(3);
            }
        }
    }

    private static Path fixture(String body, LinuxJob job) throws IOException {
        var root = Files.createTempDirectory(Path.of("."), "application with spaces ");
        var host = Files.createDirectory(root.resolve("host"));
        if (job.project()) {
            Files.writeString(host.resolve("goldberry-guest.properties"), "version=1\n");
            if (job.task().equals(":goldberryPackageGuest")) {
                Files.writeString(host.resolve("goldberry-guest.init.gradle"), "// Offline repositories\n");
            }
        }
        var wrapper = Files.writeString(host.resolve("gradlew"), "#!/bin/sh\nset -eu\necho \"$@\" >&2\n" + body + "\n");
        if (!wrapper.toFile().setExecutable(true, true)) {
            throw new IOException("Cannot mark the test Wrapper executable");
        }
        return root;
    }

    private static void run(LinuxJob job, String body, int expected) throws Exception {
        var root = fixture(body, job);
        try (var worker = CHECKS.start(root.toString(), job.target())) {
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
            if (status == 0 && !Files.readString(incoming.resolve("report.txt"))
                    .equals(job.id() + " " + job.target() + " " + job.task() + " passed\n")) {
                throw new AssertionError("Result did not identify the selected task and job");
            }
        }
    }

    private static void refuse(String mode, String script, BuildSession job, String message) throws Exception {
        refuse(mode, script, job, LinuxJob.NATIVE, message);
    }

    private static void refuse(String mode, String script, BuildSession session, LinuxJob job, String message)
            throws Exception {
        var root = fixture(script, job);
        try (var worker = CHECKS.start(root.toString(), mode)) {
            session.exchange(worker.process(), job, root.resolve("host"), root.resolve("incoming"),
                    new ByteArrayOutputStream());
            throw new AssertionError("Accepted " + mode);
        } catch (IOException failure) {
            if (!failure.getMessage().contains(message)) {
                throw failure;
            }
        }
    }

    private static void cancel() throws Exception {
        var root = fixture("exec sleep 600", LinuxJob.JVM);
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
