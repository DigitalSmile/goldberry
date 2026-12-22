package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.gradle.testfixtures.internal.ProjectBuilderImpl;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.goldberry.gradle.GoldberryPluginVersion;
import dev.goldberry.gradle.application.HostTarget;
import dev.goldberry.gradle.application.nativeimage.NativeCompile;
import dev.goldberry.gradle.application.nativeimage.NativeResourceMetadata;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

class CrossCompileTest {
    @TempDir Path root;
    private Project fixture;

    private Project newProject() {
        fixture = ProjectBuilder.builder().withProjectDir(root.toFile()).build();
        return fixture;
    }

    @AfterEach
    void releaseProjectBeforeTempDirectoryCleanup() throws IOException {
        if (fixture == null) return;
        var temp = fixture.getGradle().getGradleUserHomeDir().toPath().resolve(".tmp");
        // Resolving classifiers opens Gradle's binary result store. Windows cannot
        // delete it while the fixture owns it. ProjectBuilder has no public close.
        ProjectBuilderImpl.stop(fixture);
        // Detect leaked stores on Unix too, where deleting an open file would succeed.
        if (Files.isDirectory(temp)) {
            try (var stores = Files.newDirectoryStream(temp, "gradle*.bin")) {
                assertFalse(stores.iterator().hasNext(), "Gradle left a resolution store in " + temp);
            }
        }
    }

    @Test
    void selectsEverySupportedDirectionFromTheActualHost() {
        assertEquals(List.of(HostTarget.WINDOWS_X64, HostTarget.LINUX_AARCH64, HostTarget.LINUX_X64,
                HostTarget.MACOS_AARCH64), CrossCompile.selectTargets("linux-x64",
                List.of("windows-x64", "linux-aarch64", "linux-x64", "macos-aarch64", "windows-x64")));
        assertEquals(List.of(HostTarget.LINUX_X64, HostTarget.WINDOWS_X64, HostTarget.MACOS_AARCH64),
                CrossCompile.selectTargets("linux-aarch64",
                        List.of("linux-x64", "windows-x64", "macos-aarch64", "windows-x64")));
        assertThrows(GradleException.class, () -> CrossCompile.selectTargets("linux-aarch64",
                List.of("linux-x64", "linux-aarch64")));
        assertEquals(List.of(HostTarget.LINUX_X64, HostTarget.LINUX_AARCH64, HostTarget.WINDOWS_X64),
                CrossCompile.selectTargets("macos-aarch64",
                        List.of("linux-x64", "linux-aarch64", "windows-x64", "linux-x64")));
        assertThrows(GradleException.class, () -> CrossCompile.selectTargets("macos-aarch64",
                List.of("windows-x64", "macos-aarch64")));
        assertEquals(List.of(HostTarget.LINUX_X64, HostTarget.LINUX_AARCH64, HostTarget.MACOS_AARCH64),
                CrossCompile.selectTargets("windows-x64",
                        List.of("linux-x64", "linux-aarch64", "macos-aarch64", "linux-x64")));
        assertThrows(GradleException.class, () -> CrossCompile.selectTargets("windows-x64",
                List.of("linux-x64", "windows-x64")));
        assertThrows(GradleException.class, () -> CrossCompile.selectTargets("linux-x64", List.of()));
        assertThrows(GradleException.class, () -> CrossCompile.selectTargets("linux-x64", List.of("linux-x64", "other")));
    }

    @Test
    void eachLinuxCompilerUsesOnlyItsOwnSysroot() {
        var project = newProject();
        project.getPluginManager().apply("application");
        project.getPluginManager().apply("dev.goldberry.application");
        var tasks = project.getTasks();
        var check = tasks.named("goldberryCrossCheck", CrossInputs.class).get();
        var arm = tasks.named("goldberryCrossNativeImageLinuxAarch64", NativeCompile.class).get();
        var x64 = tasks.named("goldberryCrossNativeImageLinuxX64", NativeCompile.class).get();
        var armRoot = project.getLayout().getProjectDirectory().dir("arm");
        var x64Root = project.getLayout().getProjectDirectory().dir("x64");
        check.getLinuxArm64Sysroot().set(armRoot);
        assertFalse(x64.getLinuxSysroot().isPresent());
        check.getLinuxX64Sysroot().set(x64Root);
        assertEquals(armRoot, arm.getLinuxSysroot().get());
        assertEquals(x64Root, x64.getLinuxSysroot().get());
    }

