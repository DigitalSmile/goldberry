package dev.goldberry.guest.probe.protocol;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;

import dev.goldberry.guest.probe.workspace.Workspace;

/// One offline application job on a private, ordered virtio port. The boot
/// identifier binds the ready message to the instance before sending source.
public final class BuildSession implements AutoCloseable {
    public static final int LOG_CHUNK = 8192;
    public static final int ACK = 1;
    public static final int CANCEL = 2;

    private final UUID boot;
    private Thread shutdown;
    private Process child;
    private DataOutputStream control;

    public BuildSession(UUID boot) {
        this.boot = boot;
    }

    public UUID boot() {
        return boot;
    }

    public String greeting() {
        return greeting(LinuxJob.X64);
    }

    public String greeting(String target) {
        return "GBA/3 " + target + " " + boot;
    }

    /// Register before spawning. Shutdown cannot inspect the child until start returns.
    public synchronized Process start(ProcessBuilder command) throws IOException {
        shutdown = Thread.ofPlatform().unstarted(this::cancel);
        Runtime.getRuntime().addShutdownHook(shutdown);
        child = command.start();
        return child;
    }

    @Override
    public void close() {
        if (shutdown != null) {
            try {
                Runtime.getRuntime().removeShutdownHook(shutdown);
            } catch (IllegalStateException shuttingDown) {
                throw new CancellationException("Linux job cancelled");
            }
        }
    }

    /// Receive into unpublished staging. The caller also verifies the VM exit.
    public int exchange(Process guest, LinuxJob job, Path workspace, Path incoming, OutputStream log)
            throws IOException {
        var in = new DataInputStream(guest.getInputStream());
        var out = new DataOutputStream(guest.getOutputStream());
        var hello = in.readUTF();
        boolean legacy = job.target().equals(LinuxJob.X64)
                && ((hello.equals("GBA/2 linux-x64 " + boot)
                        && !Files.exists(workspace.resolve("goldberry-guest.init.gradle")))
                        || (!job.project() && hello.equals("GBA/1 linux-x64 " + boot)));
        if (!greeting(job.target()).equals(hello) && !legacy) {
            throw new IOException("Unexpected guest agent, target or boot ID. Rebuild the image with the current agent.");
        }
        var platform = job.target().equals(LinuxJob.X64) ? "Linux x64" : "Linux ARM64";
        System.out.println(platform + " agent ready. Transferring the application workspace.");
        if (job.project()) {
            out.writeUTF("PROJECT");
            out.writeUTF(job.id());
        }
        out.writeUTF(job.task());
        Workspace.send(workspace, out);
        out.flush();
        if (!"STARTED".equals(in.readUTF())) {
            throw new IOException("Guest failed to start the project Wrapper");
        }
        synchronized (this) {
            control = out;
        }
        try {
            System.out.println("Running " + job.task() + " through the guest Wrapper.");
            int status = collect(in, job, incoming, log);
            synchronized (this) {
                control = null;
                out.writeByte(ACK);
                out.flush();
            }
            return status;
        } finally {
            synchronized (this) {
                control = null;
            }
        }
    }

    private synchronized void cancel() {
        if (child == null || !child.isAlive()) {
            return;
        }
        try {
            if (control != null) {
                control.writeByte(CANCEL);
                control.flush();
                child.waitFor(5, TimeUnit.SECONDS);
            }
        } catch (IOException ignored) {
            // The guest may already have exited.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            child.toHandle().destroyForcibly();
            child.onExit().join();
        }
    }

    private static int collect(DataInputStream in, LinuxJob job, Path incoming, OutputStream log)
            throws IOException {
        var buffer = new byte[LOG_CHUNK];
        int remaining = 16 << 20;
        for (int count; (count = in.readInt()) != 0;) {
            if (count < 0 || count > buffer.length || count > remaining) {
                throw new IOException("Invalid Wrapper log chunk");
            }
            remaining -= count;
            in.readFully(buffer, 0, count);
            log.write(buffer, 0, count);
        }
        int status = in.readInt();
        if (status == 0) {
            Workspace.receive(incoming, in);
            job.verifyResult(incoming);
        }
        return status;
    }
}
