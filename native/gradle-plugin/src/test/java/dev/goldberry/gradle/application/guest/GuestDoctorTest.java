package dev.goldberry.gradle.application.guest;

import static org.gradle.testkit.runner.TaskOutcome.SUCCESS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.gradle.api.GradleException;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.gradle.application.guest.library.NativeSource;
import dev.goldberry.gradle.application.guest.library.NativeVariant;

@Timeout(value = 3, unit = TimeUnit.MINUTES)
class GuestDoctorTest {
    private static final String DOCTOR = ":app:goldberryDoctor";

    @Test
    void checksOnlyNonemptyVmFilesInTheSpecifiedDirectory(@TempDir Path root) throws IOException {
        var image = Files.createDirectory(root.resolve("private image"));
        Files.createFile(image.resolve("disk.img"));
        Files.createDirectory(image.resolve("machine-identifier.bin"));
        Files.writeString(image.resolve("config.cpio"), "bundle");
        assertEquals(List.of("disk.img", "aux.img.trimmed", "machine-identifier.bin"),
                MacosImage.missing(root, image.toString()));
        var all = List.of("disk.img", "aux.img.trimmed", "config.cpio", "machine-identifier.bin");
        Files.writeString(root.resolve("disk.img"), "local");
        assertEquals(all, MacosImage.missing(root, "  "));
        assertEquals(all, MacosImage.missing(root, "invalid\0path"));
        assertEquals(all, MacosImage.missing(root, "absent"));
        assertFalse(Files.exists(root.resolve("absent")));
    }

