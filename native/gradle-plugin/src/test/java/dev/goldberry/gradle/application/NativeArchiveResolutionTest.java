package dev.goldberry.gradle.application;

import static org.gradle.testkit.runner.TaskOutcome.SUCCESS;
import static org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.gradle.api.GradleException;
import org.gradle.testfixtures.ProjectBuilder;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.goldberry.gradle.GoldberryPluginVersion;
import dev.goldberry.gradle.application.archive.ResolveNativeLibraries;

class NativeArchiveResolutionTest {
    private static final String VERSION = GoldberryPluginVersion.current();
    private static final String TASK = "goldberryResolveNativeLibraries";

    @ParameterizedTest
    @CsvSource({"dynamic", "static"})
    @EnabledOnOs(OS.LINUX)
    @EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64")
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void hostBuildUsesVerifiedLibrariesWithoutEmbeddingClassifiers(String linkage, @TempDir Path project)
            throws Exception {
        repository(project.resolve("repo"), "linux-x64");
        Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'consumer'");
        Files.writeString(project.resolve("build.gradle"), """
                plugins {
                    id 'application'
                    id 'dev.goldberry.application'
                }
                repositories { maven { url = uri('repo') } }
                dependencies { implementation 'dev.goldberry:goldberry-camera:%s' }
                application {
                    mainModule = 'demo'
                    mainClass = 'demo.Main'
                }
                goldberry {
                    compiler {
                        nativeLinkage = '%s'
                        graalvmHome = layout.projectDirectory.dir('tools')
                        targets = ['windows-x64']
                    }
                }
                tasks.named('goldberryNativeResourceMetadata') { applicationJar = file('woven.jar') }
                tasks.named('nativeCompile') { modulePath.setFrom(files('woven.jar')) }
                """.formatted(VERSION, linkage));
        try (var jar = new ZipOutputStream(Files.newOutputStream(project.resolve("woven.jar")))) {
            entry(jar, "demo/style.css", ".example {}");
        }
        var compiler = Files.createDirectories(project.resolve("tools/bin")).resolve("native-image");
        Files.writeString(project.resolve("tools/release"), "JAVA_VERSION=\"25\"\n");
        var installed = project.resolve("build/native/nativeCompile/goldberry-libs");
        var dynamic = linkage.equals("dynamic");
        if (!dynamic) {
            Files.writeString(Files.createDirectories(installed.resolve("core")).resolve("libgoldberry.so"), "old");
            var javac = Files.writeString(compiler.resolveSibling("javac"), """
                    #!/bin/sh
                    printf '%s\\n' "$@" >> "${0%/*}/javac.args"
                    """);
            assertTrue(javac.toFile().setExecutable(true));
        }
        Files.writeString(compiler, """
                #!/bin/sh
                set -eu
                printf '%%s\\n' "$@" > compiler.args
                while [ "$1" != "-o" ]; do shift; done
                cat > "$2" <<'APP'
                #!/bin/sh
                test %s "${0%%/*}/goldberry-libs/core/libgoldberry.so"
                APP
                chmod +x "$2"
                """.formatted(dynamic ? "-f" : "! -f"));
        assertTrue(compiler.toFile().setExecutable(true));
        var zip = archive(Files.createDirectories(project.resolve("archives")), VERSION, linkage);
        var pin = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(zip)));
        Files.writeString(project.resolve("SHA256SUMS"), pin + "  " + zip.getFileName() + "\n");
        var runner = GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath()
                .withArguments("--offline", "--configuration-cache", "-Pgoldberry.nativeArchives=archives",
                        "-Pgoldberry.nativeChecksums=SHA256SUMS", "nativeRun");
        var built = runner.build();
        assertEquals(SUCCESS, built.task(":goldberryResolveHostLibraries").getOutcome());
        var args = Files.readAllLines(project.resolve("compiler.args"));
        assertTrue(args.contains("--initialize-at-build-time=dev.goldberry.natives.packaging.NativeDirectory"));
        assertEquals(UP_TO_DATE, runner.build().task(":nativeCompile").getOutcome());
        if (!dynamic) {
            var javac = Files.readAllLines(compiler.resolveSibling("javac.args"));
            assertTrue(javac.contains("org.graalvm.nativeimage"));
            assertTrue(javac.stream().anyMatch(arg -> arg.endsWith("CORE.java")));
            assertTrue(javac.stream().anyMatch(arg -> arg.endsWith("MEDIA.java")));
            assertTrue(args.contains("-cp"));
            assertEquals(javac.get(javac.indexOf("-d") + 1), args.get(args.indexOf("-cp") + 1));
            var inputs = project.resolve("build/goldberry/host-libraries/linux-x64/static");
            assertTrue(args.contains("-Dgoldberry.staticLibraries=" + inputs));
            var link = "-H:NativeLinkerOption=" + inputs;
            assertTrue(args.contains(link + "/core/libgoldberry.a"));
            assertTrue(args.contains(link + "/media/libgoldberry-media.a"));
            assertFalse(args.contains(link + "/html/libgoldberry_litehtml.a"));
            assertFalse(args.contains(link + "/core/libgoldberry-webview.a"));
            assertFalse(Files.exists(installed));
            return;
        }
        assertTrue(args.contains("-Dgoldberry.dynamicLibraries=true"));
        assertFalse(args.contains("-cp"));
        var layout = installed.resolve("media/media-layout.properties");
        assertEquals("abi=3\n", Files.readString(layout));
        assertFalse(Files.exists(installed.resolve("html")));
        Files.delete(layout);
        assertEquals(SUCCESS, runner.build().task(":nativeCompile").getOutcome());
        assertTrue(Files.isRegularFile(layout));
    }

    @Test
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void rejectsStaticWindowsHostBeforeLookingForAnArchive(@TempDir Path project) throws IOException {
        Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'windows'");
        Files.writeString(project.resolve("build.gradle"), """
                plugins { id 'dev.goldberry.application' }
                goldberry { compiler { nativeLinkage = 'static' } }
                dev.goldberry.gradle.application.archive.ResolveNativeLibraries.register(project,
                    providers.provider { 'windows-x64' }, providers.provider { ['core'] }, '2026.4', true)
                """);
        var failure = GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath()
                .withArguments("--offline", "goldberryResolveHostLibraries").buildAndFail();
        assertTrue(failure.getOutput().contains("MSVC-compatible"), failure::getOutput);
    }

    @ParameterizedTest
    @CsvSource({"gradle, windows-x64, false", "gradle.kts, linux-x64, true"})
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void resolvesTransitiveMediaAndOnlyTheRequestedHtmlClassifier(
            String script, String htmlTarget, boolean includeHtml, @TempDir Path project) throws Exception {
        repository(project.resolve("repo"), htmlTarget);
        Files.writeString(project.resolve("settings." + script), "rootProject.name = \"consumer\"");
        Files.writeString(project.resolve("build." + script), """
                plugins {
                    id("application")
                    id("dev.goldberry.application")
                }
                repositories { maven { url = uri("repo") } }
                dependencies {
                    implementation("dev.goldberry:goldberry-camera:%1$s")
                    implementation("dev.goldberry:goldberry-html:%1$s")
                    runtimeOnly("dev.goldberry:goldberry-html:%1$s:natives-%2$s")
                }
                """.formatted(VERSION, htmlTarget));
        var archive = archive(Files.createDirectories(project.resolve("archives")), VERSION);
        var hash = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(archive));
        var checksums = Files.createDirectories(project.resolve("trusted")).resolve("SHA256SUMS");
        Files.writeString(checksums, HexFormat.of().formatHex(hash) + "  " + archive.getFileName() + "\n");

        var runner = GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath()
                .withArguments("--offline", "--configuration-cache", "-Pgoldberry.targets=linux-x64",
                        "-Pgoldberry.nativeArchives=archives", "-Pgoldberry.nativeChecksums=trusted/SHA256SUMS",
                        TASK, "--linkage=dynamic");
        var first = runner.build();
        assertEquals(SUCCESS, first.task(":" + TASK).getOutcome(), first::getOutput);
        var output = project.resolve("build/goldberry/native-libraries/linux-x64/dynamic");
        assertEquals("core", Files.readString(output.resolve("core/libgoldberry.so")));
        assertEquals("media", Files.readString(output.resolve("media/libgoldberry-media.so")));
        assertEquals("abi=3\n", Files.readString(output.resolve("media/media-layout.properties")));
        assertEquals(includeHtml, Files.exists(output.resolve("html/libgoldberry_litehtml.so")));

        var repeated = runner.build();
        assertTrue(repeated.getOutput().contains("Reusing configuration cache"), repeated::getOutput);
        assertEquals(UP_TO_DATE, repeated.task(":" + TASK).getOutcome(), repeated::getOutput);

        Files.writeString(checksums, "0".repeat(64) + "  " + archive.getFileName() + "\n");
        var failed = runner.buildAndFail();
        assertTrue(failed.getOutput().contains("SHA-256 mismatch"), failed::getOutput);
        assertFalse(Files.exists(output));
    }

    @Test
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void offlineReleaseUsesTheVerifiedZipEvenWithoutTaskOutputs(@TempDir Path project) throws Exception {
        Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'offline'");
        // Isolate only the archive cache. On Windows the TestKit daemon locks files in its home beyond teardown.
        Files.writeString(project.resolve("build.gradle"), """
                plugins { id 'dev.goldberry.application' apply false }
                dev.goldberry.gradle.application.archive.ResolveNativeLibraries.register(project,
                    providers.provider { 'linux-x64' }, providers.provider { ['core'] }, '2026.4', false)
                tasks.named('goldberryResolveNativeLibraries') {
                    archiveCache = layout.projectDirectory.dir('archive-cache')
                }
                """);
        var zip = archive(project, "2026.4");
        var pin = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(zip)));
        Files.writeString(project.resolve("SHA256SUMS"), pin + "  " + zip.getFileName() + "\n");
        var runner = GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath()
                .withArguments("--offline", "--configuration-cache", "--no-build-cache",
                        "-Pgoldberry.nativeChecksums=SHA256SUMS", TASK, "--linkage=dynamic");
        var miss = runner.buildAndFail();
        assertTrue(miss.getOutput().contains("No cached ZIP"), miss::getOutput);
        assertTrue(miss.getOutput().contains(zip.getFileName().toString()), miss::getOutput);
        var cache = Files.createDirectories(project.resolve("archive-cache").resolve(pin));
        Files.move(zip, cache.resolve(zip.getFileName()));
        var hit = runner.build();
        assertTrue(hit.getOutput().contains("Verified cached archive"), hit::getOutput);
        var output = project.resolve("build/goldberry/native-libraries/linux-x64/dynamic");
        assertEquals("core", Files.readString(output.resolve("core/libgoldberry.so")));
        assertFalse(Files.exists(output.resolve("media")));
    }

    @Test
    void protectsInputsFromOutputCleanup(@TempDir Path directory) throws IOException {
        var project = ProjectBuilder.builder().withProjectDir(directory.toFile()).build();
        project.getPluginManager().apply("dev.goldberry.application");
        assertFalse(project.getTasks().getNames().contains(TASK));
        project.getPluginManager().apply("application");
        var task = project.getTasks().named(TASK, ResolveNativeLibraries.class).get();
        task.getLinkage().set("dynamic");
        var output = task.getOutputDirectory().get().getAsFile().toPath();
        var checksums = Files.writeString(Files.createDirectories(output).resolve("SHA256SUMS"), "keep");
        task.getArchive().set(archive(directory, VERSION).toFile());
        task.getChecksums().set(checksums.toFile());
        var failure = assertThrows(GradleException.class, task::resolve);
        assertTrue(failure.getMessage().contains("outside"), failure::getMessage);
        assertEquals("keep", Files.readString(checksums));
    }

    private static void repository(Path repo, String htmlTarget) throws IOException {
        var media = """
                <dependencies><dependency>
                    <groupId>dev.goldberry</groupId><artifactId>goldberry-media</artifactId><version>%s</version>
                </dependency></dependencies>
                """.formatted(VERSION);
        for (var module : List.of("bom", "camera", "media", "html")) {
            var id = "goldberry-" + module;
            var directory = Files.createDirectories(repo.resolve("dev/goldberry").resolve(id).resolve(VERSION));
            var name = id + "-" + VERSION;
            Files.writeString(directory.resolve(name + ".pom"), """
                    <project>
                        <modelVersion>4.0.0</modelVersion>
                        <groupId>dev.goldberry</groupId><artifactId>%s</artifactId><version>%s</version>
                        <packaging>%s</packaging>
                        %s
                    </project>
                    """.formatted(id, VERSION, module.equals("bom") ? "pom" : "jar", module.equals("camera") ? media : ""));
            if (!module.equals("bom")) {
                try (var jar = new ZipOutputStream(Files.newOutputStream(directory.resolve(name + ".jar")))) {
                    jar.finish();
                }
            }
            if (module.equals("html")) {
                Files.copy(directory.resolve(name + ".jar"), directory.resolve(name + "-natives-" + htmlTarget + ".jar"));
            }
        }
    }

    private static Path archive(Path directory, String version) throws IOException {
        return archive(directory, version, "dynamic");
    }

    private static Path archive(Path directory, String version, String linkage) throws IOException {
        var file = directory.resolve("goldberry-" + version + "-linux-x64-" + linkage + ".zip");
        var suffix = linkage.equals("dynamic") ? ".so" : ".a";
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            entry(zip, "manifest.properties", """
                    schema=1
                    version=%s
                    target=linux-x64
                    linkage=%s
                    modules=core,media,html
                    core.abi=30
                    webview.abi=9
                    media.abi=3
                    html.abi=1
                    toolchain=gcc
                    systemLibraries=libc
                    """.formatted(version, linkage));
            entry(zip, "core/libgoldberry" + suffix, "core");
            entry(zip, "core/libgoldberry-webview" + suffix, "webview");
            entry(zip, "media/libgoldberry-media" + suffix, "media");
            entry(zip, "media/media-layout.properties", "abi=3\n");
            entry(zip, "html/libgoldberry_litehtml" + suffix, "html");
            entry(zip, "notices/NOTICE", "notice");
        }
        return file;
    }

    private static void entry(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
