package dev.goldberry.gradle.application.guest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.gradle.api.GradleException;
import org.gradle.api.provider.Property;
import org.gradle.testfixtures.ProjectBuilder;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.jvm.toolchain.JavaToolchainService;
import org.junit.jupiter.api.Test;

import dev.goldberry.gradle.application.GoldberryApplicationPlugin;
import dev.goldberry.gradle.application.nativeimage.NativeCompile;
import dev.goldberry.gradle.application.nativeimage.NativeRun;

class NativeBuildToolsTest {
    @Test
    void classpathPresenceAloneLeavesHostTasksInPlace() {
        var project = ProjectBuilder.builder().build();
        project.getPlugins().apply(GoldberryApplicationPlugin.class);
        project.getPlugins().apply("application");
        var tasks = project.getTasks();
        assertFalse(project.getPluginManager().hasPlugin(NativeBuildTools.ID));
        tasks.named("nativeCompile", NativeCompile.class);
        tasks.named("nativeRun", NativeRun.class);
        tasks.named("nativeDistribution");
    }

    @Test
    void retainsAppliedNativeTasksAndWiresWeavingWithoutHostPackaging() {
        var project = ProjectBuilder.builder().build();
        project.getPlugins().apply("application");
        project.getPlugins().apply(NativeBuildTools.ID);
        var tasks = project.getTasks();
        var compile = tasks.getByName("nativeCompile");
        var run = tasks.getByName("nativeRun");
        var nativeTests = tasks.getByName("nativeTestCompile");
        project.getPlugins().apply(GoldberryApplicationPlugin.class);
        assertSame(compile, tasks.getByName("nativeCompile"));
        assertSame(run, tasks.getByName("nativeRun"));
        assertSame(nativeTests, tasks.getByName("nativeTestCompile"));
        assertTrue(compile.getDependsOn().contains("weaveModels"));
        assertTrue(nativeTests.getDependsOn().containsAll(List.of("weaveModels", "weaveTestModels")));
        assertTrue(tasks.getNames().containsAll(List.of("nativeTest", "goldberryDoctor", "distZip", "run")));
        assertFalse(tasks.getNames().contains("goldberryNativeApplicationJar"));
        assertFalse(tasks.getNames().contains("nativeDistribution"));
    }

    @Test
    void rejectsTasksWithoutNativeOptions() {
        var task = ProjectBuilder.builder().build().getTasks().register("nativeCompile").get();
        var error = assertThrows(GradleException.class, () -> NativeBuildTools.checkLauncher(task, Path.of("jdk")));
        assertTrue(error.getMessage().contains("options provider on :nativeCompile"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void checksAnExplicitLauncherWithoutChangingTheSelection() throws ReflectiveOperationException {
        var project = ProjectBuilder.builder().build();
        project.getPlugins().apply("application");
        project.getPlugins().apply(NativeBuildTools.ID);
        var task = project.getTasks().getByName("nativeCompile");
        var options = ((Property<?>) task.property("options")).get();
        var property = (Property<JavaLauncher>) options.getClass().getMethod("getJavaLauncher").invoke(options);
        var launcher = project.getExtensions().getByType(JavaToolchainService.class)
                .launcherFor(spec -> spec.getLanguageVersion().set(JavaLanguageVersion.of(25))).get();
        property.set(launcher);
        NativeBuildTools.checkLauncher(task, launcher.getMetadata().getInstallationPath().getAsFile().toPath());
        assertThrows(GradleException.class, () -> NativeBuildTools.checkLauncher(task, Path.of("other")));
        assertSame(launcher, property.get());
    }

    @Test
    void rejectsUnknownPluginInsteadOfGuessingFromTaskNames() {
        var error = assertThrows(GradleException.class,
                () -> NativeBuildTools.release(ClassLoader.getPlatformClassLoader()));
        assertTrue(error.getMessage().contains(NativeBuildTools.VERSION));
    }

    @Test
    void namesBothVersionsWhenAnIncompatiblePluginWasApplied() {
        var error = assertThrows(GradleException.class, () -> NativeBuildTools.requireVersion("0.10.6"));
        assertTrue(error.getMessage().contains("0.10.6"));
        assertTrue(error.getMessage().contains(NativeBuildTools.VERSION));
    }
}
