package dev.goldberry.gradle.application.packaging;

import static org.gradle.testkit.runner.TaskOutcome.SUCCESS;
import static org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@EnabledOnOs(OS.LINUX)
@EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64")
@Timeout(value = 3, unit = TimeUnit.MINUTES)
class NativeDistributionTest {
    @TempDir
    Path project;

    @ParameterizedTest
    @ValueSource(strings = {"gradle", "gradle.kts"})
    void stagesOnlyTheRunnableFilesAndRefreshesExternalAssetsWithoutRelinking(String script) throws IOException {
        application(script);
        var distribution = project.resolve("build/native/nativeDistribution/linux-x64");
        var runner = runner("nativeDistribution");
        var first = runner.build();
        assertEquals(SUCCESS, first.task(":nativeDistribution").getOutcome());
        assertTrue(Files.isExecutable(distribution.resolve("counter")));
        assertEquals("library", Files.readString(distribution.resolve("goldberry-libs/core/libgoldberry.so")));
        assertEquals("notice", Files.readString(distribution.resolve("goldberry-libs/notices/NOTICE")));
        assertFalse(Files.exists(distribution.resolve("build.log")));
        var css = distribution.resolve("resources/themes/main.css");
        assertEquals("initial", Files.readString(css));

        wovenJar("replacement");
        var refreshed = runner.build();
        assertTrue(refreshed.getOutput().contains("Reusing configuration cache"), refreshed::getOutput);
        assertEquals(UP_TO_DATE, refreshed.task(":nativeCompile").getOutcome());
        assertEquals(SUCCESS, refreshed.task(":nativeDistribution").getOutcome());
        assertEquals("replacement", Files.readString(css));

        runner("nativeDistribution", "-Pplacement=embedded").build();
        assertFalse(Files.exists(css));
        assertTrue(Files.isExecutable(distribution.resolve("counter")));
    }

    @Test
    void refusesAnIdentifierOutsideThePackageDirectory() throws IOException {
        application("gradle");
        var failure = runner("nativePackage", "-PpackageId=../escape").buildAndFail();
        assertTrue(failure.getOutput().contains("packaging.identifier"), failure::getOutput);
        assertFalse(Files.exists(project.resolve("build/native/nativePackage/escape.deb")));
    }

