package dev.goldberry.gradle.application.nativeimage;

import static org.gradle.testkit.runner.TaskOutcome.SUCCESS;
import static org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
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

import dev.goldberry.gradle.GoldberryPluginVersion;

@EnabledOnOs(OS.LINUX)
@EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64")
class NativeResourcePlacementTest {
    private static final String LIBRARY = "dev/goldberry/natives/linux-x64/libgoldberry.so";
    private static final Set<String> SELECTED = Set.of(
            "themes/main.css", "images/icon.png", "demo/screen.kdl", "images/photo.png");

    @TempDir
    Path project;

    @Test
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void preservesAnExecutableNamedResources() throws IOException {
        Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'resources'");
        Files.writeString(project.resolve("build.gradle"), """
                plugins { id 'application'; id 'dev.goldberry.application' }
                application { mainModule = 'demo' }
                goldberry { compiler { resources { mode = providers.gradleProperty("mode").getOrElse("embedded") } } }
                """);
        var executable = Files.createDirectories(project.resolve("build/native/nativeCompile")).resolve("resources");
        Files.writeString(executable, "binary");
        var runner = GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath();
        runner.withArguments("--offline", "goldberryStageNativeResources").build();
        assertEquals("binary", Files.readString(executable));
        var failure = runner.withArguments("--offline", "-Pmode=external", "-x", "goldberryNativeApplicationJar",
                "goldberryStageNativeResources").buildAndFail();
        assertTrue(failure.getOutput().contains("Change application.applicationName"), failure::getOutput);
        assertEquals("binary", Files.readString(executable));
    }

    @Test
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void refusesToCollectAnExecutableWithoutItsResources() throws IOException {
        Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'consumer'");
        Files.writeString(project.resolve("build.gradle"), """
                plugins { id 'application'; id 'dev.goldberry.application' }
                goldberry { compiler { resources { mode = 'external' } } }
                """);
        var result = GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath()
                .withArguments("--offline", "--dry-run", "goldberryBuildTargets").buildAndFail();
        assertTrue(result.getOutput().contains("Use nativeCompile for external or hybrid resources."), result::getOutput);
    }

    @ParameterizedTest
    @ValueSource(strings = {"gradle", "gradle.kts"})
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void stagesOnlySelectedResourcesAndRelinksOnlyForEmbeddedChanges(String script) throws IOException {
        var kotlin = script.endsWith(".kts");
        var build = project.resolve("build." + script);
        Files.writeString(project.resolve("settings." + script), "rootProject.name = \"consumer\"");
        var settings = """
                import dev.goldberry.gradle.weave.NativeApplicationJar
                plugins {
                    id("application")
                    id("dev.goldberry.application")
                }
                configurations.getByName("implementation").dependencies.clear()
                repositories { flatDir { dirs("repo") } }
                tasks.named("goldberryNativeApplicationJar", NativeApplicationJar%s) {
                    wovenJar.set(layout.projectDirectory.file("woven.jar"))
                }
                application {
                    mainModule.set("demo")
                    mainClass.set("demo.Main")
                }
                goldberry {
                    compiler {
                        graalvmHome.set(layout.projectDirectory.dir("tools"))
                        nativeResources = %s
                        %s
                    }
                }
                """;
        var type = kotlin ? "::class.java" : "";
        var resources = kotlin ? "listOf(\"images/**\")" : "[\"images/**\"]";
        var external = kotlin ? "listOf(\"themes/**\", \"images/icon.png\")" : "[\"themes/**\", \"images/icon.png\"]";
        Files.writeString(build, settings.formatted(type, resources,
                "resources { mode = \"hybrid\"; external = " + external + " }"));
        var repo = Files.createDirectories(project.resolve("repo"));
        var module = "goldberry-natives-" + GoldberryPluginVersion.current();
        try (var jar = new JarOutputStream(Files.newOutputStream(repo.resolve(module + "-linux-x64.jar")))) {
            entry(jar, LIBRARY, "native");
        }
        Files.copy(repo.resolve(module + "-linux-x64.jar"), repo.resolve(module + ".jar"));
        var compiler = Files.createDirectories(project.resolve("tools/bin")).resolve("native-image");
        Files.writeString(project.resolve("tools/release"), "JAVA_VERSION=\"25\"\n");
        Files.writeString(compiler, """
                #!/bin/sh
                set -eu
                printf '%s\\n' "$@" > compiler.args
                while [ "$1" != "-o" ]; do shift; done
                echo image > "$2"
                """);
        assertTrue(compiler.toFile().setExecutable(true));
        var runner = GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath()
                .withArguments("--offline", "--configuration-cache", "--no-build-cache",
                        "-x", "goldberryNativeApplicationJar", "nativeCompile");

        writeApplication("initial", "screen");
        var first = runner.build();
        assertEquals(SUCCESS, first.task(":nativeCompile").getOutcome());
        assertPlacement(Set.of("themes/main.css", "images/icon.png"));
        var css = project.resolve("build/native/nativeCompile/resources/themes/main.css");
        assertEquals("initial", Files.readString(css));

        writeApplication("replacement", "screen");
        var restaged = runner.build();
        assertTrue(restaged.getOutput().contains("Reusing configuration cache"), restaged::getOutput);
        assertEquals(SUCCESS, restaged.task(":goldberryStageNativeResources").getOutcome());
        assertEquals(UP_TO_DATE, restaged.task(":nativeCompile").getOutcome());
        assertEquals("replacement", Files.readString(css));

        writeApplication("replacement", "new screen");
        assertEquals(SUCCESS, runner.build().task(":nativeCompile").getOutcome());

        Files.writeString(build, settings.formatted(type, resources, "resources { mode = \"external\" }"));
        assertEquals(SUCCESS, runner.build().task(":nativeCompile").getOutcome());
        assertPlacement(SELECTED);

        Files.writeString(build, settings.formatted(type, resources, ""));
        assertEquals(SUCCESS, runner.build().task(":nativeCompile").getOutcome());
        assertPlacement(Set.of());
    }

