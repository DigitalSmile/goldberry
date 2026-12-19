package dev.goldberry.gradle.application.guest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPOutputStream;

import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.archive.TestTar;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

class GuestEngineTest {
    private static final String TASK = "goldberryResolveGuestEngine";
    private static final String LOCAL = "-Pgoldberry.guestEngine.archive=engine.tar.gz";
    private static final String PIN = "-Pgoldberry.guestEngine.sha256=";
    private static final String ZERO = "0".repeat(64);
    private static final String LAUNCHER = "GoldberryProbe/bin/GoldberryProbe";

    @Test
    void selectsHostReleaseAndRequiresAnIndependentPin(@TempDir Path root) throws IOException {
        var arm = GuestEngine.select("linux-aarch64", root, ZERO);
        assertEquals("https://github.com/DigitalSmile/goldberry/releases/download/guest-engine-" + arm.version()
                + "/goldberry-engine-linux-arm64.tar.gz", arm.release().toString());
        assertEquals("macos-arm64", GuestEngine.select("macos-aarch64", root, ZERO).host());
        assertThrows(IOException.class, () -> GuestEngine.select("windows-x64", root, ZERO));
        assertThrows(IOException.class, () -> GuestEngine.select("linux-x64", root, null));
        assertThrows(IOException.class, () -> GuestEngine.select("linux-x64", root, "../bad"));
        assertThrows(IOException.class, () -> GuestEngine.select("linux-x64", null, ZERO));
        var absent = assertThrows(IOException.class, () -> arm.install(root, null, true));
        assertTrue(absent.getMessage().contains("--offline"));
    }

    @ParameterizedTest
    @DisabledOnOs(OS.WINDOWS)
    @ValueSource(strings = {"version", "abi", "host", "launcher", "missing", "escape", "duplicate", "link", "checksum"})
    void invalidPackageCannotPublishAnInstallation(String fault, @TempDir Path root) throws IOException {
        var file = fixture(root, "linux-x64", fault);
        var pin = fault.equals("checksum") ? ZERO : ArchiveFiles.sha256(file);
        var engine = GuestEngine.select("linux-x64", file, pin);
        assertThrows(IOException.class, () -> engine.install(root, file, true));
        try (var files = Files.list(root.resolve(engine.version()).resolve(engine.host()))) {
            assertTrue(files.allMatch(path -> path.getFileName().toString().endsWith(".lock")));
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void reuseRejectsTamperingEvenWhenTheInstalledLauncherIsUnchanged(@TempDir Path root) throws IOException {
        var file = fixture(root, "linux-x64", "");
        var engine = GuestEngine.select("linux-x64", file, ArchiveFiles.sha256(file));
        var launcher = engine.install(root, file, true);
        var library = launcher.getParent().resolveSibling("lib/app/libqemu-img.so");
        Files.setPosixFilePermissions(library, PosixFilePermissions.fromString("rwx------"));
        assertThrows(IOException.class, () -> engine.install(root, null, true));
        Files.setPosixFilePermissions(library, PosixFilePermissions.fromString("rw-------"));
        Files.writeString(library, "changed");
        assertThrows(IOException.class, () -> engine.install(root, null, true));
        Files.delete(library);
        Files.createSymbolicLink(library, launcher);
        assertThrows(IOException.class, () -> engine.install(root, null, true));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void resolvesOnlyWhenRequestedAndRechecksTheCacheOffline(@TempDir Path root) throws IOException {
        var host = System.getProperty("os.arch").equals("aarch64") ? "linux-arm64" : "linux-x64";
        var file = fixture(root, host, "");
        var digest = ArchiveFiles.sha256(file);
        var home = Files.createDirectory(root.resolve("test-kit"));
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'probe'");
        Files.writeString(root.resolve("build.gradle"), """
                plugins {
                    id 'application'
                    id 'dev.goldberry.application'
                }
                """);
        var runner = GradleRunner.create().withProjectDir(root.toFile()).withTestKitDir(home.toFile())
                .withPluginClasspath();
        runner.withArguments("--offline", LOCAL, "goldberryDoctor").build();
        var cache = home.resolve("caches/goldberry/guest-engines");
        assertFalse(Files.exists(cache));
        var failed = runner.withArguments("--offline", LOCAL, PIN + ZERO, TASK).buildAndFail();
        assertTrue(failed.getOutput().contains("SHA-256 mismatch"), failed::getOutput);
        runner.withArguments("--offline", "--configuration-cache", LOCAL, PIN + digest, TASK).build();
        var engine = GuestEngine.select(GuestTarget.parse(host).classifier(), file, digest);
        var installed = cache.resolve(engine.version()).resolve(host).resolve(digest);
        assertTrue(Files.isExecutable(installed.resolve(LAUNCHER)));
        Files.delete(file);
        var second = runner.build();
        assertTrue(second.getOutput().contains("Reusing configuration cache"), second::getOutput);
        Files.writeString(installed.resolve(GuestEngineArchive.SNAPSHOT), "corrupt");
        var corrupt = runner.buildAndFail();
        assertTrue(corrupt.getOutput().contains("SHA-256 mismatch"), corrupt::getOutput);
    }

    private static Path fixture(Path root, String host, String fault) throws IOException {
        return fixture(root, host, fault, "launcher");
    }

    static Path fixture(Path root, String host, String fault, String launcher) throws IOException {
        var file = root.resolve("engine.tar.gz");
        var engine = GuestEngine.select(GuestTarget.parse(host).classifier(), file, ZERO);
        var metadata = "version=" + engine.version() + "\nabi=" + engine.abi() + "\nhost=" + host
                + "\nlauncher=" + LAUNCHER + "\n";
        try (var out = new GZIPOutputStream(Files.newOutputStream(file))) {
            var properties = metadata.replace(fault + "=", fault + "=wrong");
            member(out, "engine.properties", '0', fault.isEmpty() ? metadata : properties);
            member(out, "GoldberryProbe/", '5', "");
            member(out, LAUNCHER, '0', launcher);
            member(out, "GoldberryProbe/lib/runtime/lib/modules", '0', "runtime");
            member(out, "licenses/" + "a".repeat(96) + "/text", '0', "notice");
            for (var tool : List.of("qemu-img", "qemu-system-x86_64", "qemu-system-aarch64")) {
                if (!fault.equals("missing") || !tool.equals("qemu-img")) {
                    member(out, "GoldberryProbe/lib/app/lib" + tool + ".so", '0', "library");
                }
            }
            switch (fault) {
                case "link" -> member(out, "link", '2', "");
                case "duplicate" -> member(out, LAUNCHER, '0', "other");
                case "escape" -> member(out, "../escape", '0', "other");
                default -> { }
            }
            out.write(new byte[1024]);
        }
        return file;
    }

    private static void member(GZIPOutputStream out, String path, char type, String contents) throws IOException {
        var data = TestTar.archive(path, path.equals(LAUNCHER) ? 0755 : 0644, type, contents.getBytes(StandardCharsets.UTF_8));
        out.write(data, 0, data.length - 1024);
    }
}
