package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class WindowsCrossTest {
    @Test
    void keepsTheApplicationEntryPointAndAddsWindowsPatches(@TempDir Path root) throws IOException {
        var work = root.resolve("local tools");
        var app = List.of("--module-path", "app.jar", "--module", "sample/sample.Main", "-cp", "libraries.jar");
        var image = WindowsCross.options(work, app, List.of("--add-modules=jdk.crypto.mscapi"));
        assertEquals("sample/sample.Main", image.get(image.indexOf("--module") + 1));
        assertEquals("libraries.jar" + File.pathSeparator + work.resolve("substitutions"), image.get(image.indexOf("-cp") + 1));
        assertTrue(image.contains("--target=windows-amd64"));
        assertTrue(image.contains("-J-Dsvm.targetArch=amd64"));
        assertTrue(image.contains("-J--add-exports=java.base/jdk.internal.foreign.abi.x64.windows=org.graalvm.nativeimage.foreign"));
        assertTrue(image.contains("--initialize-at-run-time=java.net.DefaultInterface"));
        assertTrue(image.contains("-J--add-modules=jdk.crypto.mscapi"));
        assertTrue(image.contains("-J--patch-module=org.graalvm.nativeimage.objectfile=" + work.resolve("patch/objectfile")));
        assertTrue(image.contains("--features=dev.goldberry.prototype.windows.WindowsFeature"));
        for (var name : List.of("UnixBuilder", "WindowsBuilder", "WindowsBuilderTest", "WindowsFeature",
                "WindowsProviders", "WindowsObject", "WindowsImage")) {
            assertNotNull(WindowsCross.class.getResource(name + ".java"), name);
        }
    }

    @Test
    @EnabledOnOs(value = {OS.MAC, OS.LINUX}, architectures = {"arm64", "aarch64"})
    @Timeout(value = 2, unit = TimeUnit.MINUTES)
    void missingMicrosoftArchivesStopArm64BuildsBeforePreparationAndWeaving(@TempDir Path root) throws IOException {
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'windows-probe'");
        Files.writeString(root.resolve("build.gradle"), """
                plugins { id 'application'; id 'dev.goldberry.application' }
                ["implementation", "goldberryWeaver", "goldberryHostNatives", "goldberryDistributionNatives"].each {
                    configurations.getByName(it).dependencies.clear()
                }
                goldberry.graalvmHome = layout.projectDirectory.dir('missing-jdk')
                """);
        var failure = GradleRunner.create().withProjectDir(root.toFile()).withPluginClasspath()
                .withArguments("--offline", "--configuration-cache", "goldberryCrossCompile",
                        "-Pgoldberry.targets=windows-x64").buildAndFail();
        assertEquals(TaskOutcome.FAILED, failure.task(":goldberryCrossCheck").getOutcome());
        assertTrue(failure.getOutput().contains("-Pgoldberry.windowsCrt"), failure::getOutput);
        assertTrue(failure.getOutput().contains("-Pgoldberry.windowsSdk"), failure::getOutput);
        assertFalse(failure.getOutput().contains("Sysroot"), failure::getOutput);
        assertNull(failure.task(":goldberryCrossPrepare"));
        assertNull(failure.task(":compileJava"));
    }

    @Test
    void rejectsUnpinnedMicrosoftInputsBeforeExtraction(@TempDir Path root) throws IOException {
        var archive = Files.writeString(root.resolve("wrong.vsix"), "not a CRT archive");
        var problem = assertThrows(IOException.class, () -> WindowsCross.checkLibraries(archive, root.resolve("sdk")));
        assertTrue(problem.getMessage().contains("CRT.x64.Store"));
    }

    @Test
    void acceptsOnlyTheSameImportUnderTheAlternateCase(@TempDir Path root) throws IOException {
        var library = Files.writeString(root.resolve("msvcrt.lib"), "CRT");
        var alias = root.resolve("MSVCRT.lib");
        // On Linux the first call creates a hard link. APFS may resolve the alias immediately.
        WindowsCross.importAlias(library, alias);
        WindowsCross.importAlias(library, alias);
        assertTrue(Files.isSameFile(library, alias));
        var conflict = Files.writeString(root.resolve("other.lib"), "other");
        assertThrows(IOException.class, () -> WindowsCross.importAlias(library, conflict));
        assertEquals("other", Files.readString(conflict));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void rejectsSymbolicLinksEvenWhenTheyResolveToTheImport(@TempDir Path root) throws IOException {
        var library = Files.createFile(root.resolve("msvcrt.lib"));
        var alias = Files.createSymbolicLink(root.resolve("link.lib"), library.getFileName());
        assertThrows(IOException.class, () -> WindowsCross.importAlias(library, alias));
    }

    @Test
    void requiresExactlyOneObjectAndLinksAgainstTheWindowsJdk(@TempDir Path work) throws IOException {
        assertThrows(IOException.class, () -> WindowsCross.object(work));
        var dir = Files.createDirectory(work.resolve("SVM-1234"));
        assertThrows(IOException.class, () -> WindowsCross.object(work));
        var object = Files.createFile(dir.resolve("application.obj"));
        assertEquals(object, WindowsCross.object(work));
        var libs = work.resolve("import libraries");
        var target = work.resolve("target");
        var exe = work.resolve("app.exe");
        var link = WindowsCross.link(object, target, libs, exe);
        assertEquals("lld-link", link.get(0));
        assertTrue(link.containsAll(List.of("/machine:x64", "/nodefaultlib:libcmt", "/nodefaultlib:LIBCMT",
                "/libpath:" + libs, "/out:" + exe, object.toString(), "msvcrt.lib", "ws2_32.lib", "crypt32.lib",
                "psapi.lib", target.resolve("lib/static/windows-amd64/management.lib").toString(),
                target.resolve("lib/static/windows-amd64/management_ext.lib").toString(),
                target.resolve("lib/static/windows-amd64/sunmscapi.lib").toString())));
        Files.createDirectory(work.resolve("SVM-5678"));
        assertThrows(IOException.class, () -> WindowsCross.object(work));
    }

    @Test
    void rejectsMissingApplicationOrNativeResources(@TempDir Path work) throws IOException {
        var args = List.of("-H:ConfigurationFileDirectories=" + work);
        var report = work.resolve("embedded-resources.json");
        Files.writeString(work.resolve("reachability-metadata.json"), """
                {"resources":[{"glob":"app.kdl","module":"demo"},{"glob":"goldberry.dll"},{"glob":"*.css"}]}
                """);
        Files.writeString(report, """
                [{"name":"app.kdl","entries":[{}]},{"name":"goldberry.dll","entries":[{}]}]
                """);
        WindowsCross.verifyResources(args, report);
        for (var name : List.of("app.kdl", "goldberry.dll")) {
            var original = Files.readString(report);
            Files.writeString(report, original.replace(name + "\"", name + "\",\"is_missing\":true"));
            var problem = assertThrows(IOException.class, () -> WindowsCross.verifyResources(args, report));
            assertTrue(problem.getMessage().contains(name));
            Files.writeString(report, original);
        }
    }

    @Test
    void fingerprintsWindowsQueriesUsingTargetLineEndingsAndIncludePaths() {
        assertEquals("#include \"$JAVA_HOME/include\\win32\\a.h\"\r\nx/y\r\n",
                WindowsMeasurements.windowsSource("#include \"$JAVA_HOME/include/win32/a.h\"\nx/y\n"));
    }
}