    private void assertPlacement(Set<String> external) throws IOException {
        var args = Files.readAllLines(project.resolve("compiler.args"));
        assertEquals(!external.isEmpty(), args.stream().anyMatch(arg -> arg.startsWith("-Dgoldberry.externalResources=")));
        var metadata = Files.readString(project.resolve(
                "build/goldberry/generated-native-metadata/reachability-metadata.json"));
        assertTrue(metadata.contains(LIBRARY));
        assertTrue(metadata.contains("META-INF/theme.css"));
        assertEquals(external.isEmpty(), metadata.contains("images/**"));
        var staged = project.resolve("build/native/nativeCompile/resources");
        try (var jar = new JarFile(args.get(args.indexOf("--module-path") + 1))) {
            for (var name : SELECTED) {
                var moved = external.contains(name);
                assertEquals(moved, Files.isRegularFile(staged.resolve(name)), name);
                assertEquals(!moved, jar.getEntry(name) != null, name);
                var glob = external.isEmpty() && name.startsWith("images/") ? "images/**" : name;
                assertEquals(!moved, metadata.contains(glob), metadata);
            }
            assertFalse(Files.exists(staged.resolve("demo/private.txt")));
            assertNotNull(jar.getEntry("demo/private.txt"));
            assertNotNull(jar.getEntry("META-INF/theme.css"));
            assertFalse(Files.exists(staged.resolve("META-INF/theme.css")));
            assertFalse(Files.exists(staged.resolve(LIBRARY)));
        }
    }

    private void writeApplication(String css, String markup) throws IOException {
        try (var jar = new JarOutputStream(Files.newOutputStream(project.resolve("woven.jar")))) {
            entry(jar, "themes/main.css", css);
            entry(jar, "demo/screen.kdl", markup);
            entry(jar, "images/icon.png", "icon");
            entry(jar, "images/photo.png", "photo");
            entry(jar, "demo/private.txt", "unselected");
            entry(jar, "META-INF/theme.css", "protected");
        }
    }

    private static void entry(JarOutputStream jar, String name, String content) throws IOException {
        jar.putNextEntry(new JarEntry(name));
        jar.write(content.getBytes(StandardCharsets.UTF_8));
        jar.closeEntry();
    }
}
