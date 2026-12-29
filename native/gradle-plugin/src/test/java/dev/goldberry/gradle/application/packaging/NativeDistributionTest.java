package dev.goldberry.gradle.application.packaging;

import static java.nio.file.StandardOpenOption.APPEND;
import static org.gradle.testkit.runner.TaskOutcome.FROM_CACHE;
import static org.gradle.testkit.runner.TaskOutcome.SKIPPED;
import static org.gradle.testkit.runner.TaskOutcome.SUCCESS;
import static org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import groovy.json.JsonSlurper;
import org.gradle.testkit.runner.BuildResult;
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
    private final Set<Path> attempts = new HashSet<>();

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
    void runsFromTheDistributionAndRestagesApplicationLibrariesWithoutRelinking() throws IOException {
        application("gradle");
        Files.writeString(project.resolve("build.gradle"), """
                goldberry.nativeLibraries {
                    runtime('codec') {
                        variants { linuxX64 { from('codec'); entryFile = 'libcodec.so' } }
                    }
                }
                """, APPEND);
        var library = Files.createDirectory(project.resolve("codec")).resolve("libcodec.so");
        Files.writeString(library, "initial");
        var runner = runner("nativeRun");
        var dist = project.resolve("build/native/nativeDistribution/linux-x64");
        var first = runner.build();
        assertEquals(SUCCESS, first.task(":nativeDistribution").getOutcome());
        assertEquals("goldberry-native-libraries\t1\tlinux-x64\ncodec\tlibcodec.so\n",
                Files.readString(dist.resolve("goldberry-native-libraries.tsv")));
        Files.writeString(library, "replacement");
        var refreshed = runner.build();
        assertTrue(refreshed.getOutput().contains("Reusing configuration cache"), refreshed::getOutput);
        assertEquals(UP_TO_DATE, refreshed.task(":nativeCompile").getOutcome());
        assertEquals("replacement", Files.readString(dist.resolve("libcodec.so")));
    }

    @Test
    void keepsParallelProjectsAndTheirSummariesSeparate() throws IOException {
        Files.writeString(project.resolve("settings.gradle"), "include 'alpha', 'beta'");
        Files.writeString(project.resolve("build.gradle"), """
                plugins { id 'dev.goldberry.application' apply false }
                subprojects {
                    apply plugin: 'application'
                    apply plugin: 'dev.goldberry.application'
                }
                """);
        var apps = List.of("alpha", "beta");
        for (var app : apps) {
            var compile = Files.createDirectories(project.resolve(app).resolve("build/native/nativeCompile"));
            Files.copy(Path.of("/usr/bin/true"), compile.resolve(app));
        }
        var result = GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath()
                .withArguments("--offline", "--configuration-cache", "--parallel", "nativeDistribution",
                        "-x", "nativeCompile").build();
        for (var app : apps) {
            var logs = project.resolve(app).resolve("build/goldberry/logs");
            try (var builds = Files.list(logs)) {
                var build = builds.findFirst().orElseThrow();
                var events = Files.readAllLines(build.resolve("linux-x64/events.jsonl"));
                assertEquals(2, events.size());
                assertTrue(events.stream().allMatch(line -> line.contains(":" + app + ":nativeDistribution")));
                assertTrue(result.getOutput().lines().anyMatch(line ->
                        line.contains("project :" + app + " ") && line.contains(build.getFileName().toString())));
            }
        }
    }

    @Test
    void recordsOneAttemptPerBuildIncludingRestoredAndSkippedWork() throws IOException {
        application("gradle");
        Files.writeString(project.resolve("settings.gradle"),
                "\nbuildCache { local { directory = file('task-cache') } }", APPEND);
        Files.writeString(project.resolve("build.gradle"), """
                def skip = file('skip')
                tasks.named('nativeDistribution') { onlyIf { !skip.exists() } }
                """, APPEND);
        Files.writeString(project.resolve("tools/bin/native-image"), """
                echo '[2/8] Performing analysis... [**]'
                echo 'fixture compiler diagnostic' >&2
                echo '--password private-fixture-value'
                echo 'https://example.invalid/archive?token=private-fixture-value' >&2
                """, APPEND);
        var runner = runner("nativeDistribution", "--build-cache", "--info");
        var first = runner.build();
        var initial = report(first);
        assertEquals("success", initial.get(":goldberryStageNativeResources/stage-native-resources"));
        assertEquals("success", initial.get(":nativeCompile/native-compile"));
        assertEquals("success", initial.get(":nativeDistribution/native-distribution"));
        assertTrue(first.getOutput().contains("fixture compiler diagnostic"));
        var target = attempts.iterator().next().resolve("linux-x64");
        assertTrue(Files.readString(target.resolve("build.log")).contains("fixture compiler diagnostic"));
        assertTrue(Files.readString(target.resolve("events.jsonl")).contains("Performing analysis"));

        var css = project.resolve("build/native/nativeCompile/resources/themes/main.css");
        Files.delete(css);
        Files.createFile(project.resolve("skip"));
        var repeated = runner.build();
        assertTrue(repeated.getOutput().contains("Reusing configuration cache"), repeated::getOutput);
        assertEquals(FROM_CACHE, repeated.task(":goldberryStageNativeResources").getOutcome());
        assertEquals(UP_TO_DATE, repeated.task(":nativeCompile").getOutcome());
        assertEquals(SKIPPED, repeated.task(":nativeDistribution").getOutcome());
        assertEquals("initial", Files.readString(css));
        var restored = report(repeated);
        assertEquals("cached", restored.get(":goldberryStageNativeResources/stage-native-resources"));
        assertEquals("up-to-date", restored.get(":nativeCompile/native-compile"));
        assertEquals("skipped", restored.get(":nativeDistribution/native-distribution"));

        var replay = runner("goldberryReplayBuild", "--build-id=" + target.getParent().getFileName()).build();
        assertTrue(replay.getOutput().contains("Performing analysis"), replay::getOutput);
        assertFalse(replay.getOutput().contains("private-fixture-value"));
        assertEquals(List.of(":goldberryReplayBuild"), replay.getTasks().stream().map(task -> task.getPath()).toList());
    }

    @Test
    void rejectsPrivateCompilerArgumentsWithoutLoggingThem() throws IOException {
        application("gradle");
        Files.writeString(project.resolve("build.gradle"),
                "goldberry.compiler.nativeImageArgs.add('-Dtoken=private-fixture-value')\n", APPEND);
        var failure = runner("nativeCompile", "--info").buildAndFail();
        assertEquals("failed", report(failure).get(":nativeCompile/native-compile"));
        assertFalse(Files.exists(project.resolve("build/native/nativeCompile/counter")));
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
        report(runner("nativePackage").build());
        assertTrue(Files.exists(file));
        var failure = runner("nativePackage", "-Psign=true").buildAndFail();
        assertTrue(failure.getOutput().contains("packaging.linux.signingKey"), failure::getOutput);
        var failed = report(failure);
        assertEquals("failed", failed.get(":nativePackageDeb/native-sign-deb"));
        assertEquals("failed", failed.get(":nativePackageDeb/native-package-deb"));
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

    private Map<String, String> report(BuildResult build) throws IOException {
        Path attempt;
        try (var logs = Files.list(project.resolve("build/goldberry/logs"))) {
            var directories = logs.toList();
            assertTrue(directories.containsAll(attempts));
            assertEquals(attempts.size() + 1, directories.size(), directories::toString);
            attempt = directories.stream().filter(path -> !attempts.contains(path)).findFirst().orElseThrow();
            attempts.add(attempt);
        }
        var target = attempt.resolve("linux-x64");
        var events = Files.readAllLines(target.resolve("events.jsonl"));
        var output = build.getOutput() + Files.readString(target.resolve("build.log")) + events;
        assertFalse(output.contains("private-fixture-value"));
        var active = new HashSet<String>();
        var terminal = new HashMap<String, String>();
        var sequence = 0;
        for (var line : events) {
            var event = (Map<?, ?>) new JsonSlurper().parseText(line);
            assertEquals(attempt.getFileName().toString(), event.get("buildId"));
            assertEquals("linux-x64", event.get("target"));
            assertEquals(++sequence, event.get("sequence"));
            var key = event.get("task") + "/" + event.get("stepId");
            if (key.equals(":nativePackageDeb/native-sign-deb")) {
                assertEquals("native-package-deb", event.get("parentId"));
                assertTrue(active.contains(":nativePackageDeb/native-package-deb"));
            }
            var status = (String) event.get("status");
            switch (status) {
                case "started" -> assertTrue(active.add(key), key);
                case "progress" -> assertTrue(active.contains(key), key);
                case "success", "cached", "up-to-date", "skipped", "failed", "cancelled" -> {
                    assertTrue(active.remove(key), key);
                    assertNull(terminal.put(key, status), key);
                }
                default -> throw new AssertionError(status);
            }
        }
        assertTrue(active.isEmpty(), active::toString);
        return terminal;
    }

    private GradleRunner runner(String... arguments) {
        var options = new ArrayList<>(List.of("--offline", "--configuration-cache",
                "-x", "goldberryNativeApplicationJar", "-x", "goldberryResolveHostLibraries"));
        if (!List.of(arguments).contains("--build-cache")) {
            options.add("--no-build-cache");
        }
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
                    compiler {
                        type = "graalvm"
                        graalvmHome.set(layout.projectDirectory.dir("tools"))
                        nativeLinkage = "dynamic"
                        resources { mode = providers.gradleProperty("placement").getOrElse("external") }
                    }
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
