package dev.goldberry.gradle.application.guest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.TimeUnit;

import org.gradle.api.GradleException;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

class PrepareLinuxGuestTest {
    private static final String TASK = "goldberryPrepareLinuxX64";
    private static final String KEY = "a".repeat(64);

    @Test
    void packagesTheRecipeAndRejectsUnexpectedWorkerOutput(@TempDir Path cache) throws IOException {
        assertNotNull(PrepareLinuxGuest.class.getResource("image.sh"));
        var entry = Files.createDirectory(cache.resolve(KEY));
        assertEquals(entry, PrepareLinuxGuest.entry(cache, entry.toString()));
        assertThrows(GradleException.class, () -> PrepareLinuxGuest.entry(cache, KEY));
        assertThrows(GradleException.class, () -> PrepareLinuxGuest.entry(cache, cache.resolve("../" + KEY).toString()));
        assertThrows(GradleException.class, () -> PrepareLinuxGuest.entry(cache, entry + "extra"));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64")
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void usesOnlySelectedInputsAndRechecksTheWorkerOnConfigurationCacheReuse(@TempDir Path root) throws IOException {
        var archive = GuestEngineTest.fixture(root, "linux-x64", "", """
                #!/bin/sh
                set -eu
                test "$1" = linux-prepare
                test "$GOLDBERRY_OFFLINE" = true
                test "$(cat "$3")" = trusted
                image="$2/%s"
                mkdir -p "$image"
                echo disk > "$image/disk.qcow2"
                echo checked >> "$2/checks"
                echo "$image"
                """.formatted(KEY));
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'prepare'");
        Files.writeString(root.resolve("build.gradle"), """
                import dev.goldberry.gradle.application.guest.model.EmulationPolicy
                import dev.goldberry.gradle.application.guest.PrepareLinuxX64
                plugins {
                    id 'application'
                    id 'dev.goldberry.application'
                }
                goldberry.execution.emulation.set(EmulationPolicy.ALLOW)
                tasks.named('goldberryPrepareLinuxX64', PrepareLinuxX64)
                """);
        var runner = GradleRunner.create().withProjectDir(root.toFile()).withPluginClasspath()
                .withTestKitDir(Files.createDirectory(root.resolve("kit")).toFile());
        var prebuilt = Files.createDirectory(root.resolve("ready"));
        var selected = root.resolve("build/goldberry/guests/linux-x64.image");
        runner.withArguments("--offline", "-Pgoldberry.linux.image=ready", TASK).build();
        assertEquals(prebuilt.toString(), Files.readString(selected));

        Files.writeString(root.resolve("trusted tools.tar"), "trusted");
        var cache = root.resolve("images");
        var failed = runner.withArguments("--offline", "--configuration-cache",
                "-Pgoldberry.linux.cache=images", "-Pgoldberry.linux.tools=trusted tools.tar",
                "-Pgoldberry.guestEngine.archive=" + archive, "-Pgoldberry.guestEngine.sha256=" + ArchiveFiles.sha256(archive),
                TASK).buildAndFail();
        assertTrue(failed.getOutput().contains("Missing cached Ubuntu image"), failed::getOutput);
        assertFalse(Files.exists(cache));
        Files.createDirectory(cache, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        Files.writeString(cache.resolve("ubuntu-26.04-minimal-cloudimg-amd64.img"), "cached");
        Files.setPosixFilePermissions(cache, PosixFilePermissions.fromString("rwx-w----"));
        var unsafe = runner.buildAndFail();
        assertTrue(unsafe.getOutput().contains("without group or other write access"), unsafe::getOutput);
        Files.setPosixFilePermissions(cache, PosixFilePermissions.fromString("rwx------"));
        runner.build();
        var reused = runner.build();
        assertTrue(reused.getOutput().contains("Reusing configuration cache"), reused::getOutput);
        assertEquals(cache.toRealPath().resolve(KEY).toString(), Files.readString(selected));
        assertEquals(2, Files.readAllLines(cache.resolve("checks")).size());
    }
}
