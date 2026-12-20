package dev.goldberry.gradle.application.library;

import static dev.goldberry.gradle.application.HostTarget.LINUX_X64;
import static dev.goldberry.gradle.application.library.StageNativeLibraries.DESCRIPTOR;
import static org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class NativeInputsTest {
    private static final String COORDINATE = "org.example:codec:1:linux-x64@zip";
    private static final String TASK = "goldberryStageNativeLibraries";
    @TempDir
    Path root;

    private static void archive(Path file, String path) throws IOException {
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            for (var name : List.of("lib/codec.so", "lib/support.so", path)) {
                var entry = new ZipEntry(name);
                zip.putNextEntry(entry);
                zip.write(name.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
    }

    @Test
    void rejectsUnsafeArchiveEntriesBeforeSelectionAndPreservesLastGoodOutput() throws IOException {
        var archive = root.resolve("codec.zip");
        var output = root.resolve("stage");
        var source = new NativeSource.Module(COORDINATE, List.of("lib/**"), "lib/");
        var plan = new DeclaredNativePlan(LINUX_X64, Map.of("codec", new NativeVariant(source, "codec.so")));
        var inputs = Map.of("codec", archive);
        archive(archive, "doc.txt");
        StageNativeLibraries.stage(plan, root, output, inputs);
        archive(archive, "../escape");
        assertThrows(IllegalArgumentException.class, () -> StageNativeLibraries.stage(plan, root, output, inputs));
        archive(archive, "lib/codec.so/");
        assertThrows(IOException.class, () -> StageNativeLibraries.stage(plan, root, output, inputs));
        assertFalse(Files.exists(root.resolve("escape")));
        assertEquals("lib/codec.so", Files.readString(output.resolve("codec.so")));
    }

    @Test
    void normalizesSingleFilesAndRejectsSelectionOutsidePrefix() throws IOException {
        var workspace = Files.createDirectory(root.resolve("workspace"));
        var input = new NativeInputs(workspace, workspace.resolve("stage"), root);
        var file = Files.writeString(workspace.resolve("codec.so"), "codec");
        var module = new NativeSource.Module("org.example:codec:1:linux-x64@so", List.of(), "");
        assertEquals(Map.of("codec.so", file), input.collect(module, file));
        var prefix = new NativeSource.Module("org.example:codec:1:linux-x64@so", List.of("*.so"), "lib");
        assertThrows(IOException.class, () -> input.collect(prefix, file));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64")
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void resolvesClassifierLazilyAndReusesTheConfigurationCache() throws IOException {
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'staging'");
        Files.writeString(root.resolve("build.gradle"), """
                plugins {
                    id 'application'
                    id 'dev.goldberry.application'
                }
                repositories { maven { url = uri('repo'); metadataSources { artifact() } } }
                goldberry.nativeLibraries {
                    runtime('codec') {
                        variants {
                            linuxX64 {
                                fromModule('%s') { include('lib/**/*.so'); stripPrefix('lib/') }
                                entryFile = 'codec.so'
                            }
                        }
                    }
                }
                """.formatted(COORDINATE));
        var runner = GradleRunner.create().withProjectDir(root.toFile()).withPluginClasspath();
        runner.withArguments("--offline", "help").build();
        var repo = Files.createDirectories(root.resolve("repo/org/example/codec/1"));
        archive(repo.resolve("codec-1-linux-x64.zip"), "lib/ignored.txt");
        runner.withArguments("--offline", "--configuration-cache", TASK).build();
        var output = root.resolve("build/goldberry/native-libraries");
        assertEquals("goldberry-native-libraries\t1\tlinux-x64\ncodec\tcodec.so\tsupport.so\n",
                Files.readString(output.resolve(DESCRIPTOR)));
        assertEquals("lib/support.so", Files.readString(output.resolve("support.so")));
        assertFalse(Files.exists(output.resolve("ignored.txt")));
        var second = runner.build();
        assertTrue(second.getOutput().contains("Reusing configuration cache"), second::getOutput);
        assertEquals(UP_TO_DATE, second.task(":" + TASK).getOutcome());
    }
}
