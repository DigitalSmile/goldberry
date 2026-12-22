package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LinuxCrossTest {
    private static final String ELF = """
            [Requesting program interpreter: /lib/ld-linux-aarch64.so.1]
              LOAD 0x000000 0x0 0x0 0x1000 0x1000 R E 0x10000
              0x01 (NEEDED) Shared library: [libz.so.1]
              0x01 (NEEDED) Shared library: [libc.so.6]
              0x10: Name: GLIBC_2.34  Flags: none Version: 4
              0x20: Name: GLIBC_2.9  Flags: none Version: 3
            """;

    @Test
    void linuxMeasurementsTranslateWindowsLineEndingsAndPrivateJdkIncludes() {
        var code = "#include \"$JAVA_HOME/lib/svm/include/h.h\"\n#include \"other\\h.h\"\nprintf(\"%d\\n\", 1);\n";
        assertEquals(code, LinuxMeasurements.linuxSource(WindowsMeasurements.windowsSource(code)));
        assertEquals(code, LinuxMeasurements.linuxSource(code));
    }

    @Test
    void windowsGeneratorUsesNativePathsEvenInsideSystemIncludes() {
        var code = "#include <sys\\types.h>\r\n#include <sys\\utsname.h>\r\n"
                + "#include \"other\\file.h\"\r\nprintf(\"%d\\n\", 1);\r\n";
        assertEquals("#include <sys/types.h>\n#include <sys/utsname.h>\n"
                + "#include \"other\\file.h\"\nprintf(\"%d\\n\", 1);\n", LinuxMeasurements.linuxSource(code));
    }

    @Test
    void refusesAnInstalledJdkInsideOrAboveTheScratchDirectory(@TempDir Path root) throws IOException {
        var scratch = Files.createDirectory(root.resolve("work"));
        var home = Files.createDirectory(scratch.resolve("host"));
        var marker = Files.createFile(home.resolve("release"));
        assertThrows(IOException.class, () -> CrossBuilder.resetWorkspace(home, scratch));
        assertThrows(IOException.class, () -> CrossBuilder.resetWorkspace(root, scratch));
        assertTrue(Files.exists(marker));
    }

    @Test
    void x64AcceptsTheGnuHeaderAlignmentButRequiresTheX64Loader() throws IOException {
        var x64 = ELF.replace("/lib/ld-linux-aarch64.so.1", "/lib64/ld-linux-x86-64.so.2")
                .replace("0x10000", "0x1000");
        var requirements = LinuxElf.requirements(LinuxTarget.X64, x64);
        assertEquals("/lib64/ld-linux-x86-64.so.2", requirements.get("interpreter"));
        assertThrows(IOException.class, () -> LinuxElf.requirements(LinuxTarget.ARM64, x64));
        assertThrows(IOException.class, () -> LinuxElf.requirements(LinuxTarget.X64, ELF));
        assertThrows(IOException.class, () -> LinuxElf.requirements(LinuxTarget.X64, x64.replace("0x1000", "0x100")));
    }

    @Test
    void reverseBuildUsesAmd64ForGraalAndTheX64CompilerAndSubstitutions(@TempDir Path work) throws IOException {
        var x64 = LinuxTarget.of("linux-x64");
        assertEquals("linux-aarch64", x64.host());
        assertEquals("x86_64-linux-gnu-gcc", x64.driver);
        assertEquals("LinuxX64Providers.java", x64.providers);
        assertNotNull(LinuxCross.class.getResource(x64.providers));
        var args = new ArrayList<>(List.of("-cp", "platform.jar", "-o", "counter"));
        LinuxCross.options(x64, args, work, work.resolve(x64.driver));
        assertTrue(args.contains("--target=linux-amd64"));
        assertTrue(args.contains("-J-Dsvm.targetArch=amd64"));
        assertTrue(args.contains("-J--add-exports=java.base/jdk.internal.foreign.abi.x64.sysv=org.graalvm.nativeimage.foreign"));
        assertTrue(args.contains("--native-compiler-path=" + work.resolve(x64.driver)));
        assertThrows(IOException.class, () -> LinuxTarget.of("linux-amd64"));
    }

    @Test
    void recordsTheLoaderDirectLibrariesAndHighestRequiredGlibcVersion() throws IOException {
        var requirements = LinuxElf.requirements(LinuxTarget.ARM64, ELF);
        assertEquals("/lib/ld-linux-aarch64.so.1", requirements.get("interpreter"));
        assertEquals(List.of("libz.so.1", "libc.so.6"), requirements.get("needed"));
        assertEquals("2.34", requirements.get("glibc"));
    }

    @Test
    void rejectsHostOrMissingLoaderUnalignedSegmentsAndLeakedPaths() {
        for (var invalid : List.of(ELF.replace("aarch64", "x86-64"), ELF.replace("0x10000", "0x1000"),
                ELF + "(RUNPATH) [/tmp/lib]", ELF + "(RPATH) [/opt/lib]",
                ELF.replace("libz.so.1", "C:\\lib\\libz.so.1"), ELF.replace("libz.so.1", "D:libz.so.1"),
                ELF.replace("libz.so.1", "/usr/lib/libz.so.1"), ELF.replace("GLIBC_", "OTHER_"),
                ELF.replace("libc.so.6", "libc.musl.so"))) {
            assertThrows(IOException.class, () -> LinuxElf.requirements(LinuxTarget.ARM64, invalid), invalid);
        }
    }

    @Test
    void crossBuildDefersPlatformHandlesButKeepsTheirReachabilityMetadata() throws IOException {
        var args = new ArrayList<>(List.of("-cp", "classifiers.jar"));
        CrossBuilder.options(args);
        var exclude = args.indexOf("--exclude-config");
        var jars = args.get(exclude + 1);
        var config = args.get(exclude + 2);
        for (var artifact : List.of("goldberry-vector", "goldberry-natives")) {
            var prefix = "META-INF/native-image/dev.goldberry/" + artifact + "/";
            assertTrue(("build/libs/" + artifact + "-2026.4-SNAPSHOT.jar").matches(jars));
            assertTrue((prefix + "native-image.properties").matches(config));
            assertFalse((prefix + "reachability-metadata.json").matches(config));
        }
        assertFalse("goldberry-media-2026.4-SNAPSHOT.jar".matches(jars));
        assertTrue(args.contains("--initialize-at-run-time=dev.goldberry.natives,dev.goldberry.vector.thorvg"));
    }

    @Test
    void retainsApplicationArgumentsAndAddsPrivatePatches(@TempDir Path work) throws IOException {
        var args = new ArrayList<>(List.of("-cp", "platform.jar", "-o", "my app"));
        LinuxCross.options(LinuxTarget.ARM64, args, work, work.resolve("gcc"));
        assertTrue(args.contains("--target=linux-aarch64"));
        assertTrue(args.contains("-J--add-exports=java.base/jdk.internal.foreign.abi.aarch64.linux=org.graalvm.nativeimage.foreign"));
        assertTrue(args.contains("-march=compatibility"));
        assertTrue(args.contains("-J--patch-module=java.base=" + work.resolve("patch/java.base")));
        assertTrue(args.contains("platform.jar" + File.pathSeparator + work.resolve("substitutions")));
        assertEquals("my app", args.get(args.size() - 1));
        for (var name : List.of("LinuxBuilder.java", "LinuxProviders.java", "UnixBuilder.java")) {
            assertNotNull(LinuxCross.class.getResource(name), name);
        }
    }

    @Test
    void refusesConflictingCompilerFlagsBeforeTheBuild(@TempDir Path work) {
        for (var flag : List.of("--target=linux-amd64", "-march=native", "-J-Dsvm.targetArch=amd64",
                "-H:CAPCacheDir=/tmp", "-J--patch-module=java.base=other", "-H:CLibraryPath=other",
                "-H:CCompilerPath=cc", "-H:PageSize=4096", "@more", "--shared", "-H:TempDirectory=other",
                "-H:QueryCodeDir=other", "-J-Djava.security.properties=other", "-H:Path=other", "-H:Name=host")) {
            var args = new ArrayList<>(List.of("-cp", "platform.jar", flag));
            assertThrows(IOException.class, () -> LinuxCross.options(LinuxTarget.ARM64, args, work, work.resolve("gcc")), flag);
        }
        assertThrows(IOException.class, () -> LinuxCross.options(LinuxTarget.ARM64, List.of("-cp"), work, work.resolve("gcc")));
    }
}
