package dev.goldberry.gradle.application.packaging;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;

import org.gradle.api.GradleException;
import org.gradle.process.ExecOperations;

/// A pinned OpenPGP signer for detached package signatures. GnuPG owns the keyring and agent.
public record OpenPgp(String fingerprint) {
    private static final String INVALID = "Cannot verify the detached DEB signature. Check the package, "
            + "signature and public key for goldberry.packaging.linux.signingKey.";

    /// Accepts a full primary or signing subkey fingerprint.
    public OpenPgp {
        if (!fingerprint.matches("[0-9A-Fa-f]{40}([0-9A-Fa-f]{24})?")) {
            throw new GradleException("Set goldberry.packaging.linux.signingKey to a full OpenPGP fingerprint.");
        }
        fingerprint = fingerprint.toUpperCase(Locale.ROOT);
    }

    void sign(Path deb, Path asc, ExecOperations processes) throws IOException {
        gpg(processes, "Cannot sign the DEB. Check goldberry.packaging.linux.signingKey and unlock the key in gpg-agent.",
                "--local-user", fingerprint, "--armor", "--output", asc.toAbsolutePath(),
                "--detach-sign", deb.toAbsolutePath());
        verify(deb, asc, processes);
    }

    /// Requires one valid binary signature by the selected key or a signing subkey of the selected certificate.
    public void verify(Path deb, Path asc, ExecOperations processes) throws IOException {
        if (!Files.isRegularFile(deb, LinkOption.NOFOLLOW_LINKS) || !Files.isRegularFile(asc, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException(INVALID);
        }
        var report = gpg(processes, INVALID, "--verify", asc.toAbsolutePath(), deb.toAbsolutePath());
        var signatures = report.lines().filter(line -> line.startsWith("[GNUPG:] VALIDSIG ")).toList();
        // VALIDSIG alone also covers expired and revoked keys.
        if (signatures.size() != 1 || report.lines().noneMatch(line -> line.startsWith("[GNUPG:] GOODSIG "))) {
            throw new IOException(INVALID);
        }
        var fields = signatures.get(0).split(" ");
        if (fields.length < 11 || !fields[10].equals("00")
                || !(fingerprint.equals(fields[2]) || fields.length >= 12 && fingerprint.equals(fields[11]))) {
            throw new IOException(INVALID);
        }
    }

    private static String gpg(ExecOperations processes, String failure, Object... arguments) throws IOException {
        var status = new ByteArrayOutputStream();
        try {
            var result = processes.exec(exec -> {
                exec.commandLine("gpg", "--no-options", "--batch", "--no-tty", "--pinentry-mode", "error",
                        "--no-auto-key-retrieve", "--status-fd", "1");
                exec.args(arguments);
                exec.setStandardOutput(status);
                exec.setErrorOutput(OutputStream.nullOutputStream());
                exec.setIgnoreExitValue(true);
            });
            if (result.getExitValue() != 0) {
                throw new IOException(failure);
            }
        } catch (GradleException e) {
            throw new IOException("Cannot run gpg. Check that GnuPG is installed and on PATH.");
        }
        return status.toString(StandardCharsets.UTF_8);
    }
}
