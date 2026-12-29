package dev.goldberry.gradle.application.library;

import static dev.goldberry.gradle.application.HostTarget.LINUX_AARCH64;
import static dev.goldberry.gradle.application.HostTarget.LINUX_X64;
import static dev.goldberry.gradle.application.library.StageNativeLibraries.DESCRIPTOR;
import static org.gradle.testkit.runner.TaskOutcome.SUCCESS;
import static org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class StageNativeLibrariesTest {
    @TempDir
    Path root;

    private static NativeVariant local(String path, String entry) {
        return new NativeVariant(new NativeSource.Local(path), entry);
    }

    private static void stage(DeclaredNativePlan plan, Path project, Path output) throws IOException {
        StageNativeLibraries.stage(plan, project, output, Map.of());
    }

    @Test
    void preservesTheVersionOneArmDescriptor() throws IOException {
        var output = root.resolve("stage");
        Files.writeString(root.resolve("codec.so"), "entry");
        stage(new DeclaredNativePlan(LINUX_AARCH64, Map.of("codec", local("codec.so", "codec.so"))), root, output);
        assertEquals("goldberry-native-libraries\t1\tlinux-arm64\ncodec\tcodec.so\n",
                Files.readString(output.resolve(DESCRIPTOR)));
    }

    @Test
    void writesSortedRelocatablePathsAndReplacesOldFiles() throws IOException {
        var source = Files.createDirectories(root.resolve("input/lib"));
        Files.writeString(root.resolve("first.so"), "primary");
        Files.writeString(source.resolve("codec.so"), "entry");
        Files.writeString(source.resolve("support.so"), "support");
        Files.writeString(source.resolve("data file"), "data");
        var output = root.resolve("stage");
        var plan = new DeclaredNativePlan(LINUX_X64, Map.of(
                "z", local("input", "lib/codec.so"), "a", local("first.so", "first.so")));
        stage(plan, root, output);
        assertEquals("goldberry-native-libraries\t1\tlinux-x64\na\tfirst.so\n"
                + "z\tlib/codec.so\tlib/data file\tlib/support.so\n", Files.readString(output.resolve(DESCRIPTOR)));
        assertEquals("support", Files.readString(output.resolve("lib/support.so")));
        Files.delete(source.resolve("support.so"));
        stage(plan, root, output);
        assertFalse(Files.exists(output.resolve("lib/support.so")));
    }

    @Test
    void rejectsMissingOrEmptyEntriesConflictsAndUnresolvedModules() throws IOException {
        var output = root.resolve("stage");
        var entry = Files.createFile(root.resolve("one.so"));
        var variant = local("one.so", "one.so");
        var module = new NativeVariant(new NativeSource.Module("org.example:codec:1:linux-x64@zip", List.of(), ""), "entry");
        for (var invalid : List.of(variant, module)) {
            var plan = new DeclaredNativePlan(LINUX_X64, Map.of("codec", invalid));
            assertThrows(IOException.class, () -> stage(plan, root, output));
        }
        Files.writeString(entry, "entry");
        var mismatch = new DeclaredNativePlan(LINUX_X64, Map.of("codec", local("one.so", "other.so")));
        assertThrows(IOException.class, () -> stage(mismatch, root, output));
        var conflict = new DeclaredNativePlan(LINUX_X64, Map.of("one", variant, "other", variant));
        assertThrows(IOException.class, () -> stage(conflict, root, output));
        assertFalse(Files.exists(output));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void keepsLocalAliasesAndRejectsEscapingSupportingLinks() throws IOException {
        var source = Files.createDirectory(root.resolve("input"));
        var output = root.resolve("stage");
        Files.writeString(source.resolve("codec.so.1"), "library");
        Files.createSymbolicLink(source.resolve("codec.so"), Path.of("codec.so.1"));
        var plan = new DeclaredNativePlan(LINUX_X64, Map.of("codec", local("input", "codec.so")));
        stage(plan, root, output);
        assertEquals("library", Files.readString(output.resolve("codec.so")));
        Files.writeString(root.resolve("private"), "private");
        Files.createSymbolicLink(source.resolve("support"), Path.of("../private"));
        assertThrows(IOException.class, () -> stage(plan, root, output));
        assertFalse(Files.exists(output.resolve("support")));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void runStagesTheHostIndependentlyAndTracksChangedFiles() throws IOException {
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'staging'");
        Files.writeString(root.resolve("build.gradle"), """
                plugins {
                    id 'application'
                    id 'dev.goldberry.application'
                }
                goldberry {
                    compiler { targets = ["windows-x64"] }
                    nativeLibraries {
                        runtime('codec') {
                            if (providers.gradleProperty('windowsOnly').isPresent()) onlyOn('windows-x64')
                            variants {
                                linuxX64 { from('input'); entryFile = 'codec.so' }
                                linuxArm64 { from('input'); entryFile = 'codec.so' }
                                windowsX64 { from('windows'); entryFile = 'codec.dll' }
                            }
                        }
                    }
                }
                run {
                    classpath = files()
                    mainClass = 'ReadLibrary.java'
                }
                """);
        Files.writeString(root.resolve("ReadLibrary.java"), """
                import java.nio.file.*;
                class ReadLibrary {
                    public static void main(String[] args) throws Exception {
                        var location = System.getProperty("goldberry.native.root");
                        if (location == null) {
                            System.out.println("unstaged");
                            return;
                        }
                        var root = Path.of(location);
                        if (!root.isAbsolute()) throw new AssertionError();
                        System.out.println("library=" + Files.readString(root.resolve("codec.so")));
                    }
                }
                """);
        var file = Files.createDirectory(root.resolve("input")).resolve("codec.so");
        Files.writeString(file, "first");
        var runner = GradleRunner.create().withProjectDir(root.toFile()).withPluginClasspath()
                .withArguments("--offline", "--configuration-cache", "run");
        var first = runner.build();
        assertTrue(first.getOutput().contains("library=first"), first::getOutput);
        var task = ":goldberryStageNativeLibraries";
        var second = runner.build();
        assertTrue(second.getOutput().contains("Reusing configuration cache"), second::getOutput);
        assertEquals(UP_TO_DATE, second.task(task).getOutcome());
        Files.writeString(file, "second");
        var changed = runner.build();
        assertEquals(SUCCESS, changed.task(task).getOutcome());
        assertTrue(changed.getOutput().contains("library=second"), changed::getOutput);
        var windowsOnly = runner.withArguments("--offline", "--configuration-cache", "-PwindowsOnly", "run").build();
        assertNull(windowsOnly.task(task));
        assertTrue(windowsOnly.getOutput().contains("unstaged"), windowsOnly::getOutput);
    }
}
