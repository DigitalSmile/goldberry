package dev.goldberry.gradle.application;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.gradle.testkit.runner.TaskOutcome.SKIPPED;
import static org.gradle.testkit.runner.TaskOutcome.SUCCESS;
import static org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import groovy.json.JsonSlurper;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// Exercises the application plugin in the Maven repositories prepared by the publication rehearsal.
@EnabledIfSystemProperty(named = "goldberry.consumer.repository", matches = ".+")
@Timeout(180)
class PublishedApplicationPluginTest {

    private static final String PORTABLE_REPOSITORY = "goldberry.consumer.portableRepository";
    private static final String PORTAL_REPOSITORY = "goldberry.consumer.portalRepository";
    private static final String GRAALVM_HOME = "goldberry.consumer.graalvmHome";
    private static final String USER_METADATA = "META-INF/native-image/com.example/hello/reachability-metadata.json";

    @TempDir
    static Path gradleUserHome;

    @ParameterizedTest
    @ValueSource(strings = { "gradle", "gradle.kts" })
    void counterRunsFromPublishedArtifacts(String script, @TempDir Path project) throws IOException {
        stageCounter(project, script);
        var tasks = new String[]{"--configuration-cache", "goldberryNativeApplicationJar", "run", "--args=--smoke", "test"};
        var result = consume(project, tasks).build();
        assertCounterRuns(result);
        succeeds(result, ":goldberryNativeApplicationJar");
        assertFalse(counterIsWoven(project.resolve("build/libs/hello.jar")));
        assertTrue(counterIsWoven(project.resolve("build/goldberry/native-application/hello.jar")));

        if (script.equals("gradle")) {
            var repeated = consume(project, tasks).build();
            assertTrue(repeated.getOutput().contains("Reusing configuration cache"), repeated::getOutput);
            assertTrue(repeated.getOutput().contains("Goldberry counter smoke passed"), repeated::getOutput);
        }
    }

