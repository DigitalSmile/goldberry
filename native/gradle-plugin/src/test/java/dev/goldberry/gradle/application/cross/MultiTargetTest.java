package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@Timeout(value = 2, unit = TimeUnit.MINUTES)
class MultiTargetTest {
    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = {"amd64", "x86_64"})
    void sharesPreparationAndSchedulesOnlyTheSelectedTargets(@TempDir Path root) throws IOException {
        verifyTasks(root, "macos-aarch64", "linux-aarch64", List.of("LinuxAarch64", "MacosAarch64"));
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = {"arm64", "aarch64"})
    void sharesPreparationAcrossMacAndWindowsOnLinuxArm(@TempDir Path root) throws IOException {
        verifyTasks(root, "windows-x64", "macos-aarch64", List.of("MacosAarch64", "WindowsX64"));
    }

    @Test
    @EnabledOnOs(value = OS.MAC, architectures = {"arm64", "aarch64"})
    void sharesPreparationAcrossLinuxAndWindowsOnAppleSilicon(@TempDir Path root) throws IOException {
        verifyTasks(root, "windows-x64", "linux-aarch64", List.of("LinuxAarch64", "WindowsX64"));
    }

    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void sharesPreparationAcrossUnixTargetsOnWindows(@TempDir Path root) throws IOException {
        verifyTasks(root, "macos-aarch64", "linux-aarch64", List.of("LinuxAarch64", "MacosAarch64"));
    }

    private static void verifyTasks(Path root, String target, String second, List<String> configured) throws IOException {
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'counter'");
        Files.writeString(root.resolve("build.gradle"), """
                plugins { id 'application'; id 'dev.goldberry.application' }
                ["implementation", "goldberryWeaver", "goldberryHostNatives", "goldberryDistributionNatives"].each {
                    configurations.getByName(it).dependencies.clear()
                }
                tasks.named("goldberryCrossCompile").get()
                goldberry { targets = ["%1$s", "%2$s", "%1$s"] }
                """.formatted(target, second));
        var runner = GradleRunner.create().withProjectDir(root.toFile()).withPluginClasspath()
                .withArguments("--offline", "--configuration-cache", "--dry-run", "goldberryCrossCompile");
        assertTargets(runner.build().getOutput(), configured);
        var replay = runner.build().getOutput();
        assertTrue(replay.contains("Reusing configuration cache"), replay);
        assertTargets(replay, configured);

        var windows = OS.current() == OS.WINDOWS;
        var other = windows ? "macos-aarch64" : "windows-x64";
        var overridden = runner.withArguments("--offline", "--configuration-cache", "--dry-run",
                "goldberryCrossCompile", "-Pgoldberry.targets=" + other + ",linux-x64," + other).build();
        assertTargets(overridden.getOutput(), List.of("LinuxX64", windows ? "MacosAarch64" : "WindowsX64"));
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = {"amd64", "x86_64"})
    void failedImageCheckDoesNotRemoveAnotherTargetsDistribution(@TempDir Path root) throws IOException {
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'counter'");
        Files.writeString(root.resolve("build.gradle"), """
                plugins { id 'application'; id 'dev.goldberry.application' }
                goldberry.targets = ['macos-aarch64', 'windows-x64']
                // Supply the compiler outputs directly to exercise the real distribution tasks.
                tasks.named('goldberryCrossCompileWindowsX64') { executable = file('counter.exe') }
                tasks.named('goldberryCrossCompileMacosAarch64') { executable = file('bad-object') }
                """);
        var pe = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN);
        pe.putShort(0, (short) 0x5a4d).putInt(60, 64).putInt(64, 0x4550).putShort(68, (short) 0x8664)
                .putShort(88, (short) 0x20b);
        Files.write(root.resolve("counter.exe"), pe.array());
        Files.writeString(root.resolve("bad-object"), "unlinked");
        var cross = root.resolve("build/goldberry/cross");
        for (var target : List.of("macos-aarch64", "windows-x64")) {
            var dir = Files.createDirectories(cross.resolve(target));
            Files.writeString(dir.resolve("manifest.json"), ToolchainsTest.manifest(target));
            Files.writeString(dir.resolve("inputs.json"), """
                    {"host":"linux-x64","target":"%s","release":"graal-25.6.5.1","catalogSha256":"pin","abiSha256":"abi"}
                    """.formatted(target));
        }
        var result = GradleRunner.create().withProjectDir(root.toFile()).withPluginClasspath()
                .withArguments("--offline", "--continue", "-x", "goldberryCrossPrepare", "goldberryCrossCompile")
                .buildAndFail();
        assertTrue(result.getOutput().contains("Expected a macos-aarch64 executable"), result::getOutput);
        assertEquals(TaskOutcome.SUCCESS, result.task(":goldberryCrossCompileWindowsX64").getOutcome());
        assertFalse(Files.exists(cross.resolve("macos-aarch64/result.json")));
        var windows = cross.resolve("windows-x64");
        assertArrayEquals(pe.array(), Files.readAllBytes(windows.resolve("distribution/counter.exe")));
        var report = Toolchain.json(Files.readAllBytes(windows.resolve("result.json")));
        assertEquals("windows-x64", report.get("target"));
        assertEquals(Catalog.digest(pe.array()), report.get("executableSha256"));
    }

    private static void assertTargets(String output, List<String> expected) {
        var tasks = output.lines().filter(line -> line.endsWith(" SKIPPED"))
                .map(line -> line.substring(0, line.indexOf(' '))).toList();
        for (var shared : List.of(":goldberryCrossPrepare", ":goldberryNativeApplicationJar", ":goldberryCrossCompile")) {
            assertEquals(1, tasks.stream().filter(shared::equals).count(), output);
        }
        for (var prefix : List.of(":goldberryCrossResourceMetadata", ":goldberryCrossNativeImage", ":goldberryCrossCompile")) {
            var targets = tasks.stream().filter(name -> name.startsWith(prefix) && !name.equals(prefix))
                    .map(name -> name.substring(prefix.length())).sorted().toList();
            assertEquals(expected, targets, output);
        }
    }
}
