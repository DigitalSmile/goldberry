package dev.goldberry.gradle.application.guest.dependencies;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.GoldberryPluginVersion;

class GuestRepositoryTest {
    @TempDir
    Path root;

    @Test
    void rejectsTraversalAndMissingArtifacts() throws IOException {
        var source = Files.writeString(root.resolve("input.jar"), "jar");
        var escaped = new GuestRepository(Map.of("../escape", source.toFile()), Map.of());
        assertThrows(IOException.class, () -> GuestRepository.stage(escaped, root.resolve("repo")));
        assertFalse(Files.exists(root.resolve("escape")));
        var missing = new GuestRepository(Map.of("codec.jar", root.resolve("missing").toFile()), Map.of());
        assertThrows(IOException.class, () -> GuestRepository.stage(missing, root.resolve("another")));
    }

    @Test
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void mirrorsOnlyExternalModulesWithScopesConstraintsAndClassifiers() throws IOException {
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'demo'; include 'shared'");
        var shared = Files.createDirectory(root.resolve("shared"));
        Files.writeString(shared.resolve("build.gradle"), """
                plugins { id 'java' }
                tasks.named('jar') { doFirst { throw new GradleException('host producer ran') } }
                """);
        Files.writeString(root.resolve("secret.properties"), "never copy this");
        var classpath = GradleRunner.create().withPluginClasspath().getPluginClasspath();
        Files.writeString(root.resolve("classpath"), classpath.stream()
                .map(File::getAbsolutePath).collect(Collectors.joining("\n")));
        Files.writeString(root.resolve("build.gradle"), """
                import dev.goldberry.gradle.application.guest.dependencies.GuestRepository
                import dev.goldberry.gradle.application.guest.model.*
                buildscript { dependencies { classpath files(file('classpath').readLines()) } }
                apply plugin: 'dev.goldberry.application'
                repositories {
                    maven {
                        url = uri(providers.gradleProperty('repo').orElse('upstream').get())
                        metadataSources { mavenPom(); artifact() }
                    }
                }
                configurations { goldberryHostNatives }
                dependencies {
                    implementation project(':shared')
                    implementation files('secret.properties')
                    implementation 'org.example:app:1'
                    testImplementation platform('org.example:bom:1')
                    testImplementation 'org.example:tests'
                    testRuntimeOnly 'org.example:launcher:1'
                    goldberryHostNatives 'org.example:app:1:linux-x64'
                }
                goldberry.nativeLibraries {
                    runtime('codec') {
                        variants {
                            linuxX64 { fromModule('org.example:codec:1:linux-x64@zip'); entryFile = 'codec.so' }
                        }
                    }
                }
                abstract class Mirror extends DefaultTask {
                    @Internal abstract Property<GuestRepository> getRepository()
                    @Internal abstract DirectoryProperty getDestination()
                    @TaskAction void write() {
                        GuestRepository.stage(repository.get(), destination.get().asFile.toPath())
                    }
                }
                tasks.register('mirror', Mirror) {
                    def target = GuestTarget.LINUX_X64
                    def plan = goldberry.nativeLibraries.plan(target, layout.projectDirectory).map {
                        new GuestPlan(1, ':', new GuestProfile(target, GuestProfile.DEFAULT_GRAALVM), EmulationPolicy.ALLOW, it)
                    }
                    def automatic = providers.gradleProperty('custom').map { false }.orElse(true)
                    repository.set(GuestRepository.files(project, plan, automatic))
                    destination.set(layout.projectDirectory.dir('mirror'))
                }
                tasks.register('consume') {
                    doLast {
                        def names = { config -> config.files.collect { it.name } }
                        assert !names(configurations.compileClasspath).contains('runtime-1.jar')
                        assert names(configurations.runtimeClasspath).contains('runtime-1.jar')
                        assert names(configurations.testRuntimeClasspath).containsAll(['tests-1.jar', 'launcher-1.jar'])
                        assert names(configurations.goldberryHostNatives).contains('app-1-linux-x64.jar')
                        def codec = dependencies.create('org.example:codec:1:linux-x64@zip')
                        assert configurations.detachedConfiguration(codec).singleFile.text == 'classifier'
                    }
                }
                """);
        var runner = GradleRunner.create().withProjectDir(root.toFile());
        runner.withArguments("--offline", "--configuration-cache", "-Pcustom", "mirror").build();
        var mirror = root.resolve("mirror");
        Files.delete(mirror);
        var version = GoldberryPluginVersion.current();
        var weaver = Files.createDirectories(root.resolve("upstream/dev/goldberry/goldberry-weaver/" + version));
        Files.writeString(weaver.resolve("goldberry-weaver-" + version + ".jar"), "weaver");
        module("app", "<dependencies>" + dependency("runtime", "<scope>runtime</scope>") + "</dependencies>");
        module("runtime", "");
        module("bom", "<packaging>pom</packaging><dependencyManagement><dependencies>"
                + dependency("tests", "") + "</dependencies></dependencyManagement>");
        module("tests", "");
        module("launcher", "");
        module("codec", "");
        var example = root.resolve("upstream/org/example");
        Files.writeString(example.resolve("app/1/app-1-linux-x64.jar"), "linux");
        Files.writeString(example.resolve("app/1/app-1-windows-x64.jar"), "windows");
        Files.writeString(example.resolve("codec/1/codec-1-linux-x64.zip"), "classifier");
        var first = runner.withArguments("--offline", "--configuration-cache", "mirror").build();
        assertEquals(1, first.getTasks().size());
        Files.move(mirror, root.resolve("previous"));
        var second = runner.build();
        assertTrue(second.getOutput().contains("Reusing configuration cache"), second::getOutput);
        assertEquals("classifier", Files.readString(mirror.resolve("org/example/codec/1/codec-1-linux-x64.zip")));
        assertFalse(Files.exists(mirror.resolve("org/example/app/1/app-1-windows-x64.jar")));
        assertFalse(Files.exists(mirror.resolve("secret.properties")));
        assertEquals("weaver", Files.readString(mirror.resolve(root.resolve("upstream").relativize(weaver))
                .resolve("goldberry-weaver-" + version + ".jar")));
        runner.withArguments("--offline", "-Prepo=mirror", "consume").build();
    }

    private void module(String name, String body) throws IOException {
        var path = Files.createDirectories(root.resolve("upstream/org/example/" + name + "/1"));
        Files.writeString(path.resolve(name + "-1.pom"), "<project><modelVersion>4.0.0</modelVersion>"
                + "<groupId>org.example</groupId><artifactId>" + name + "</artifactId><version>1</version>"
                + body + "</project>");
        Files.writeString(path.resolve(name + "-1.jar"), "unused by compiler");
    }

    private static String dependency(String name, String scope) {
        return "<dependency><groupId>org.example</groupId><artifactId>" + name
                + "</artifactId><version>1</version>" + scope + "</dependency>";
    }
}