    @Test
    void onlyChecksApplicationLibrariesForTheHostAndSelectedTarget() {
        var project = newProject();
        project.getPluginManager().apply("application");
        project.getPluginManager().apply("dev.goldberry.application");
        var extension = project.getExtensions().getByType(GoldberryWeaveExtension.class);
        extension.getNativeLibraries().runtime("codec", library -> {
            library.onlyOn("windows-x64");
            library.getVariants().windowsX64(variant -> {
                variant.from("native");
                variant.getEntryFile().set("codec.dll");
            });
        });
        var host = project.provider(() -> "linux-x64");
        var windows = CrossCompile.targets(project, host, project.provider(() -> List.of("linux-x64", "windows-x64")), extension);
        assertThrows(GradleException.class, windows::get);
        var mac = CrossCompile.targets(project, host, project.provider(() -> List.of("macos-aarch64")), extension);
        assertEquals(List.of(HostTarget.MACOS_AARCH64), mac.get());
    }

    @Test
    void reverseBuildRejectsHostLinkageAndApplicationLibraries() {
        var project = newProject();
        project.getPluginManager().apply("application");
        project.getPluginManager().apply("dev.goldberry.application");
        var extension = project.getExtensions().getByType(GoldberryWeaveExtension.class);
        var target = CrossCompile.targets(project, project.provider(() -> "linux-aarch64"),
                project.provider(() -> List.of("linux-x64")), extension);
        for (var linkage : List.of("dynamic", "static")) {
            extension.getNativeLinkage().set(linkage);
            assertThrows(GradleException.class, target::get);
        }
        extension.getNativeLinkage().set("embedded");
        assertEquals(List.of(HostTarget.LINUX_X64), target.get());
        extension.getNativeLibraries().runtime("codec", library -> {
            library.onlyOn("linux-aarch64");
            library.getVariants().linuxArm64(variant -> {
                variant.from("native");
                variant.getEntryFile().set("libcodec.so");
            });
        });
        assertThrows(GradleException.class, target::get);
    }

    @ParameterizedTest
    @CsvSource({"amd64, linux-x64, linux-aarch64", "aarch64, linux-aarch64, linux-x64",
            "amd64, linux-x64, windows-x64", "amd64, linux-x64, macos-aarch64"})
    @EnabledOnOs(OS.LINUX)
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void linuxCompilerAndMetadataUseOnlyTargetClassifiers(
            String architecture, String host, String target) throws IOException {
        var original = System.setProperty("os.arch", architecture);
        try {
            checkTargetClassifiers(host, target);
        } finally {
            System.setProperty("os.arch", original);
        }
    }

    @Test
    @EnabledOnOs(value = OS.MAC, architectures = {"arm64", "aarch64"})
    void macCompilerAndMetadataUseOnlyWindowsClassifiers() throws IOException {
        checkTargetClassifiers("macos-aarch64", "windows-x64");
    }

    @ParameterizedTest
    @CsvSource({"Windows 11, amd64, windows-x64, linux-x64",
            "Windows 11, amd64, windows-x64, linux-aarch64",
            "Windows 11, amd64, windows-x64, macos-aarch64",
            "Linux, aarch64, linux-aarch64, windows-x64",
            "Linux, aarch64, linux-aarch64, macos-aarch64"})
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void crossCompilerUsesTargetExecutableNamesAndClassifiers(String system, String architecture,
            String host, String target) throws IOException {
        var os = System.setProperty("os.name", system);
        var cpu = System.setProperty("os.arch", architecture);
        try {
            checkTargetClassifiers(host, target);
        } finally {
            System.setProperty("os.name", os);
            System.setProperty("os.arch", cpu);
        }
    }

