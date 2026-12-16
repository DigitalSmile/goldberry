package dev.goldberry.gradle.application.packaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Base64;
import java.util.List;

import javax.inject.Inject;

import org.gradle.api.GradleException;
import org.gradle.api.logging.Logging;
import org.gradle.process.ExecOperations;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.progress.BuildProgress;

class DebianPackageTest {
    public abstract static class Services {
        @Inject
        public abstract ExecOperations getProcesses();
    }

    @Test
    void rejectsPathsAndInjectedFieldsBeforeStaging() {
        assertThrows(GradleException.class, () -> new DebianPackage(new PackageMetadata("Name", "../outside", "1",
                "Vendor", "linux-x64", "app", null)));
        assertThrows(GradleException.class, () -> new DebianPackage(new PackageMetadata("Name", "com.example", "1.0/../../outside",
                "Vendor", "linux-x64", "app", null)));
        assertThrows(GradleException.class, () -> new DebianPackage(new PackageMetadata("Name\nDepends: fake", "com.example", "1",
                "Vendor", "linux-x64", "app", null)));
        assertThrows(GradleException.class, () -> new DebianPackage(new PackageMetadata("Name", "com.example", "1",
                "Vendor\rBreaks: fake", "linux-x64", "app", null)));
        assertThrows(GradleException.class, () -> new DebianPackage(new PackageMetadata("Name", "com.example", "1",
                "Vendor", "linux-x64", "app\" %f", null)));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void installsPrivateFilesAndDesktopEntryAndChecksFinalPermissions(@TempDir Path dir) throws IOException {
        assumeTrue(Files.isExecutable(Path.of("/usr/bin/dpkg-deb")) && Files.isExecutable(Path.of("/usr/bin/dpkg-shlibdeps")));
        var project = ProjectBuilder.builder().withProjectDir(dir.toFile()).build();
        var processes = project.getObjects().newInstance(Services.class).getProcesses();
        var tools = new InstallerTools(processes, null);
        var distribution = Files.createDirectory(dir.resolve("staged app"));
        var binary = Files.copy(Path.of("/usr/bin/true"), distribution.resolve("hello world"));
        Files.setPosixFilePermissions(binary, PosixFilePermissions.fromString("rwx------"));
        Files.writeString(Files.createDirectories(distribution.resolve("goldberry-libs/core")).resolve("lib.so"), "lib");
        Files.writeString(Files.createDirectory(distribution.resolve("resources")).resolve("hello.css"), "theme");
        var icon = Files.write(dir.resolve("icon.png"), Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="));
        var deb = new DebianPackage(new PackageMetadata("Hello", "com.example.hello", "1.2.0", "Example", "linux-aarch64",
                "hello world", icon));
        var output = dir.resolve("hello.deb");
        deb.build(distribution, output, Files.createDirectory(dir.resolve("build-deb")), tools);
        try (var progress = new BuildProgress(dir, "linux-aarch64", ":nativeVerify",
                Logging.getLogger(getClass()), BuildProgress.Step.VERIFY)) {
            deb.verify(distribution, output, Files.createDirectory(dir.resolve("verify")),
                    new InstallerTools(processes, progress));
            progress.success();
            assertEquals(List.of("native-verify dpkg-shlibdeps 0", "native-verify dpkg-deb 0",
                    "native-verify dpkg-deb 0"), InstallerProgressTest.toolExits(progress));
        }

        var root = dir.resolve("extracted");
        processes.exec(exec -> exec.commandLine("dpkg-deb", "--raw-extract", output, root));
        var control = Files.readString(root.resolve("DEBIAN/control"));
        assertTrue(control.contains("Package: com.example.hello\nVersion: 1.2.0\nArchitecture: arm64\nMaintainer: Example\n"));
        assertTrue(control.contains("Depends: libc6 (>= "));
        var install = root.resolve("usr/lib/com.example.hello");
        var executable = install.resolve("hello world");
        assertEquals(-1, Files.mismatch(binary, executable));
        assertEquals("rwxr-xr-x", PosixFilePermissions.toString(Files.getPosixFilePermissions(executable)));
        assertEquals("lib", Files.readString(install.resolve("goldberry-libs/core/lib.so")));
        assertEquals("theme", Files.readString(install.resolve("resources/hello.css")));
        assertEquals(-1, Files.mismatch(icon, root.resolve("usr/share/pixmaps/com.example.hello.png")));
        var entry = Files.readString(root.resolve("usr/share/applications/com.example.hello.desktop"));
        assertTrue(entry.contains("Name=Hello\nExec=\"/usr/lib/com.example.hello/hello world\"\n"));
        assertTrue(entry.contains("Icon=com.example.hello\n"));

        Files.setPosixFilePermissions(executable, PosixFilePermissions.fromString("rw-r--r--"));
        processes.exec(exec -> {
            exec.environment("SOURCE_DATE_EPOCH", "0");
            exec.commandLine("dpkg-deb", "--root-owner-group", "-Zgzip", "--build", root, output);
        });
        assertThrows(GradleException.class, () -> deb.verify(distribution, output,
                Files.createDirectory(dir.resolve("tampered")), tools));
        Files.writeString(icon, "invalid");
        var invalid = assertThrows(GradleException.class, () -> deb.build(distribution, output,
                Files.createDirectory(dir.resolve("bad-icon")), tools));
        assertTrue(invalid.getMessage().contains("goldberry.packaging.icon"));
        Files.createSymbolicLink(distribution.resolve("resources/escape"), output);
        var failure = assertThrows(IOException.class, () -> deb.build(distribution, output,
                Files.createDirectory(dir.resolve("link")), tools));
        assertTrue(failure.getMessage().contains("Cannot package link or special file"));
    }
}
