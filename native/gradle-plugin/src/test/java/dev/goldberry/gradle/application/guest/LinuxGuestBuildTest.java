package dev.goldberry.gradle.application.guest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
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

class LinuxGuestBuildTest {
    @Test
    void acceptsOnlyAnApplicationTaskAndRejectsRecursion() {
        assertEquals(":packageApp", GuestContext.task(":", "packageApp"));
        assertEquals(":apps:demo:check-image", GuestContext.task(":apps:demo", "check-image"));
        for (var name : List.of("", "goldberryBuildLinuxX64", "goldberryResolveGuestEngine", "--info",
                "build --scan", ":sibling:test", "../test", "run\n", "a".repeat(1024))) {
            assertThrows(GradleException.class, () -> GuestContext.task(":app", name), name);
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void requiresMatchingJobExecutableAndNonemptyReports(@TempDir Path root) throws IOException {
        var job = UUID.randomUUID();
        var task = ":app:test";
        var receipt = Files.writeString(root.resolve("report.txt"), job + " linux-x64 " + task + " passed\n");
        var exe = Files.writeString(Files.createDirectory(root.resolve("distribution")).resolve("app"), "image");
        var tests = Files.createDirectory(root.resolve("reports")).resolve("tests.txt");
        assertThrows(IOException.class, () -> LinuxGuestBuild.verify(root, job, task, Path.of("app")));
        assertTrue(exe.toFile().setExecutable(true, true));
        assertThrows(IOException.class, () -> LinuxGuestBuild.verify(root, job, task, Path.of("app")));
        Files.writeString(tests, "OK");
        LinuxGuestBuild.verify(root, job, task, Path.of("app"));
        assertThrows(IOException.class, () -> LinuxGuestBuild.verify(root, UUID.randomUUID(), task, Path.of("app")));
        assertThrows(IOException.class, () -> LinuxGuestBuild.verify(root, job, ":other:test", Path.of("app")));
        assertThrows(IOException.class, () -> LinuxGuestBuild.verify(root, job, task, Path.of("missing")));
        Files.delete(receipt);
        Files.createSymbolicLink(receipt, tests);
        assertThrows(IOException.class, () -> LinuxGuestBuild.verify(root, job, task, Path.of("app")));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64")
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void stagesFreshInputsAndNeverRunsTheApplicationTaskOnTheHost(@TempDir Path root) throws IOException {
        var archive = GuestEngineTest.fixture(root, "linux-x64", "", """
                #!/bin/sh
                set -eu
                test "$1" = linux-cloud-build
                test -d "$2"
                test "$3" = :app:packageApp
                test "$HOME" = "$PWD"
                test ! -e workspace/app/out
                test ! -e workspace/private
                grep -Fx "job=$4" workspace/goldberry-guest.properties
                test -x workspace/gradlew
                echo 'token=test-secret'
                echo 'stderr diagnostic' >&2
                mkdir -p result/distribution result/reports
                cp workspace/app/input result/distribution/demo
                chmod 700 result/distribution/demo
                echo ok > result/reports/native
                echo "$4 linux-x64 $3 passed" > result/report.txt
                """);
        var app = Files.createDirectory(root.resolve("app"));
        Files.createDirectory(root.resolve("image"));
        Files.writeString(root.resolve("private"), "unselected");
        Files.writeString(root.resolve("settings.gradle"), "include 'app'");
        Files.writeString(app.resolve("build.gradle"), """
                import dev.goldberry.gradle.application.guest.model.EmulationPolicy
                plugins {
                    id 'application'
                    id 'dev.goldberry.application'
                }
                layout.buildDirectory = file('out')
                goldberry.execution {
                    if (providers.gradleProperty('allow').isPresent()) emulation.set(EmulationPolicy.ALLOW)
                    workspaceInputs.addAll('gradlew', 'settings.gradle', 'gradle', 'app')
                    buildTask.set('packageApp')
                    executable.set('demo')
                }
                tasks.register('packageApp') { doLast { throw new GradleException('host task ran') } }
                """);
        var wrapper = Files.createDirectories(root.resolve("gradle/wrapper"));
        Files.writeString(wrapper.resolve("gradle-wrapper.properties"),
                "distributionUrl=https://services.gradle.org/distributions/gradle-9.9.3-bin.zip\n"
                        + "distributionSha256Sum=" + "a".repeat(64));
        Files.writeString(wrapper.resolve("gradle-wrapper.jar"), "jar");
        assertTrue(Files.writeString(root.resolve("gradlew"), "wrapper").toFile().setExecutable(true, true));
        var firstScript = "#!/bin/sh\necho first\n";
        var secondScript = "#!/bin/sh\necho second\n";
        var input = Files.writeString(app.resolve("input"), firstScript);
        var runner = GradleRunner.create().withProjectDir(root.toFile()).withPluginClasspath()
                .withTestKitDir(Files.createDirectory(root.resolve("kit")).toFile());
        var target = ":app:goldberryBuildLinuxX64";
        var doctor = runner.withArguments("--offline", ":app:goldberryDoctor").build();
        assertTrue(doctor.getOutput().contains("gradlew :app:packageApp"), doctor::getOutput);
        assertTrue(doctor.getOutput().contains("uses TCG"), doctor::getOutput);
        var blocked = runner.withArguments("--offline", target).buildAndFail();
        assertTrue(blocked.getOutput().contains("emulation"), blocked::getOutput);
        var recursive = runner.withArguments("--offline", "-Pgoldberry.guest=true", target).buildAndFail();
        assertTrue(recursive.getOutput().contains("guest context"), recursive::getOutput);
        runner.withArguments("--offline", "--configuration-cache", "-Pallow", "-Pgoldberry.linux.image=image",
                "-Pgoldberry.guestEngine.archive=" + archive, "-Pgoldberry.guestEngine.sha256=" + ArchiveFiles.sha256(archive),
                target).build();
        Files.writeString(input, secondScript);
        var second = runner.build();
        assertTrue(second.getOutput().contains("Reusing configuration cache"), second::getOutput);
        try (var directories = Files.list(app.resolve("out/goldberry/guests/linux-x64"))) {
            var jobs = directories.toList();
            assertEquals(2, jobs.size());
            for (var directory : jobs) {
                assertFalse(Files.exists(directory.resolve("workspace")));
                assertTrue(Files.readString(directory.resolve("linux-elf.txt")).contains("demo script"));
                var log = Files.readString(directory.resolve("gradle.log"));
                assertTrue(log.contains("stderr diagnostic") && log.contains("[redacted]"));
                assertFalse(log.contains("test-secret"));
                LinuxGuestBuild.verify(directory.resolve("result"), UUID.fromString(directory.getFileName().toString()),
                        ":app:packageApp", Path.of("demo"));
            }
            var relative = "result/distribution/demo";
            assertTrue(List.of(Files.readString(jobs.get(0).resolve(relative)),
                    Files.readString(jobs.get(1).resolve(relative))).containsAll(List.of(firstScript, secondScript)));
        }
        Files.writeString(input, "not a Linux executable");
        var bad = runner.buildAndFail();
        assertTrue(bad.getOutput().contains("Invalid Linux launcher format: demo"), bad::getOutput);
    }
}
