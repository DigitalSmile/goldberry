package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class MacLinuxLinkTest {
    @Test
    @EnabledOnOs(value = OS.MAC, architectures = {"arm64", "aarch64"})
    @Timeout(value = 2, unit = TimeUnit.MINUTES)
    void missingSysrootStopsTheBuildBeforePreparationAndWeaving(@TempDir Path project) throws IOException {
        Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'linux-probe'");
        Files.writeString(project.resolve("build.gradle"), """
                plugins { id 'application'; id 'dev.goldberry.application' }
                ["implementation", "goldberryWeaver", "goldberryHostNatives", "goldberryDistributionNatives"].each {
                    configurations.getByName(it).dependencies.clear()
                }
                goldberry.graalvmHome = layout.projectDirectory.dir('missing-jdk')
                """);
        var runner = GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath()
                .withArguments("--offline", "--configuration-cache", "goldberryCrossCompile",
                        "-Pgoldberry.targets=linux-aarch64", "-Pgoldberry.linuxArm64Sysroot=missing-sysroot");
        var failure = runner.buildAndFail();
        assertEquals(TaskOutcome.FAILED, failure.task(":goldberryCrossCheck").getOutcome());
        assertTrue(failure.getOutput().contains("Invalid sysroot"), failure::getOutput);
        assertTrue(failure.getOutput().contains("missing-sysroot"), failure::getOutput);
        assertFalse(failure.getOutput().contains(":goldberryCrossPrepare"), failure::getOutput);
        assertFalse(failure.getOutput().contains(":compileJava"), failure::getOutput);
    }

    @Test
    void preparingTheTargetJdkAloneDoesNotRequireTheLinuxSysroot(@TempDir Path home) throws Exception {
        // The missing JDK is common to both checks. Only the explicit preflight needs a sysroot.
        var targets = List.of("linux-aarch64");
        var prepare = HostChecks.check(home, "macos-aarch64", targets, true);
        var check = HostChecks.check(home, "macos-aarch64", targets, false);
        assertEquals(prepare.size() + 1, check.size());
        assertTrue(check.get(check.size() - 1).contains("-Pgoldberry.linuxArm64Sysroot"));
    }

    @Test
    void selectsLinuxToolsAndKeepsDarwinPathsOutOfTheBuilder(@TempDir Path work) throws IOException {
        var compiler = work.resolve("Apple tools/clang");
        var sysroot = work.resolve("Ubuntu ARM64");
        var args = new ArrayList<>(List.of("-cp", "linux.jar", "-o", "hello"));
        MacLinuxLink.options(args, work, compiler, sysroot);
        for (var option : List.of("--target=linux-aarch64", "-J-Dsvm.targetName=Linux",
                "--native-compiler-path=" + compiler, "--native-compiler-options=--target=aarch64-linux-gnu",
                "--native-compiler-options=--sysroot=" + sysroot, "-H:NativeLinkerOption=-fuse-ld=lld",
                "-H:CLibraryPath=" + work.resolve("host/lib/svm/clibraries/linux-aarch64/glibc"),
                "-J--patch-module=org.graalvm.nativeimage.objectfile=" + work.resolve("patch/objectfile"),
                "-J--patch-module=jdk.sctp=" + work.resolve("patch/jdk.sctp"))) {
            assertTrue(args.contains(option), option);
        }
        assertFalse(args.stream().anyMatch(arg -> arg.startsWith("-J-Dos.name=")));
        assertEquals("hello", args.get(args.size() - 1));
        var environment = new HashMap<>(Map.of("SDKROOT", "MacOSX.sdk", "CPATH", "/mac/headers",
                "LIBRARY_PATH", "/mac/lib", "PATH", "/some/bin"));
        MacLinuxLink.clearHostPaths(environment);
        assertEquals(Map.of("PATH", "/some/bin"), environment);
    }

    @Test
    void packsTheMacBuilderAndDisallowsToolchainOverrides(@TempDir Path work) {
        for (var name : List.of("MacLinuxBuilder.java", "MacLinuxProviders.java", "mac-linux/FileDispatcherImpl.java",
                "mac-linux/DefaultSelectorProvider.java", "mac-linux/DefaultFileSystemProvider.java")) {
            assertNotNull(LinuxCross.class.getResource(name), name);
        }
        for (var option : List.of("--native-compiler-options=--sysroot=/", "-H:CCompilerOption=-arch",
                "-H:NativeLinkerOption=-fuse-ld=ld", "--target=darwin-aarch64", "-J--patch-module=java.base=other")) {
            var args = new ArrayList<>(List.of("-cp", "linux.jar", option));
            assertThrows(IOException.class, () -> MacLinuxLink.options(args, work, work.resolve("clang"), work));
        }
    }

    @Test
    void requiresBothTargetHeadersAndAllowsClangBuiltins(@TempDir Path work) throws IOException {
        var root = Files.createDirectory(work.resolve("ARM64 root")).toRealPath();
        var builtin = Files.createDirectory(work.resolve("clang")).toRealPath();
        var headers = ". " + Files.createFile(root.resolve("stdio.h")) + "\n.. "
                + Files.createFile(builtin.resolve("stddef.h")) + "\n";
        var complete = headers + ". " + Files.createFile(root.resolve("zlib.h"));
        MacLinuxLink.checkHeaders(root, builtin, complete);
        assertThrows(IOException.class, () -> MacLinuxLink.checkHeaders(root, builtin, headers));
        var host = Files.createFile(work.resolve("host.h"));
        assertThrows(IOException.class, () -> MacLinuxLink.checkHeaders(root, builtin, complete + "\n... " + host));
    }

    @Test
    void requiresLldAndChecksEveryLinkedFile(@TempDir Path work) throws IOException {
        var root = Files.createDirectory(work.resolve("target")).toRealPath();
        var library = Files.createFile(root.resolve("libz.so"));
        var trace = "LLD 21.1.8 (compatible with GNU linkers)\nprobe.o\n" + library + "\n";
        MacLinuxLink.checkTrace(root, trace);
        var host = Files.createFile(work.resolve("libgcc.a"));
        for (var invalid : List.of(trace.replace("LLD", "GNU ld"), trace.replace("probe.o", "other.o"),
                trace + host, "LLD 21.1.8\nprobe.o\n", "")) {
            assertThrows(IOException.class, () -> MacLinuxLink.checkTrace(root, invalid), invalid);
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void rejectsLinksEscapingTheSysroot(@TempDir Path work) throws IOException {
        var root = Files.createDirectory(work.resolve("root")).toRealPath();
        var alias = Files.createSymbolicLink(root.resolve("libc.so.6"), Files.createFile(work.resolve("host")));
        assertThrows(IOException.class, () -> MacLinuxLink.checkTrace(root, "LLD 21.1.8\nprobe.o\n" + alias));
    }

    @Test
    void requiresDynamicZlibForTheProbeOnly() throws IOException {
        MacLinuxLink.checkLibraries(Map.of("needed", List.of("libz.so.1", "libc.so.6")));
        assertThrows(IOException.class, () -> MacLinuxLink.checkLibraries(Map.of("needed", List.of("libc.so.6"))));
    }
}
