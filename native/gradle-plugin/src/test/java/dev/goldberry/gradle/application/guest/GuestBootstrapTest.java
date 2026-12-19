package dev.goldberry.gradle.application.guest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.GoldberryPluginVersion;
import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Exercises the published JAR boundary, including resolution in a second Gradle home.
@EnabledOnOs(OS.LINUX)
@EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64")
class GuestBootstrapTest {
    @Test
    @Timeout(value = 4, unit = TimeUnit.MINUTES)
    void oneTaskSendsThePluginAndStandardSourcesWithoutPrivateHostSettings(@TempDir Path root) throws IOException {
        var jar = new File(System.getProperty("goldberry.testPluginJar"));
        var version = GoldberryPluginVersion.current();
        Files.writeString(root.resolve("settings.gradle"), """
                pluginManagement {
                    plugins { id 'dev.goldberry.application' version providers.gradleProperty('goldberry.version').get() }
                }
                rootProject.name = 'hello'
                """);
        Files.writeString(root.resolve("gradle.properties"), "goldberry.version=" + version
                + "\ngoldberry.pluginBuild=/host-only\nprivateToken=local-only\n");
        Files.writeString(root.resolve("build.gradle"), """
                import dev.goldberry.gradle.application.guest.model.EmulationPolicy
                plugins { id 'application'; id 'dev.goldberry.application' }
                repositories { maven { url = uri('host-repo'); metadataSources { mavenPom(); artifact() } } }
                goldberry.execution {
                    emulation.set(EmulationPolicy.ALLOW)
                    smokeArgs.add('--smoke')
                }
                tasks.register('resolved') {
                    doLast { assert configurations.goldberryHostNatives.singleFile.text == 'native' }
                }
                """);
        Files.createDirectories(root.resolve("src/main/resources"));
        Files.writeString(root.resolve("src/main/resources/demo.css"), "counter");
        Files.writeString(root.resolve("unrelated"), "excluded");
        var wrapper = Files.createDirectories(root.resolve("gradle/wrapper"));
        Files.writeString(wrapper.resolve("gradle-wrapper.properties"),
                "distributionUrl=https://example.org/gradle-9.9.3-bin.zip\ndistributionSha256Sum=" + "a".repeat(64));
        Files.writeString(wrapper.resolve("gradle-wrapper.jar"), "jar");
        assertTrue(Files.writeString(root.resolve("gradlew"), "wrapper").toFile().setExecutable(true, true));
        var local = Files.createDirectories(root.resolve("host-repo/dev/goldberry"));
        for (var module : List.of("goldberry-natives", "goldberry-weaver", "goldberry-bom")) {
            var folder = Files.createDirectories(local.resolve(module).resolve(version));
            var base = module + "-" + version;
            if (module.equals("goldberry-bom")) {
                Files.writeString(folder.resolve(base + ".pom"), """
                        <project><modelVersion>4.0.0</modelVersion><groupId>dev.goldberry</groupId>
                        <artifactId>goldberry-bom</artifactId><version>%s</version><packaging>pom</packaging></project>
                        """.formatted(version));
            } else {
                Files.writeString(folder.resolve(base + (module.endsWith("natives") ? "-linux-x64.jar" : ".jar")), "native");
            }
        }
        var archive = GuestEngineTest.fixture(root, "linux-x64", "", """
                #!/bin/sh
                set -eu
                test "$3" = :goldberryPackageGuest
                test -f workspace/src/main/resources/demo.css
                test ! -e workspace/unrelated
                test ! -e workspace/host-repo
                cp -R workspace staged
                mkdir -p result/distribution/bin result/reports
                printf '%s\\n' '#!/bin/sh' 'exit 0' > result/distribution/bin/hello
                chmod 700 result/distribution/bin/hello
                echo smoke > result/reports/build.txt
                echo "$4 linux-x64 $3 passed" > result/report.txt
                """);
        Files.createDirectory(root.resolve("prepared"));
        var runner = GradleRunner.create().withProjectDir(root.toFile()).withPluginClasspath(List.of(jar))
                .withArguments("--offline", "--configuration-cache", "-Pgoldberry.linux.image=prepared",
                        "-Pgoldberry.guestEngine.archive=" + archive, "-Pgoldberry.guestEngine.sha256=" + ArchiveFiles.sha256(archive),
                        "goldberryBuildLinuxX64");
        var build = runner.build();
        assertEquals(List.of(":goldberryPrepareLinuxX64", ":goldberryBuildLinuxX64"),
                build.getTasks().stream().map(task -> task.getPath()).toList());
        Path staged;
        try (var jobs = Files.list(root.resolve("build/goldberry/guests/linux-x64"))) {
            staged = jobs.findFirst().orElseThrow().resolve("staged");
        }
        var properties = Files.readString(staged.resolve("gradle.properties"));
        assertFalse(properties.contains("local-only") || properties.contains("/host-only"));
        assertTrue(properties.contains("goldberry.guestNative=false"));
        assertTrue(Files.readString(staged.resolve(GuestContext.FILE)).contains("executable=bin/hello"));
        assertTrue(Files.readString(staged.resolve(GuestContext.FILE)).contains("smoke.0=--smoke"));
        GradleRunner.create().withProjectDir(staged.toFile()).withTestKitDir(root.resolve("other-home").toFile())
                .withArguments("--offline", "--init-script", "goldberry-guest.init.gradle", "resolved").build();
        var reused = runner.build();
        assertTrue(reused.getOutput().contains("Reusing configuration cache"), reused::getOutput);
    }
}