    @Test
    void refusesUnsupportedFormatsBeforeInvokingNativeImage() throws IOException {
        application("gradle");
        var failure = runner("nativePackage", "-Pformat=rpm").buildAndFail();
        assertTrue(failure.getOutput().contains("packaging.linux.formats"), failure::getOutput);
        assertFalse(Files.exists(project.resolve("build/native/nativeCompile/counter")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"nativePackageMsi", "nativePackageDmg"})
    void rejectsForeignInstallersBeforeCompilation(String task) throws IOException {
        application("gradle");
        var failure = runner(task).buildAndFail();
        assertTrue(failure.getOutput().contains(task + " requires"), failure::getOutput);
        assertFalse(Files.exists(project.resolve("build/native/nativeCompile/counter")));
    }

    @Test
    void refusesToLeaveAnUnsignedPackageWhenSigningWasRequested() throws IOException {
        assumeTrue(Files.isExecutable(Path.of("/usr/bin/dpkg-deb")) && Files.isExecutable(Path.of("/usr/bin/dpkg-shlibdeps")));
        application("gradle");
        var file = project.resolve("build/native/nativePackage/linux-x64/org.example.counter.deb");
        runner("nativePackage").build();
        assertTrue(Files.exists(file));
        var failure = runner("nativePackage", "-Psign=true").buildAndFail();
        assertTrue(failure.getOutput().contains("packaging.linux.signingKey"), failure::getOutput);
        assertFalse(Files.exists(file));
    }

    @Test
    void collectsTheVerifiedHostPackageAndRejectsChangedBytes() throws IOException {
        assumeTrue(Files.isExecutable(Path.of("/usr/bin/dpkg-deb")) && Files.isExecutable(Path.of("/usr/bin/dpkg-shlibdeps")));
        application("gradle.kts");
        var built = runner("goldberryPackageTargets", "-Pgoldberry.targets=linux-x64").build();
        assertEquals(SUCCESS, built.task(":nativePackageDeb").getOutcome());
        assertEquals(SUCCESS, built.task(":nativeVerify").getOutcome());
        var collected = project.resolve("build/goldberry/packages/linux-x64");
        assertTrue(Files.isRegularFile(collected.resolve("manifest.json")));
        assertTrue(Files.isExecutable(collected.resolve("distribution/counter")));
        assertEquals("initial", Files.readString(collected.resolve("distribution/resources/themes/main.css")));
        var deb = project.resolve("build/native/nativePackage/linux-x64/org.example.counter.deb");
        assertEquals(-1, Files.mismatch(deb, collected.resolve("package/org.example.counter.deb")));
        assertTrue(Files.isRegularFile(collected.resolve("package/org.example.counter.deb.sha256")));

        Files.writeString(deb, "changed");
        var failure = runner("nativeVerify", "-x", "nativePackageDeb").buildAndFail();
        assertTrue(failure.getOutput().contains("SHA-256"), failure::getOutput);
    }

    private GradleRunner runner(String... arguments) {
        var options = new ArrayList<>(List.of("--offline", "--no-build-cache", "--configuration-cache",
                "-x", "goldberryNativeApplicationJar", "-x", "goldberryResolveHostLibraries"));
        options.addAll(List.of(arguments));
        return GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath().withArguments(options);
    }

    private void application(String script) throws IOException {
        var kotlin = script.endsWith(".kts");
        Files.writeString(project.resolve("settings." + script), "rootProject.name = \"counter\"");
        Files.writeString(project.resolve("build." + script), """
                import dev.goldberry.gradle.weave.NativeApplicationJar
                plugins {
                    id("application")
                    id("dev.goldberry.application")
                }
                configurations.getByName("implementation").dependencies.clear()
                tasks.named("goldberryNativeApplicationJar", NativeApplicationJar%s) {
                    wovenJar.set(layout.projectDirectory.file("woven.jar"))
                }
                application {
                    mainModule.set("demo")
                    mainClass.set("demo.Main")
                }
                goldberry {
                    graalvmHome.set(layout.projectDirectory.dir("tools"))
                    nativeLinkage = "dynamic"
                    resources { mode = providers.gradleProperty("placement").getOrElse("external") }
                    packaging {
                        name = "Counter"
                        identifier = providers.gradleProperty("packageId").getOrElse("org.example.counter")
                        version = "1.2.0"
                        vendor = "Example Software"
                        windows {
                            signing = false
                            timestampUrl = "https://example.invalid/timestamp"
                        }
                        macos {
                            notarization = false
                            cameraUsageDescription = "Add a profile photo"
                            microphoneUsageDescription = "Record a voice message"
                        }
                        linux {
                            formats = %s
                            signing = providers.gradleProperty("sign").getOrElse("false") == "true"
                        }
                    }
                }
                """.formatted(kotlin ? "::class.java" : "",
                        kotlin ? "listOf(\"deb\")" : "[providers.gradleProperty('format').getOrElse('deb')]"));
        var libraries = project.resolve("build/goldberry/host-libraries/linux-x64/dynamic");
        Files.writeString(Files.createDirectories(libraries.resolve("core")).resolve("libgoldberry.so"), "library");
        Files.writeString(Files.createDirectories(libraries.resolve("notices")).resolve("NOTICE"), "notice");
        Files.writeString(libraries.resolve("manifest.properties"), "target=linux-x64\nlinkage=dynamic\n");
        var compiler = Files.createDirectories(project.resolve("tools/bin")).resolve("native-image");
        Files.writeString(project.resolve("tools/release"), "JAVA_VERSION=\"25\"\n");
        Files.writeString(compiler, """
                #!/bin/sh
                set -eu
                while [ "$1" != "-o" ]; do shift; done
                cp /usr/bin/true "$2"
                echo diagnostics > "${2%/*}/build.log"
                """);
        assertTrue(compiler.toFile().setExecutable(true));
        wovenJar("initial");
    }

    private void wovenJar(String style) throws IOException {
        try (var jar = new JarOutputStream(Files.newOutputStream(project.resolve("woven.jar")))) {
            jar.putNextEntry(new JarEntry("themes/main.css"));
            jar.write(style.getBytes(StandardCharsets.UTF_8));
        }
    }
}