    private static boolean counterIsWoven(Path jar) throws IOException {
        try (var archive = new ZipFile(jar.toFile());
                var input = archive.getInputStream(archive.getEntry("com/example/hello/Counter.class"))) {
            return ClassFile.of().parse(input.readAllBytes()).interfaces().stream()
                    .anyMatch(type -> type.asInternalName().equals("dev/goldberry/bind/runtime/BoundModel"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "gradle", "gradle.kts" })
    @EnabledIfSystemProperty(named = PORTAL_REPOSITORY, matches = ".+")
    void counterRunsFromPortalArtifacts(String script, @TempDir Path project, @TempDir Path testKit)
            throws IOException {
        stageCounter(project, script);
        var portal = Path.of(requiredProperty(PORTAL_REPOSITORY));
        var result = consume(project, "-Pgoldberry.pluginRepository=" + portal.toUri(),
                "--configuration-cache", "run", "--args=--smoke", "test")
                .withTestKitDir(testKit.toFile()).build();
        assertCounterRuns(result);

        // The library repository also contains a marker. An empty override must still fail resolution.
        var empty = Files.createDirectory(project.resolve("empty-portal"));
        var missing = consume(project, "-Pgoldberry.pluginRepository=" + empty.toUri(),
                "--configuration-cache", "help").withTestKitDir(testKit.toFile()).buildAndFail();
        assertTrue(missing.getOutput().contains("dev.goldberry.application"), missing::getOutput);
    }

    private static void assertCounterRuns(BuildResult result) {
        succeeds(result, ":weaveCatalog");
        succeeds(result, ":run");
        succeeds(result, ":test");
        assertNull(result.task(":weaveModels"));
        assertTrue(result.getOutput().contains("Goldberry counter smoke passed"), result::getOutput);
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.MINUTES)
    @EnabledIfSystemProperty(named = GRAALVM_HOME, matches = ".+")
    void nativeCounterRebuildsAndComposesMetadata(@TempDir Path project) throws IOException, InterruptedException {
        stageCounter(project, "gradle");
        var overlay = Path.of(requiredProperty("goldberry.consumer.fixture")).resolve("native");
        copyTree(overlay.resolve("src"), project.resolve("src"));
        copyTree(overlay.resolve("configuration"), project.resolve("native-configuration"));
        Files.writeString(project.resolve("build.gradle"), """

                application { mainClass = 'com.example.hello.NativeSmoke' }
                goldberry {
                    compiler {
                        type = "graalvm"
                        graalvmHome.fileValue(file(providers.gradleProperty('fixtureGraalvmHome').get()))
                        nativeResources = ['com/example/hello/native-smoke.txt']
                        nativeImageArgs = ['-Ob', '--parallelism=4', '-J-Xmx4g',
                            '-H:ConfigurationFileDirectories=' + file('native-configuration')]
                    }
                }
                """, StandardOpenOption.APPEND);

        var metadata = project.resolve("src/main/resources").resolve(USER_METADATA);
        var sourceMetadata = Files.readAllBytes(metadata);
        var explicitMetadata = project.resolve("native-configuration/reachability-metadata.json");
        var sourceExplicitMetadata = Files.readAllBytes(explicitMetadata);
        var compile = consumeNative(project, "nativeCompile").build();
        succeeds(compile, ":goldberryNativeApplicationJar");
        succeeds(compile, ":nativeCompile");
        var initialArgs = smokeArgs(true, "original", "ff123456", "Pressed 1 time");
        assertCounterSmoke(nativeProcess(project, initialArgs), "original");
        assertArrayEquals(sourceMetadata, Files.readAllBytes(metadata));
        assertArrayEquals(sourceExplicitMetadata, Files.readAllBytes(explicitMetadata));

        var nativeFirst = consumeNative(project, "nativeRun", runOptions(initialArgs),
                "run", runOptions(smokeArgs(false, "original", "ff123456", "Pressed 1 time"))).build();
        succeeds(nativeFirst, ":nativeRun");
        succeeds(nativeFirst, ":run");
        assertEquals(UP_TO_DATE, nativeFirst.task(":nativeCompile").getOutcome(), nativeFirst::getOutput);
        assertCounterSmoke(nativeFirst.getOutput(), "original");

        var trace = consumeNative(project, "nativeImageMetadata", runOptions(initialArgs)).build();
        succeeds(trace, ":nativeImageMetadata");
        assertCounterSmoke(trace.getOutput(), "original");
        assertTrue(Files.isRegularFile(project.resolve("build/goldberry/native-metadata/reachability-metadata.json")));
        assertArrayEquals(sourceMetadata, Files.readAllBytes(metadata));
        assertArrayEquals(sourceExplicitMetadata, Files.readAllBytes(explicitMetadata));

        replaceIn(metadata, "\"original\"", "\"revised\"");
        succeeds(consumeNative(project, "nativeCompile").build(), ":nativeCompile");
        assertCounterSmoke(nativeProcess(project, smokeArgs(true, "revised", "ff123456", "Pressed 1 time")), "revised");

        replaceIn(project.resolve("src/main/java/com/example/hello/Counter.java"), "counter.presses++;",
                "counter.presses += 2;");
        replaceIn(project.resolve("src/main/resources/com/example/hello/hello.css"), "#123456", "#654321");
        var jvmFirst = consumeNative(project, "run", runOptions(smokeArgs(false, "revised", "ff654321", "Pressed 2 times")),
                "nativeCompile").build();
        succeeds(jvmFirst, ":run");
        succeeds(jvmFirst, ":nativeCompile");
        assertCounterSmoke(jvmFirst.getOutput(), "revised");
        assertCounterSmoke(nativeProcess(project, smokeArgs(true, "revised", "ff654321", "Pressed 2 times")), "revised");
    }

    @Test
    void collectsTheHostExecutableWithoutReadingGitHubSettings(@TempDir Path project)
            throws IOException, InterruptedException {
        stageCounter(project, "gradle");
        Files.writeString(project.resolve("build.gradle"), """

                goldberry {
                    compiler { graalvmHome.set(layout.projectDirectory.dir('unused-graalvm')) }
                    githubToken.set(providers.provider {
                        throw new GradleException('GitHub token queried for a local build')
                    })
                }
                tasks.named('nativeCompile') { enabled = false }
                """, StandardOpenOption.APPEND);
        var revision = commitFixture(project);
        var host = hostClassifier();
        var executableName = host.equals("windows-x64") ? "hello.exe" : "hello";
        var executable = project.resolve("build/native/nativeCompile").resolve(executableName);
        var posix = Files.getFileStore(project).supportsFileAttributeView(PosixFileAttributeView.class);
        if (posix) {
            fakeExecutable(executable, "fixture executable");
        } else {
            Files.createDirectories(executable.getParent());
            Files.writeString(executable, "fixture executable");
        }

        var first = consume(project, "--configuration-cache", "goldberryBuildTargets").build();
        succeeds(first, ":goldberryPrepareTargetBuild");
        var compile = first.task(":nativeCompile");
        assertNotNull(compile, first::getOutput);
        assertEquals(SKIPPED, compile.getOutcome(), first::getOutput);
        succeeds(first, ":goldberryBuildTargets");
        var output = project.resolve("build/goldberry/targets").resolve(host);
        assertArrayEquals(Files.readAllBytes(executable), Files.readAllBytes(output.resolve(executableName)));
        if (posix) {
            assertEquals(Files.getPosixFilePermissions(executable),
                    Files.getPosixFilePermissions(output.resolve(executableName)));
        }
        assertEquals(Map.of("target", host, "revision", revision, "executable", executableName,
                "smoke", "skipped", "dirty", false),
                new JsonSlurper().parseText(Files.readString(output.resolve("manifest.json"))));

        var second = consume(project, "--configuration-cache", "goldberryBuildTargets").build();
        assertTrue(second.getOutput().contains("Reusing configuration cache"), second::getOutput);
        succeeds(second, ":goldberryBuildTargets");
    }

    @Test
    void offHostTargetOverrideDoesNotScheduleLocalCompilation(@TempDir Path project) throws IOException {
        stageCounter(project, "gradle");
        var host = hostClassifier();
        Files.writeString(project.resolve("build.gradle"), """

                goldberry { compiler { targets = ['%s'] } }
                tasks.named('nativeCompile') { throw new GradleException('Local compile was configured') }
                """.formatted(host), StandardOpenOption.APPEND);
        var result = consume(project, "--dry-run", "-Pgoldberry.targets=" + offHostClassifier(host),
                "goldberryBuildTargets").build();
        assertTrue(result.getOutput().contains(":goldberryBuildTargets SKIPPED"), result::getOutput);
        assertFalse(result.getOutput().contains(":nativeCompile"), result::getOutput);
    }

    @Test
    void mixedDirtyBuildFailsPreflightAndClearsOnlySelectedResults(@TempDir Path project)
            throws IOException, InterruptedException {
        stageCounter(project, "gradle");
        Files.writeString(project.resolve("build.gradle"), """

                goldberry { compiler { graalvmHome.set(layout.projectDirectory.dir('unused-graalvm')) } }
                """, StandardOpenOption.APPEND);
        var revision = commitFixture(project);
        Files.writeString(project.resolve("src/main/resources/com/example/hello/hello.css"), "\n/* local edit */\n",
                StandardOpenOption.APPEND);
        var host = hostClassifier();
        var remote = offHostClassifier(host);
        var unselected = host.equals("linux-x64") ? "linux-aarch64" : "linux-x64";
        var output = project.resolve("build/goldberry/targets");
        for (var target : List.of(host, remote, unselected)) {
            var directory = Files.createDirectories(output.resolve(target));
            Files.writeString(directory.resolve("manifest.json"), "previous result");
        }

        var failed = consume(project, "-Pgoldberry.targets=" + host + "," + remote, "goldberryBuildTargets")
                .buildAndFail();
        assertTrue(failed.getOutput().contains("requires a clean Git working tree for " + revision), failed::getOutput);
        assertNull(failed.task(":nativeCompile"), failed::getOutput);
        assertFalse(Files.exists(output.resolve(host)));
        assertFalse(Files.exists(output.resolve(remote)));
        assertEquals("previous result", Files.readString(output.resolve(unselected).resolve("manifest.json")));
    }

    @ParameterizedTest
    @ValueSource(strings = { "gradle", "gradle.kts" })
    void applicationPluginWeavesLibraries(String script, @TempDir Path project) throws IOException {
        var build = script.equals("gradle") ? """
                plugins { id 'dev.goldberry.application' version '%s' }
                goldberry { compiler { nativeImage = true } }

                assert !plugins.hasPlugin('application')
                assert !tasks.names.contains('nativeCompile')
                assert configurations.runtimeClasspath.allDependencies.empty
                assert !configurations.names.contains('goldberryWeaver')
                """ : """
                plugins { id("dev.goldberry.application") version "%s" }
                goldberry { compiler { nativeImage = true } }

                check(!plugins.hasPlugin("application"))
                check("nativeCompile" !in tasks.names)
                check(configurations.runtimeClasspath.get().allDependencies.isEmpty())
                check("goldberryWeaver" !in configurations.names)
                """;
        stageSettings(project, script);
        Files.writeString(project.resolve("build." + script), build.formatted(version()));
        var java = Files.createDirectories(project.resolve("src/main/java"));
        Files.writeString(java.resolve("Simple.java"), "public class Simple {}");
        var result = consume(project, "classes").build();
        succeeds(result, ":weaveCatalog");
        succeeds(result, ":weaveModels");
    }

    @Test
    void standaloneWeavePluginIsUnavailable(@TempDir Path project) throws IOException {
        stageSettings(project, "gradle");
        Files.writeString(project.resolve("build.gradle"), """
                plugins { id 'dev.goldberry.weave' version '%s' }
                """.formatted(version()));
        var failure = consume(project, "help").buildAndFail();
        assertTrue(failure.getOutput().contains("dev.goldberry.weave:dev.goldberry.weave.gradle.plugin:" + version()),
                failure::getOutput);
    }

    @Test
    void versionDriftNamesTheConflictingCoordinate(@TempDir Path project) throws IOException {
        stageCounter(project, "gradle");
        Files.writeString(project.resolve("build.gradle"), """

                dependencies {
                    implementation 'dev.goldberry:goldberry-core:2099.1'
                }
                """, StandardOpenOption.APPEND);
        var result = consume(project, "run", "--args=--smoke").buildAndFail();
        assertTrue(result.getOutput().contains("Goldberry dependency dev.goldberry:goldberry-core:2099.1"
                + " does not match the application plugin release " + version()), result::getOutput);
    }

    @Test
    @EnabledIfSystemProperty(named = PORTABLE_REPOSITORY, matches = ".+")
    void portableArchivesAndLaunchersShareTheSelectedTargets(@TempDir Path project)
            throws IOException, InterruptedException {
        stageCounter(project, "gradle");
        Files.writeString(project.resolve("build.gradle"), """

                goldberry { compiler { targets = ['linux-x64', 'macos-aarch64'] } }
                application { applicationDefaultJvmArgs = ['-Dportable.user=with space'] }
                """, StandardOpenOption.APPEND);
        var result = consumePortable(project, "--configuration-cache", "distZip", "distTar", "installDist").build();
        succeeds(result, ":distZip");
        succeeds(result, ":distTar");
        succeeds(result, ":installDist");

        var expected = Set.of(classifierJar("natives", "linux-x64"), classifierJar("natives", "macos-aarch64"));
        var zip = archive(project, ".zip");
        assertEquals(expected, zipClassifiers(zip));
        var install = project.resolve("build/install/hello/lib");
        assertEquals(expected, directoryClassifiers(install));

        var unpacked = Files.createDirectories(project.resolve("unpacked distribution"));
        unpackZip(zip, unpacked);
        var launcher = unpacked.resolve("hello/bin/hello");
        var windows = Files.readString(launcher.resolveSibling("hello.bat"));
        for (var classifier : expected) {
            assertTrue(windows.contains(classifier), windows);
        }
        assertTrue(windows.contains("--module-path"), windows);
        assertTrue(windows.contains("com.example.hello/com.example.hello.Hello"), windows);
        assertTrue(windows.contains("-Dportable.user=with space"), windows);
        assertTrue(windows.contains("--enable-native-access=dev.goldberry.natives"), windows);
        assertFalse(windows.contains("--enable-native-access=dev.goldberry.media"), windows);
        assertFalse(windows.contains("-XstartOnFirstThread"), windows);

        if (!hostClassifier().startsWith("windows-")) {
            var tar = process(project, Map.of(), "tar", "-tf", archive(project, ".tar").toString());
            assertEquals(expected, classifiers(tar.lines()));
            var fakeJava = fakeExecutable(project.resolve("fake java/bin/java"), """
                    #!/bin/sh
                    printf '%s\\n' "$@"
                    """);
            var fakeUname = fakeExecutable(project.resolve("fake tools/uname"), """
                    #!/bin/sh
                    printf '%s\\n' "$GOLDBERRY_TEST_UNAME"
                    """);
            var fakePath = fakeUname.getParent() + File.pathSeparator + System.getenv("PATH");
            var linux = process(project, Map.of("PATH", fakePath, "GOLDBERRY_TEST_UNAME", "Linux",
                    "JAVA_HOME", fakeJava.getParent().getParent().toString()), "sh", launcher.toString());
            var mac = process(project, Map.of("PATH", fakePath, "GOLDBERRY_TEST_UNAME", "Darwin",
                    "JAVA_HOME", fakeJava.getParent().getParent().toString()), "sh", launcher.toString());
            assertFalse(linux.lines().anyMatch("-XstartOnFirstThread"::equals), linux);
            assertTrue(mac.lines().anyMatch("-XstartOnFirstThread"::equals), mac);
            assertTrue(linux.lines().anyMatch("-Dportable.user=with space"::equals), linux);
            assertTrue(linux.lines().anyMatch("--module-path"::equals), linux);
            assertTrue(linux.contains("com.example.hello/com.example.hello.Hello"), linux);
            for (var classifier : expected) {
                assertTrue(linux.contains(classifier), linux);
            }
        }
        if (hostClassifier().equals("linux-x64")) {
            var output = process(project, Map.of("JAVA_HOME", System.getProperty("java.home")),
                    "sh", launcher.toString(), "--smoke");
            assertTrue(output.contains("Goldberry counter smoke passed"), output);
        }
        var repeated = consumePortable(project, "--configuration-cache", "distZip", "distTar", "installDist").build();
        assertTrue(repeated.getOutput().contains("Reusing configuration cache"), repeated::getOutput);
    }

    @Test
    @EnabledIfSystemProperty(named = PORTABLE_REPOSITORY, matches = ".+")
    void kotlinTargetOverrideKeepsRuntimeHostOnlyAndFindsOptionalModules(@TempDir Path project) throws IOException {
        stageCounter(project, "gradle.kts");
        var build = project.resolve("build.gradle.kts");
        Files.writeString(build, """

                goldberry { compiler { targets = listOf("linux-x64", "macos-aarch64") } }
                dependencies {
                    implementation("dev.goldberry:goldberry-camera")
                    implementation("dev.goldberry:goldberry-vector")
                    implementation("dev.goldberry:goldberry-html")
                }
                tasks.register<Sync>("probeRunClasspath") {
                    from(tasks.named<JavaExec>("run").get().classpath)
                    include("*.jar")
                    into(layout.buildDirectory.dir("runtime-probe"))
                }
                """, StandardOpenOption.APPEND);
        var result = consumePortable(project, "-Pgoldberry.targets=linux-aarch64,windows-x64",
                "distZip", "probeRunClasspath").build();
        succeeds(result, ":distZip");
        succeeds(result, ":probeRunClasspath");
        var zip = archive(project, ".zip");
        assertEquals(Set.of(
                classifierJar("natives", "linux-aarch64"), classifierJar("natives", "windows-x64"),
                classifierJar("media", "natives-linux-aarch64"), classifierJar("media", "natives-windows-x64"),
                classifierJar("vector", "natives-linux-aarch64"), classifierJar("vector", "natives-windows-x64")),
                zipClassifiers(zip));
        try (var packaged = new ZipFile(zip.toFile());
                var scripts = packaged.getInputStream(packaged.getEntry("hello/bin/hello.bat"))) {
            var windows = new String(scripts.readAllBytes(), UTF_8);
            for (var module : List.of("natives", "media", "vector", "html")) {
                assertTrue(windows.contains("--enable-native-access=dev.goldberry." + module), windows);
            }
        }

        var host = hostClassifier();
        var runtime = project.resolve("build/runtime-probe");
        assertEquals(Set.of(classifierJar("natives", host), classifierJar("media", "natives-" + host),
                classifierJar("vector", "natives-" + host)), directoryClassifiers(runtime));

        Files.writeString(build, """

                dependencies {
                    runtimeOnly("dev.goldberry:goldberry-html:%s:natives-%s")
                }
                """.formatted(version(), host), StandardOpenOption.APPEND);
        succeeds(consumePortable(project, "probeRunClasspath").build(), ":probeRunClasspath");
        assertEquals(Set.of(classifierJar("natives", host), classifierJar("media", "natives-" + host),
                classifierJar("vector", "natives-" + host), classifierJar("html", "natives-" + host)),
                directoryClassifiers(runtime));
    }

    @Test
    @EnabledIfSystemProperty(named = PORTABLE_REPOSITORY, matches = ".+")
    void anOffHostArchiveCanBuildWithoutTheHostClassifier(@TempDir Path project) throws IOException {
        stageCounter(project, "gradle");
        var host = hostClassifier();
        var missing = classifierJar("natives", host);
        var repository = project.resolve("missing-classifier");
        copyTree(Path.of(requiredProperty(PORTABLE_REPOSITORY)), repository,
                path -> !path.getFileName().toString().equals(missing));

        var other = host.equals("windows-x64") ? "macos-aarch64" : "windows-x64";
        succeeds(consumeFrom(project, repository, "-Pgoldberry.targets=" + other, "distZip").build(), ":distZip");
        assertEquals(Set.of(classifierJar("natives", other)), zipClassifiers(archive(project, ".zip")));

        var failure = consumeFrom(project, repository, "-Pgoldberry.targets=" + host, "distZip").buildAndFail();
        assertTrue(failure.getOutput().contains(missing), failure::getOutput);
    }

    private static GradleRunner consume(Path project, String... requested) {
        return consumeFrom(project, Path.of(requiredProperty("goldberry.consumer.repository")), requested);
    }

    private static GradleRunner consumeNative(Path project, String... requested) {
        var arguments = Stream.concat(Stream.of("-PfixtureGraalvmHome=" + requiredProperty(GRAALVM_HOME)),
                Stream.of(requested)).toArray(String[]::new);
        return consume(project, arguments);
    }

    private static List<String> smokeArgs(boolean woven, String method, String color, String label) {
        return List.of(woven ? "--woven" : "--unwoven", "com.example.hello.NativeSmoke$Message",
                method, color, label, "native-smoke.txt");
    }

    private static String runOptions(List<String> args) {
        return args.stream().map(arg -> '"' + arg + '"').collect(Collectors.joining(" ", "--args=", ""));
    }

    private static String nativeProcess(Path project, List<String> args) throws IOException, InterruptedException {
        var executable = hostClassifier().startsWith("windows-") ? "hello.exe" : "hello";
        var command = Stream.concat(Stream.of(project.resolve("build/native/nativeCompile").resolve(executable).toString()),
                args.stream()).toArray(String[]::new);
        return process(project, Map.of(), command);
    }

    private static void assertCounterSmoke(String output, String registration) {
        assertTrue(output.contains("Counter smoke passed [" + registration
                + " registration, external registration, generated resource registration]"), output);
    }

    private static void replaceIn(Path file, String original, String replacement) throws IOException {
        var content = Files.readString(file);
        assertTrue(content.contains(original), () -> file + " does not contain " + original);
        Files.writeString(file, content.replace(original, replacement));
    }

    private static GradleRunner consumePortable(Path project, String... requested) {
        return consumeFrom(project, Path.of(requiredProperty(PORTABLE_REPOSITORY)), requested);
    }

    private static GradleRunner consumeFrom(Path project, Path repository, String... requested) {
        assertTrue(Files.isDirectory(repository), () -> "Maven repository does not exist: " + repository);
        var arguments = new ArrayList<>(List.of("--stacktrace",
                "-Pgoldberry.repository=" + repository.toUri(), "-Pgoldberry.version=" + version()));
        if (Boolean.getBoolean("goldberry.consumer.offline")) {
            arguments.add("--offline");
        }
        arguments.addAll(List.of(requested));
        return GradleRunner.create().withProjectDir(project.toFile())
                .withTestKitDir(gradleUserHome.toFile()).withArguments(arguments);
    }

    private static Path stageSettings(Path project, String script) throws IOException {
        var fixture = Path.of(requiredProperty("goldberry.consumer.fixture"));
        Files.copy(fixture.resolve("settings." + script), project.resolve("settings." + script));
        Files.copy(fixture.resolve("gradle.properties"), project.resolve("gradle.properties"));
        return fixture;
    }

    private static void stageCounter(Path project, String script) throws IOException {
        var fixture = stageSettings(project, script);
        Files.copy(fixture.resolve("build." + script), project.resolve("build." + script));
        copyTree(fixture.resolve("src"), project.resolve("src"));

        var wrapper = Path.of(requiredProperty("goldberry.consumer.wrapperRoot"));
        for (var launcher : List.of("gradlew", "gradlew.bat")) {
            Files.copy(wrapper.resolve(launcher), project.resolve(launcher), StandardCopyOption.COPY_ATTRIBUTES);
        }
        copyTree(wrapper.resolve("gradle/wrapper"), project.resolve("gradle/wrapper"));
    }

    private static void copyTree(Path source, Path destination) throws IOException {
        copyTree(source, destination, path -> true);
    }

    private static void copyTree(Path source, Path destination, Predicate<Path> include) throws IOException {
        try (var paths = Files.walk(source)) {
            for (var path : paths.filter(include).toList()) {
                var target = destination.resolve(source.relativize(path));
                if (Files.isDirectory(path)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(path, target);
                }
            }
        }
    }

    private static String hostClassifier() {
        return HostTarget.detect(System.getProperty("os.name"), System.getProperty("os.arch")).classifier();
    }

    private static String offHostClassifier(String host) {
        return host.equals("windows-x64") ? "macos-aarch64" : "windows-x64";
    }

    private static String commitFixture(Path project) throws IOException, InterruptedException {
        Files.writeString(project.resolve(".gitignore"), ".gradle/\nbuild/\nlauncher-*.log\n");
        process(project, Map.of(), "git", "init", "-q");
        process(project, Map.of(), "git", "add", "--all");
        process(project, Map.of(), "git", "-c", "core.hooksPath=build", "-c", "commit.gpgSign=false",
                "-c", "user.name=Goldberry Tests", "-c", "user.email=fixture@example.invalid",
                "commit", "-qm", "Counter fixture");
        return process(project, Map.of(), "git", "rev-parse", "HEAD").strip();
    }

    private static String classifierJar(String artifact, String target) {
        return "goldberry-" + artifact + "-" + version() + "-" + target + ".jar";
    }

    private static Path archive(Path project, String suffix) throws IOException {
        try (var paths = Files.list(project.resolve("build/distributions"))) {
            return paths.filter(path -> path.getFileName().toString().endsWith(suffix)).findFirst().orElseThrow();
        }
    }

    private static Set<String> zipClassifiers(Path archive) throws IOException {
        try (var zip = new ZipFile(archive.toFile())) {
            return classifiers(zip.stream().map(entry -> entry.getName()));
        }
    }

    private static Set<String> directoryClassifiers(Path directory) throws IOException {
        try (var paths = Files.list(directory)) {
            return classifiers(paths.map(Path::toString));
        }
    }

    private static Set<String> classifiers(Stream<String> paths) {
        var version = version();
        return paths.map(path -> Path.of(path).getFileName().toString())
                .filter(name -> name.endsWith(".jar"))
                .filter(name -> name.startsWith("goldberry-natives-" + version + "-")
                        || name.startsWith("goldberry-") && name.contains("-" + version + "-natives-"))
                .collect(Collectors.toSet());
    }

    private static void unpackZip(Path archive, Path destination) throws IOException {
        try (var zip = new ZipFile(archive.toFile())) {
            for (var entry : zip.stream().toList()) {
                var target = destination.resolve(entry.getName()).normalize();
                if (!target.startsWith(destination)) {
                    throw new IOException("Invalid ZIP entry: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    try (var in = zip.getInputStream(entry)) {
                        Files.copy(in, target);
                    }
                }
            }
        }
    }

    private static Path fakeExecutable(Path file, String source) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, source);
        assertTrue(file.toFile().setExecutable(true), () -> "Cannot make " + file + " executable");
        return file;
    }

    private static String process(Path project, Map<String, String> environment, String... command)
            throws IOException, InterruptedException {
        var log = Files.createTempFile(project, "launcher-", ".log");
        var processBuilder = new ProcessBuilder(command).directory(project.toFile())
                .redirectErrorStream(true).redirectOutput(log.toFile());
        for (var option : List.of("JAVA_OPTS", "HELLO_OPTS", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS")) {
            processBuilder.environment().remove(option);
        }
        processBuilder.environment().putAll(environment);
        var process = processBuilder.start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), () -> "Process timed out: " + List.of(command));
            var output = Files.readString(log);
            assertEquals(0, process.exitValue(), output);
            return output;
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private static String version() {
        var version = requiredProperty("goldberry.consumer.version");
        assertTrue(version.matches("[\\w.-]+"), () -> "Invalid Goldberry version: " + version);
        return version;
    }

    private static String requiredProperty(String name) {
        return Objects.requireNonNull(System.getProperty(name), name);
    }

    private static void succeeds(BuildResult result, String taskName) {
        var task = result.task(taskName);
        assertNotNull(task, result::getOutput);
        assertEquals(SUCCESS, task.getOutcome(), result::getOutput);
    }
}