    private void checkTargetClassifiers(String host, String target) throws IOException {
        var project = newProject();
        project.getPluginManager().apply("application");
        var module = "goldberry-natives-" + GoldberryPluginVersion.current();
        Files.createFile(root.resolve(module + ".jar"));
        var destination = Files.createFile(root.resolve(module + "-" + target + ".jar")).toFile();
        var local = Files.createFile(root.resolve(module + "-" + host + ".jar")).toFile();
        var html = Files.createFile(root.resolve("goldberry-html-1-natives-" + target + ".jar")).toFile();
        project.getPluginManager().apply("dev.goldberry.application");
        var selected = host.equals("linux-x64") ? List.of(host, target) : List.of(target);
        project.getExtensions().getByType(GoldberryWeaveExtension.class).getTargets().set(selected);
        project.getConfigurations().getByName("implementation").getDependencies().clear();
        project.getRepositories().flatDir(repo -> repo.dirs(root.toFile()));
        project.getDependencies().add("runtimeOnly", project.files(local, html));
        var tasks = project.getTasks();
        var suffix = HostTarget.parseTargets(List.of(target)).get(0).taskSuffix();
        var image = tasks.named("goldberryCrossNativeImage" + suffix, NativeCompile.class).get();
        var metadata = tasks.named("goldberryCrossResourceMetadata" + suffix, NativeResourceMetadata.class).get();
        assertEquals(target, image.getTarget().get());
        assertTrue(image.getCrossAbi().isPresent());
        assertEquals(host.equals("windows-x64"), image.getWindows().get());
        var file = image.getExecutable().get().getAsFile();
        assertEquals(target.equals("windows-x64"), file.getName().endsWith(".exe"));
        var stage = tasks.named("goldberryCrossCompile" + suffix, CrossCompile.class).get();
        assertEquals(file, stage.getExecutable().get().getAsFile());
        assertTrue(stage.getDistribution().get().getAsFile().toPath().endsWith(Path.of(target, "distribution")));
        assertEquals(Set.of(destination, html), image.getNativeClassifiers().getFiles());
        assertEquals(Set.of(destination, html), metadata.getNativeClassifiers().getFiles());
        if (selected.contains(host)) {
            var control = tasks.named("goldberryCrossNativeImageLinuxX64", NativeCompile.class).get();
            assertFalse(control.getCrossAbi().isPresent());
            assertEquals(Set.of(local), control.getNativeClassifiers().getFiles());
            assertFalse(file.equals(control.getExecutable().get().getAsFile()));
            assertFalse(metadata.getOutputDirectory().get().equals(control.getGeneratedMetadata().get()));
        }
        var nativeImage = tasks.named("nativeCompile", NativeCompile.class).get();
        assertEquals(host, nativeImage.getTarget().get());
        assertEquals(host.equals("windows-x64"), nativeImage.getExecutable().get().getAsFile().getName().endsWith(".exe"));
        assertFalse(nativeImage.getCrossAbi().isPresent());
        assertEquals(Set.of(local), nativeImage.getNativeClassifiers().getFiles());
    }

    @Test
    void rejectsMissingEntryPointObjectsAndWrongMachineEvenWithAnElfHeader() throws IOException {
        var image = root.resolve("app");
        var header = elf(62);
        assertThrows(IOException.class, () -> CrossCompile.checkImage("linux-x64", Files.write(image, header)));
        header[24] = 1;
        CrossCompile.checkImage("linux-x64", Files.write(image, header));
        assertThrows(IOException.class, () -> CrossCompile.checkImage("linux-aarch64", image));
        header[16] = 1;
        assertThrows(IOException.class, () -> CrossCompile.checkImage("linux-x64", Files.write(image, header)));
        header[16] = 3;
        header[18] = (byte) 183;
        CrossCompile.checkImage("linux-aarch64", Files.write(image, header));
        assertThrows(IOException.class, () -> CrossCompile.checkImage("linux-x64", image));
    }

