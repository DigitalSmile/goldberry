package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.HostTarget;
import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Runs the shared fixture against a local set of classifier files without a native compiler.
class CrossFixtureTest {
    @Test
    @Timeout(value = 2, unit = TimeUnit.MINUTES)
    void batchAndIndividualBuildsFingerprintOnlyTheirOwnInputs(@TempDir Path root) throws IOException {
        var project = Files.createDirectories(root.resolve("native/cross/Example with spaces"));
        var jars = Files.createDirectories(root.resolve("native/gradle-plugin/build/libs"));
        Files.copy(Path.of(System.getProperty("goldberry.consumer.pluginJar")),
                jars.resolve("gradle-plugin-test-SNAPSHOT.jar"));
        Files.copy(Path.of(System.getProperty("goldberry.consumer.wrapperRoot"), "native/cross/fixture.gradle"),
                project.resolveSibling("fixture.gradle"));
        Files.writeString(root.resolve("gradle.properties"), "goldberryVersion=test\n");
        Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'example'\n");
        Files.writeString(project.resolve("build.gradle"), """
                apply from: '../fixture.gradle'
                ['implementation', 'goldberryWeaver', 'goldberryHostNatives', 'goldberryDistributionNatives'].each {
                    configurations.getByName(it).dependencies.clear()
                }
                dependencies {
                    implementation files('java.jar')
                    goldberryWeaver files('weaver.jar')
                    fixtureTargets.each { target ->
                        def natives = files("goldberry-natives-1-${target}.jar",
                                            "goldberry-html-1-natives-${target}.jar")
                        goldberryDistributionNatives natives
                        if (target == fixtureHost) goldberryHostNatives natives
                    }
                }
                """);
        var host = HostTarget.platform(System.getProperty("os.name"), System.getProperty("os.arch"));
        var other = host.equals("linux-x64") ? "windows-x64" : "linux-x64";
        var shared = List.of(writeInput(project, "java.jar"), writeInput(project, "weaver.jar"));
        var targets = List.of(host, other);
        for (var target : targets) {
            var rows = new ArrayList<>(shared);
            rows.add(writeInput(project, "goldberry-natives-1-" + target + ".jar"));
            rows.add(writeInput(project, "goldberry-html-1-natives-" + target + ".jar"));
            Files.writeString(root.resolve(target), String.join("\n", rows.stream().sorted().toList()) + "\n");
        }

        var runner = GradleRunner.create().withProjectDir(project.toFile());
        var single = project.resolve("build/e2e-inputs.sha256");
        var manifests = project.resolve("build/e2e-inputs");
        run(runner, other);
        assertArrayEquals(Files.readAllBytes(root.resolve(other)), Files.readAllBytes(single));
        run(runner, host + "," + other);
        var replay = run(runner, host + "," + other);
        assertTrue(replay.contains("Reusing configuration cache"), replay);
        assertFalse(Files.exists(single));
        for (var target : targets) {
            assertEquals(Files.readString(root.resolve(target)), Files.readString(manifests.resolve(target + ".sha256")));
        }
        run(runner, host);
        assertFalse(Files.exists(manifests.resolve(other + ".sha256")));
        assertArrayEquals(Files.readAllBytes(root.resolve(host)), Files.readAllBytes(single));
    }

    private static String writeInput(Path directory, String name) throws IOException {
        return ArchiveFiles.sha256(Files.writeString(directory.resolve(name), name)) + "  " + name;
    }

    private static String run(GradleRunner runner, String targets) {
        return runner.withArguments("--offline", "--configuration-cache", "e2eInputs",
                "-Pgoldberry.targets=" + targets).build().getOutput();
    }
}
