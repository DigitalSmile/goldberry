package dev.goldberry.guest.probe.agent;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import dev.goldberry.guest.probe.protocol.BuildSession;
import dev.goldberry.guest.probe.protocol.LinuxJob;
import dev.goldberry.guest.probe.workspace.Workspace;

/// Unprivileged, one-shot Linux build agent. Its standard streams belong to
/// the private job port. Only diagnostics may go to the guest console.
public final class GuestAgent {
    private GuestAgent() {}

    public static void main(String[] args) throws IOException, InterruptedException {
        if (!System.getProperty("os.name").equals("Linux")) {
            throw new IOException("Expected a Linux guest");
        }
        var prefix = "goldberry.boot=";
        var boot = args.length == 1 ? args[0] : Arrays.stream(Files.readString(Path.of("/proc/cmdline")).strip().split(" "))
                .filter(arg -> arg.startsWith(prefix)).findFirst().orElseThrow().substring(prefix.length());
        var port = new FileInputStream(FileDescriptor.in) {
            // virtio ports cannot seek or report pending bytes after a short read.
            @Override public int available() { return 0; }
        };
        var input = new DataInputStream(new BufferedInputStream(port));
        var output = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out)));
        try {
            execute(new BuildSession(UUID.fromString(boot)), System.getProperty("os.arch"), input, output, Path.of("workspace"));
        } catch (CancellationException cancelled) {
            System.err.println(cancelled.getMessage());
        }
    }

    /// Run one task in a new guest workspace. No command text from
    /// the coordinator is passed to a shell.
    public static void execute(BuildSession session, String arch, DataInputStream in, DataOutputStream out, Path root)
            throws IOException, InterruptedException {
        var target = switch (arch) {
            case "amd64" -> LinuxJob.X64;
            case "aarch64" -> LinuxJob.ARM64;
            default -> throw new IOException("Unsupported Linux guest architecture: " + arch);
        };
        out.writeUTF(session.greeting(target));
        out.flush();
        var request = in.readUTF();
        LinuxJob job;
        if (request.equals("PROJECT")) {
            var id = in.readUTF();
            job = LinuxJob.project(in.readUTF(), id, target);
        } else {
            job = LinuxJob.forTask(request);
            if (!target.equals(job.target())) {
                throw new IOException("The fixed Linux fixture requires " + job.target());
            }
        }
        Workspace.receive(root, in);
        var result = root.toRealPath().resolve(job.project() ? "goldberry-guest-result" : "app/build/guest-result");
        var builder = new ProcessBuilder("./gradlew", "--offline", "--no-daemon", "--max-workers=1", "--console=plain",
                "-Pgoldberry.guest=true", "-Pgoldberry.job=" + job.id());
        if (job.project()) {
            if (!Files.isRegularFile(root.resolve("goldberry-guest.properties")) || Files.exists(result)) {
                throw new IOException("Missing guest context or existing guest output");
            }
            builder.command().add("-Pgoldberry.guestContext=goldberry-guest.properties");
            if (Files.isRegularFile(root.resolve("goldberry-guest.init.gradle"))) {
                builder.command().add("--init-script");
                builder.command().add("goldberry-guest.init.gradle");
            }
        }
        builder.command().add(job.task());
        var wrapper = builder.directory(root.toFile()).redirectErrorStream(true).start();
        final int pending = -2;
        var reply = new AtomicInteger(pending);
        try {
            wrapper.getOutputStream().close();
            out.writeUTF("STARTED");
            out.flush();
            var control = Thread.startVirtualThread(() -> {
                try {
                    reply.set(in.read());
                } catch (IOException ignored) {
                    reply.set(-1);
                }
                if (wrapper.isAlive()) {
                    stop(wrapper);
                }
            });
            var buffer = new byte[BuildSession.LOG_CHUNK];
            try (var stream = wrapper.getInputStream()) {
                for (int count; (count = stream.read(buffer)) != -1;) {
                    out.writeInt(count);
                    out.write(buffer, 0, count);
                    out.flush();
                }
            }
            int status = wrapper.waitFor();
            if (reply.get() != pending) {
                checkReply(reply.get());
                throw new IOException("Premature job receipt");
            }
            out.writeInt(0);
            out.writeInt(status);
            if (status == 0) {
                if (!result.toRealPath().equals(result)) {
                    throw new IOException("Linked guest output directory");
                }
                if (job.project()) {
                    Files.writeString(result.resolve("report.txt"), job.successReport(), StandardOpenOption.CREATE_NEW);
                }
                Workspace.send(result, out);
            }
            out.flush();
            // Keep the VM alive until the coordinator has read the last bytes.
            control.join();
            checkReply(reply.get());
        } finally {
            if (wrapper.isAlive()) {
                stop(wrapper);
            }
        }
    }

    private static void checkReply(int reply) throws IOException {
        if (reply == BuildSession.CANCEL) {
            throw new CancellationException("Guest job cancelled");
        }
        if (reply != BuildSession.ACK) {
            throw new IOException("Missing job receipt");
        }
    }

    private static void stop(Process wrapper) {
        var children = wrapper.descendants().toList();
        children.forEach(ProcessHandle::destroy);
        wrapper.toHandle().destroy();
        try {
            wrapper.waitFor(3, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            children.forEach(ProcessHandle::destroyForcibly);
            wrapper.destroyForcibly();
        }
    }
}
