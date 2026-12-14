package dev.goldberry.gradle.application.packaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.gradle.api.GradleException;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InstallerFormatTest {
    @ParameterizedTest
    @CsvSource({"linux-x64,nativePackageDeb,deb", "linux-aarch64,nativePackageDeb,deb",
            "windows-x64,nativePackageMsi,msi", "macos-aarch64,nativePackageDmg,dmg"})
    void selectsOnlyTheCurrentHost(String target, String name, String suffix, @TempDir Path directory) throws IOException {
        // Exercise directory aliases even on hosts without Windows short names.
        var root = directory.resolve(".");
        var project = ProjectBuilder.builder().withProjectDir(root.toFile()).build();
        var options = project.getObjects().newInstance(NativePackagingOptions.class);
        var executable = suffix.equals("msi") ? "counter.exe" : "counter";
        NativePackageTask.register(project, options, project.provider(() -> target), project.provider(() -> executable),
                project.provider(() -> "embedded"), project.getLayout().getBuildDirectory().dir("staged"));

        var tasks = project.getTasks();
        var packages = tasks.getByName("nativePackage");
        var build = tasks.named(name, NativePackageTask.Build.class).get();
        assertEquals(Set.of(build), packages.getTaskDependencies().getDependencies(packages));
        var staged = Files.createDirectories(root.resolve("build/staged"));
        assertTrue(Files.isSameFile(staged, build.getDistribution().get().getAsFile().toPath()));
        var format = build.getFormat().get();
        assertEquals(suffix, format.extension());
        assertEquals(format, tasks.named("nativeVerify", NativePackageTask.Verify.class).get().getFormat().get());
        var metadata = new PackageMetadata("Counter", "com.example.counter", "1.2.0", "Example", target, executable, null);
        var installer = format.installer(metadata, options);
        switch (suffix) {
            case "msi" -> assertInstanceOf(WindowsInstaller.class, installer);
            case "dmg" -> assertInstanceOf(MacInstaller.class, installer);
            case "deb" -> assertInstanceOf(DebianPackage.class, installer);
            default -> throw new AssertionError(suffix);
        }
    }

    @Test
    void requiresSignableCodeForDeveloperId() {
        var options = ProjectBuilder.builder().build().getObjects().newInstance(NativePackagingOptions.class);
        options.getMacos().getFormats().set(List.of("dmg"));
        options.getMacos().getSigning().set(true);
        var error = assertThrows(GradleException.class, () ->
                InstallerFormat.DMG.requireHost("macos-aarch64", options, "embedded"));
        assertTrue(error.getMessage().contains("nativeLinkage"));
        InstallerFormat.DMG.requireHost("macos-aarch64", options, "dynamic");
        InstallerFormat.DMG.requireHost("macos-aarch64", options, "static");
    }
}
