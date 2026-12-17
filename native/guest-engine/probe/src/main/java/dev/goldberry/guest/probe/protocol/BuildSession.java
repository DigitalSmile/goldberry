package dev.goldberry.guest.probe.protocol;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;

import dev.goldberry.guest.probe.workspace.Workspace;

/// One offline application job on a private, ordered virtio port. The boot
/// identifier binds the ready message to the instance before sending source.
public record BuildSession(UUID boot) {
    public static final int LOG_CHUNK = 8192;
    public static final int ACK = 1;
    public static final int CANCEL = 2;

    public String greeting() {
        return "GBA/1 linux-x64 " + boot;
    }

    /// Receive into unpublished staging. The caller also verifies the VM exit.
    public int exchange(Process guest, LinuxJob job, Path workspace, Path incoming, OutputStream log)
            throws IOException {
        var in = new DataInputStream(guest.getInputStream());
        var out = new DataOutputStream(guest.getOutputStream());
        if (!greeting().equals(in.readUTF())) {
            throw new IOException("Unexpected guest agent, target or boot ID");
        }
        System.out.println("Linux x64 agent ready. Transferring the application workspace.");
        out.writeUTF(job.task());
        Workspace.send(workspace, out);
        out.flush();
        if (!"STARTED".equals(in.readUTF())) {
            throw new IOException("Guest failed to start the project Wrapper");
        }
        System.out.println("Running " + job.task() + " through the guest Wrapper.");
        var cancel = Thread.ofPlatform().unstarted(() -> cancel(guest, out));
        Runtime.getRuntime().addShutdownHook(cancel);
        try {
            return collect(in, out, job, incoming, log);
        } finally {
            try {
                Runtime.getRuntime().removeShutdownHook(cancel);
            } catch (IllegalStateException shuttingDown) {
                // A signal started the hook while the reader was still collecting output.
                throw new CancellationException("Linux job cancelled");
            }
        }
    }

    private static void cancel(Process guest, DataOutputStream out) {
        try {
            out.writeByte(CANCEL);
            out.flush();
            guest.waitFor(5, TimeUnit.SECONDS);
        } catch (IOException ignored) {
            // The guest may already have exited.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            guest.destroyForcibly();
        }
    }

    private static int collect(DataInputStream in, DataOutputStream out, LinuxJob job, Path incoming, OutputStream log)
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
        out.writeByte(ACK);
        out.flush();
        return status;
    }
}