    @Test
    void warnsOnlyForSelectedMacosGuestsWithoutPrebuiltFiles(@TempDir Path root) throws IOException {
        var app = workspace(root);
        Files.writeString(app.resolve("build.gradle"), """
                plugins {
                    id 'application'
                    id 'dev.goldberry.application'
                }
                goldberry { targets { linuxX64(); macosArm64() } }
                """);
        var runner = runner(root);
        var linux = runner.withArguments("--offline", DOCTOR, "--targets=linux-x64").build();
        assertFalse(linux.getOutput().contains("prebuilt macOS VM"));
        var mac = "--targets=macos-arm64";
        var absent = runner.withArguments("--offline", "--configuration-cache", DOCTOR, mac).build().getOutput();
        assertTrue(absent.contains("No prebuilt macOS VM"), () -> absent);
        assertTrue(absent.contains("-Pgoldberry.macos.image=<dir>"));
        assertTrue(absent.contains("eligible Mac running macOS"));
        assertTrue(absent.contains("including for testing"));
        assertTrue(absent.contains("several GB"));
        assertTrue(absent.contains("personalization"));
        assertTrue(absent.contains("downloads nothing and creates no VM"));

        var image = Files.createDirectory(root.resolve("private image"));
        Files.writeString(image.resolve("disk.img"), "local");
        Files.writeString(image.resolve("machine-identifier.bin"), "local");
        // Windows reserves AUX even when the name has extensions.
        if (!OS.WINDOWS.isCurrentOs()) {
            Files.writeString(image.resolve("aux.img.trimmed"), "local");
        }
        runner.withArguments("--offline", "--configuration-cache", "-Pgoldberry.macos.image=private image", DOCTOR, mac);
        var incomplete = runner.build().getOutput();
        assertTrue(incomplete.contains("Incomplete prebuilt macOS VM"));
        assertTrue(incomplete.contains("config.cpio"), () -> incomplete);
        assertTrue(incomplete.contains("including for testing"));
        assertFalse(Files.exists(image.resolve("config.cpio")));
        Files.writeString(image.resolve("config.cpio"), "bundle");
        var updated = runner.build().getOutput();
        assertTrue(updated.contains("Reusing configuration cache"), () -> updated);
        assertFalse(updated.contains("config.cpio"));
        if (OS.WINDOWS.isCurrentOs()) {
            assertTrue(updated.contains("Incomplete prebuilt macOS VM"));
            assertTrue(updated.contains("aux.img.trimmed"));
        } else {
            assertTrue(updated.contains("Prebuilt macOS VM files found."));
            assertFalse(updated.contains("personalization"));
        }
        assertTrue(updated.contains("Planning only."));
        assertFalse(updated.contains("private image"));
        assertEquals("local", Files.readString(image.resolve("disk.img")));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void acceptsLocalAliasesButRejectsLinksOutOfTheDeclaredRoot(@TempDir Path root) throws IOException {
        var project = Files.createDirectory(root.resolve("app"));
        var libraries = Files.createDirectory(project.resolve("native"));
        Files.createFile(libraries.resolve("libcodec.so.1"));
        Files.createSymbolicLink(libraries.resolve("libcodec.so"), Path.of("libcodec.so.1"));
        var local = new NativeSource.Local("native");
        assertEquals("local native", GuestDoctor.source(new NativeVariant(local, "libcodec.so"), project));
        Files.createFile(project.resolve("outside.so"));
        Files.createSymbolicLink(libraries.resolve("escape.so"), Path.of("../outside.so"));
        assertThrows(GradleException.class,
                () -> GuestDoctor.source(new NativeVariant(local, "escape.so"), project));
        Files.createSymbolicLink(project.resolve("external"), Path.of(".."));
        var external = new NativeVariant(new NativeSource.Local("external"), "app/outside.so");
        assertThrows(GradleException.class, () -> GuestDoctor.source(external, project));
    }

    @ParameterizedTest
    @ValueSource(strings = {"gradle", "gradle.kts"})
    void selectsDependenciesBeforeExecutionAndNeverRunsProducersOnTheHost(String script, @TempDir Path root)
            throws IOException {
        var app = workspace(root);
        Files.writeString(app.resolve("build." + script), """
                import dev.goldberry.gradle.application.guest.model.EmulationPolicy

                plugins {
                    id("dev.goldberry.application")
                    id("application")
                }

                goldberry {
                    targets.set(%s)
                    targets {
                        linuxX64()
                        linuxArm64()
                        windowsX64()
                        named("linux-arm64") {
                            execution { emulation.set(EmulationPolicy.ALLOW) }
                        }
                    }
                    toolchain {
                        graalvmVersion.set(providers.gradleProperty("guestRelease"))
                    }
                    nativeLibraries {
                        runtime("codec") {
                            variants {
                                linuxX64 {
                                    from(layout.projectDirectory.dir("native/codec"))
                                    entryFile.set("libcodec.so")
                                }
                                linuxArm64 {
                                    fromGuestTask(":codec:installNative") {
                                        include("lib/**")
                                        stripPrefix("lib/")
                                    }
                                    entryFile.set("libcodec.so")
                                }
                                windowsX64 {
                                    fromModule("com.acme:codec:2.4.1:windows-x64@zip")
                                    entryFile.set("codec.dll")
                                }
                            }
                        }
                    }
                }
                """.formatted(script.endsWith("kts") ? "listOf(\"macos-aarch64\")" : "['macos-aarch64']"));
        var runner = runner(root).withArguments("--offline", "--configuration-cache", "-PguestRelease=25.0.3",
                DOCTOR, "--targets=linux-arm64,windows-x64");
        var first = runner.build();
        assertTrue(first.getOutput().contains("No pinned guest archive for GraalVM 25.0.3."));
        assertFalse(first.getOutput().contains("Candidate archive:"));
        assertNull(first.task(DOCTOR + "LinuxX64"));
        assertNull(first.task(DOCTOR + "MacosArm64"));
        assertNull(first.task(":codec:installNative"));
        assertEquals(SUCCESS, first.task(DOCTOR + "LinuxArm64").getOutcome());
        assertEquals(SUCCESS, first.task(DOCTOR + "WindowsX64").getOutcome());
        var output = first.getOutput();
        assertTrue(output.contains("linux-arm64 (classifier linux-aarch64, GraalVM 25.0.3)"), () -> output);
        assertTrue(output.contains("gradlew :app:nativeCompile"));
        assertTrue(output.contains("gradlew.bat :app:nativeCompile"));
        assertTrue(output.contains("pending guest task :codec:installNative"));
        assertTrue(output.contains("unresolved module com.acme:codec:2.4.1:windows-x64@zip"));
        assertFalse(output.contains("Missing Wrapper input: gradlew"));
        var repeated = runner.build();
        assertTrue(repeated.getOutput().contains("Reusing configuration cache"), repeated::getOutput);
        assertNull(repeated.task(DOCTOR + "LinuxX64"));

        runner.withArguments("--offline", "--configuration-cache", "-PguestRelease=25.0.3", DOCTOR,
                "--targets=linux-x64");
        var local = runner.build();
        assertNull(local.task(DOCTOR + "LinuxArm64"));
        assertNull(local.task(DOCTOR + "WindowsX64"));
        assertTrue(local.getOutput().contains("missing local entry under native/codec"), local::getOutput);
        Files.createDirectories(app.resolve("native/codec"));
        Files.createFile(app.resolve("native/codec/libcodec.so"));
        var installed = runner.build();
        assertTrue(installed.getOutput().contains("Reusing configuration cache"), installed::getOutput);
        assertTrue(installed.getOutput().contains("(local native/codec)"));
    }

    @Test
    void ignoresUnselectedInvalidDeclarationsAndRejectsMissingOrDisabledTargets(@TempDir Path root)
            throws IOException {
        var app = workspace(root);
        Files.writeString(app.resolve("build.gradle"), """
                plugins {
                    id 'application'
                    id 'dev.goldberry.application'
                }
                goldberry {
                    targets { linuxX64(); windowsX64() }
                    nativeLibraries {
                        runtime('codec') {
                            variants {
                                linuxX64 {
                                    fromGuestTask(':codec:installNative')
                                    entryFile = 'libcodec.so'
                                }
                            }
                        }
                    }
                }
                """);
        var runner = runner(root);
        runner.withArguments("--offline", "--configuration-cache", "help").build();
        var linux = runner.withArguments("--offline", "--configuration-cache", DOCTOR, "--targets=linux-x64").build();
        assertTrue(linux.getOutput().contains("Native Build Tools " + NativeBuildTools.VERSION));
        assertTrue(linux.getOutput().contains("linux-x64_bin.tar.gz (expected SHA-256 05ccbbe7"));
        assertNull(linux.task(DOCTOR + "WindowsX64"));
        var missing = runner.withArguments("--offline", DOCTOR).buildAndFail();
        assertTrue(missing.getOutput().contains("Missing native variant for 'codec' on windows-x64"), missing::getOutput);
        var disabled = runner.withArguments("--offline", DOCTOR, "--targets=macos-arm64").buildAndFail();
        assertTrue(disabled.getOutput().contains("macos-arm64 is not enabled"), disabled::getOutput);
        assertNull(disabled.task(DOCTOR + "LinuxX64"));
    }

    private static GradleRunner runner(Path root) {
        return GradleRunner.create().withProjectDir(root.toFile()).withPluginClasspath();
    }

    private static Path workspace(Path root) throws IOException {
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'consumer'\ninclude 'app', 'codec'\n");
        Files.writeString(Files.createDirectory(root.resolve("codec")).resolve("build.gradle"), """
                tasks.register('installNative') {
                    throw new GradleException('Host realized a guest producer')
                }
                """);
        Files.createFile(root.resolve("gradlew"));
        Files.createFile(root.resolve("gradlew.bat"));
        return Files.createDirectory(root.resolve("app"));
    }
}