    @ParameterizedTest
    @CsvSource({"linux-x64, 62, 183", "linux-aarch64, 183, 62"})
    void checksTheCorePathAndSharedLibraryArchitectureAsSeenByJdk25(String target, int machine, int wrong)
            throws IOException {
        var jar = root.resolve("classifier.jar");
        var classifiers = List.of(jar.toFile());
        var core = "dev/goldberry/natives/" + target + "/libgoldberry.so";
        var manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MULTI_RELEASE, "true");
        for (var path : List.of(core, core.replace(target, "wrong"), core.replace("goldberry.so", "other.so"))) {
            try (var zip = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
                zip.putNextEntry(new JarEntry(path));
                zip.write(elf(path.equals(core) ? wrong : machine));
            }
            assertThrows(IOException.class, () -> CrossCompile.checkTargetLibraries(target, classifiers));
        }
        try (var zip = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            zip.putNextEntry(new JarEntry(core));
            zip.write(elf(wrong));
            zip.putNextEntry(new JarEntry("META-INF/versions/25/" + core));
            zip.write(elf(machine));
        }
        CrossCompile.checkTargetLibraries(target, classifiers);
    }

    private static byte[] elf(int machine) {
        var header = new byte[64];
        System.arraycopy(new byte[]{127, 'E', 'L', 'F', 2, 1}, 0, header, 0, 6);
        header[16] = 3;
        header[18] = (byte) machine;
        return header;
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = {"amd64", "x86_64"})
    @Timeout(value = 2, unit = TimeUnit.MINUTES)
    void preflightStopsBeforeTheApplicationAndNeverSchedulesHostedBuilds() throws IOException {
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'counter'");
        Files.writeString(root.resolve("build.gradle"), """
                plugins { id 'application'; id 'dev.goldberry.application' }
                // Configuration-cache serialization resolves these even when preflight fails.
                ["implementation", "goldberryWeaver", "goldberryHostNatives", "goldberryDistributionNatives"].each {
                    configurations.getByName(it).dependencies.clear()
                }
                goldberry.graalvmHome = layout.projectDirectory.dir('missing')
                if (project.hasProperty("dynamic")) goldberry.nativeLinkage = "dynamic"
                if (project.hasProperty("codec")) goldberry.nativeLibraries {
                    runtime("codec") {
                        onlyOn("linux-x64")
                        variants { linuxX64 { from("native"); entryFile = "libcodec.so" } }
                    }
                }
                tasks.named("nativeCompile") { throw new GradleException("Unexpected host fallback") }
                tasks.named("goldberryBuildTargets") { throw new GradleException("Unexpected hosted fallback") }
                """);
        var runner = GradleRunner.create().withPluginClasspath().withProjectDir(root.toFile());
        for (var unsupported : List.of("-Pdynamic", "-Pcodec")) {
            var result = runner.withArguments("goldberryCrossCompile", "--offline", "-Pgoldberry.targets=linux-aarch64",
                    unsupported).buildAndFail();
            assertTrue(result.getOutput().contains("requires embedded linkage"), result::getOutput);
            assertFalse(result.getOutput().contains(":compileJava"), result::getOutput);
        }
        for (var target : List.of("linux-x64,windows-x64", "linux-x64", "linux-aarch64", "windows-x64", "macos-aarch64")) {
            var result = runner.withArguments("goldberryCrossCompile", "--offline", "--configuration-cache",
                            "-Pgoldberry.targets=" + target)
                    .buildAndFail();
            assertTrue(result.getOutput().contains("Install GraalVM CE 25+"), result::getOutput);
            if (target.contains("windows-x64")) {
                assertTrue(result.getOutput().contains("-Pgoldberry.windowsCrt"), result::getOutput);
                assertTrue(result.getOutput().contains("-Pgoldberry.windowsSdk"), result::getOutput);
            }
            assertFalse(result.getOutput().contains(":compileJava"), result::getOutput);
            assertFalse(result.getOutput().contains(":goldberryStageNativeResources"), result::getOutput);
            assertFalse(result.getOutput().contains(":goldberryCrossNativeImage"), result::getOutput);
        }
        var continued = runner.withArguments("goldberryCrossCompile", "--offline", "--continue",
                "-Pgoldberry.targets=linux-x64").buildAndFail();
        assertTrue(continued.getOutput().contains("Install GraalVM CE 25+"), continued::getOutput);
        assertFalse(continued.getOutput().contains(":goldberryCrossNativeImage"), continued::getOutput);
    }
}
