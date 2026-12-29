package dev.goldberry.gradle.application.nativeimage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.gradle.api.GradleException;
import org.gradle.testfixtures.ProjectBuilder;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

class NativeApplicationTasksTest {

    @Test
    void registersNativeTasksForDesktopApplicationsOnly(@TempDir Path directory) {
        var project = ProjectBuilder.builder().withProjectDir(directory.toFile()).build();
        project.getPluginManager().apply("dev.goldberry.application");
        assertNull(project.getTasks().findByName("nativeCompile"));
        var packaging = List.of("nativeDistribution", "nativePackage", "nativePackageDeb", "nativePackageMsi",
                "nativePackageDmg", "nativeVerify",
                "goldberryPackageTargets");
        assertTrue(packaging.stream().noneMatch(project.getTasks().getNames()::contains));
        project.getPluginManager().apply("application");
        assertTrue(project.getTasks().getNames().containsAll(packaging));
        assertInstanceOf(NativeCompile.class, project.getTasks().getByName("nativeCompile"));
        var extension = project.getExtensions().getByType(GoldberryWeaveExtension.class);
        assertEquals("graalvm", extension.getCompiler().getType().get());
        assertEquals("embedded", extension.getCompiler().getNativeLinkage().get());
        assertFalse(project.getTasks().getNames().stream().anyMatch(name -> name.startsWith("goldberryCross")));
        assertEquals(List.of("deb"), extension.getPackaging().getLinux().getFormats().get());
        assertEquals(List.of("msi"), extension.getPackaging().getWindows().getFormats().get());
        assertEquals(List.of("dmg"), extension.getPackaging().getMacos().getFormats().get());
        assertFalse(extension.getPackaging().getMacos().getNotarization().get());
        extension.getPackaging().getMacos().getSigning().set(true);
        assertTrue(extension.getPackaging().getMacos().getNotarization().get());
        assertFalse(extension.getPackaging().getLinux().getSigning().get());
        var compile = project.getTasks().named("nativeCompile", NativeCompile.class).get();
        assertFalse(compile.getDynamicLibraries().isPresent());
        assertFalse(compile.getStaticLibraries().isPresent());
        var run = project.getTasks().named("nativeRun", NativeRun.class).get();
        run.setArgs("--smoke \"Pressed 1 time\"");
        assertEquals(List.of("--smoke", "Pressed 1 time"), run.getApplicationArguments().get());
        assertTrue(run.getTaskDependencies().getDependencies(run).stream()
                .anyMatch(task -> task.getName().equals("nativeCompile")));
        assertTrue(project.getTasks().getNames().contains("nativeImageMetadata"));
    }

    @Test
    void rejectsUnavailableCompilerDuringConfiguration(@TempDir Path project) throws IOException {
        Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'demo'");
        Files.writeString(project.resolve("build.gradle"), """
                plugins { id 'application'; id 'dev.goldberry.application' }
                goldberry { compiler { type = 'internal' } }
                """);
        var result = GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath()
                .withArguments("--offline", "help").buildAndFail();
        assertTrue(result.getOutput().contains("Unsupported goldberry.compiler.type 'internal'. Use 'graalvm'."),
                result::getOutput);
    }

    @Test
    void keepsClassifierJarsSeparateFromTheirJavaModules() {
        assertEquals("linux-x64", NativeApplicationTasks.classifierTarget(
                new File("goldberry-natives-2026.4-SNAPSHOT-linux-x64.jar")));
        assertEquals("macos-aarch64", NativeApplicationTasks.classifierTarget(
                new File("goldberry-html-2026.4-20261207.134045-1-natives-macos-aarch64.jar")));
        assertEquals("windows-x64", NativeApplicationTasks.classifierTarget(
                new File("goldberry-vector-natives-2026.4-SNAPSHOT-windows-x64.jar")));
        assertNull(NativeApplicationTasks.classifierTarget(new File("goldberry-html-2026.4-SNAPSHOT.jar")));
        assertNull(NativeApplicationTasks.classifierTarget(new File("another-library-1.0-linux-x64.jar")));
    }

    @Test
    void linksOnlyTheHostsDesktopDependencies() {
        var options = new ArrayList<String>();
        StaticLink.addSystemLibraries(options, "linux-aarch64");
        assertTrue(options.contains("-H:NativeLinkerOption=-lstdc++"));
        assertTrue(options.contains("-H:NativeLinkerOption=-lrt"));
        assertFalse(options.toString().contains("gtk"));
        options.clear();
        StaticLink.addSystemLibraries(options, "macos-aarch64");
        assertFalse(options.contains("-H:NativeLinkerOption=-lrt"));
        assertTrue(options.contains("-H:NativeLinkerOption=-lc++"));
        assertTrue(options.contains("-H:NativeLinkerOption=Cocoa"));
        assertFalse(options.toString().contains("WebKit"));
        assertThrows(GradleException.class, () -> StaticLink.addSystemLibraries(options, "windows-x64"));
    }

    @Test
    void collectsExplicitMetadataInputs() {
        assertEquals(List.of("config one", "config two", "reflection.json"), NativeCompile.metadataPaths(List.of(
                "-Ob", "-H:ConfigurationFileDirectories=config one,config two",
                "-H:ReflectionConfigurationFiles=reflection.json", "-H:ConfigurationResourceRoots=metadata")));
    }

    @Test
    void checksTheSelectedGraalVmForJdk25(@TempDir Path home) throws IOException {
        var tool = Files.createDirectories(home.resolve("bin")).resolve("native-image.cmd");
        Files.createFile(tool);
        var release = home.resolve("release");
        Files.writeString(release, "JAVA_VERSION=\"24.0.2\"\n");
        assertThrows(GradleException.class, () -> GraalVm.nativeImage(home.toFile(), true));
        Files.writeString(release, "JAVA_VERSION=\"25.0.5.1\"\n");
        assertEquals(tool.toFile(), GraalVm.nativeImage(home.toFile(), true).executable());
    }
}
