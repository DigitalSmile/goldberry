package dev.goldberry.gradle.application.packaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.logging.Logging;
import org.gradle.process.ExecOperations;
import org.gradle.process.ExecResult;
import org.gradle.process.ExecSpec;
import org.gradle.process.JavaExecSpec;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.progress.BuildProgress;

class OpenPgpTest {
    @Test
    void rejectsShortAndInvalidKeysWithoutEchoingThem() {
        assertThrows(GradleException.class, () -> new OpenPgp("0123456789ABCDEF"));
        var error = assertThrows(GradleException.class, () -> new OpenPgp("test-secret"));
        assertFalse(error.getMessage().contains("test-secret"));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void pinsTheSignerAndRejectsTampering(@TempDir Path directory) throws IOException {
        assumeTrue(Files.isExecutable(Path.of("/usr/bin/gpg")) && Files.isExecutable(Path.of("/usr/bin/gpgconf")));
        var project = ProjectBuilder.builder().withProjectDir(directory.toFile()).build();
        var processes = project.getObjects().newInstance(DebianPackageTest.Services.class).getProcesses();
        // Keep the agent's Unix socket path short even in a deeply nested build directory.
        var home = Files.createTempDirectory(Path.of("/tmp"), "gb-pgp-");
        var isolated = new Keyring(processes, home);
        try {
            var primary = isolated.create("--quick-generate-key", "Test <test@example.invalid>", "ed25519", "cert", "0");
            var subkey = isolated.create("--quick-add-key", primary, "ed25519", "sign", "0");
            var deb = Files.writeString(directory.resolve("example.deb"), "package bytes");
            var signature = directory.resolve("example.deb.asc");
            var signer = new OpenPgp(primary.toLowerCase(Locale.ROOT));
            var other = new OpenPgp("A".repeat(40));
            assertThrows(IOException.class, () -> other.sign(deb, signature, new InstallerTools(isolated, null)));
            try (var progress = new BuildProgress(directory, "linux-x64", ":nativePackageDeb",
                    Logging.getLogger(getClass()), BuildProgress.Step.SIGN)) {
                signer.sign(deb, signature, new InstallerTools(isolated, progress));
                progress.success();
                assertEquals(List.of("native-sign-deb gpg 0", "native-sign-deb gpg 0"),
                        InstallerProgressTest.toolExits(progress));
                var output = Files.readString(progress.logFile())
                        + Files.readString(progress.logFile().resolveSibling("events.jsonl"));
                assertFalse(output.contains(primary));
                assertFalse(output.contains(subkey));
            }
            assertTrue(Files.readString(signature).startsWith("-----BEGIN PGP SIGNATURE-----"));
            new OpenPgp(subkey).verify(deb, signature, isolated);
            assertThrows(IOException.class, () -> other.verify(deb, signature, isolated));
            Files.writeString(deb, "changed");
            assertThrows(IOException.class, () -> signer.verify(deb, signature, isolated));
            Files.writeString(deb, "package bytes");
            Files.writeString(signature, "invalid");
            assertThrows(IOException.class, () -> signer.verify(deb, signature, isolated));
        } finally {
            isolated.exec(exec -> exec.commandLine("gpgconf", "--homedir", home, "--kill", "gpg-agent"));
            ArchiveFiles.removeOutput(home);
        }
    }

    private record Keyring(ExecOperations processes, Path home) implements ExecOperations {
        @Override
        public ExecResult exec(Action<? super ExecSpec> action) {
            return processes.exec(spec -> {
                action.execute(spec);
                spec.environment("GNUPGHOME", home.toString());
            });
        }

        @Override
        public ExecResult javaexec(Action<? super JavaExecSpec> action) {
            throw new AssertionError();
        }

        String create(String... arguments) {
            var status = new ByteArrayOutputStream();
            exec(spec -> {
                spec.commandLine("gpg", "--no-options", "--batch", "--pinentry-mode", "loopback",
                        "--passphrase", "", "--status-fd", "1");
                spec.args((Object[]) arguments);
                spec.setStandardOutput(status);
                spec.setErrorOutput(OutputStream.nullOutputStream());
            });
            return status.toString(StandardCharsets.UTF_8).lines().filter(line -> line.startsWith("[GNUPG:] KEY_CREATED "))
                    .findFirst().orElseThrow().split(" ")[3];
        }
    }
}
