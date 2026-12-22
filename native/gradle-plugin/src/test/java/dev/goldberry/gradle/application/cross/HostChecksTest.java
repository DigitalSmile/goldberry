package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HostChecksTest {
    private static final String RELEASE = """
            IMPLEMENTOR="GraalVM Community"
            JAVA_VERSION="25.0.4"
            JAVA_RUNTIME_VERSION="25.0.4+7-jvmci-25.2-b20"
            GRAALVM_VERSION="25.2.4"
            SOURCE=".:git:c881a75fb557+ compiler:b8108f6b4f51 substratevm:b8108f6b4f51"
            OS_NAME="Linux"
            OS_ARCH="x86_64"
            """;

    @Test
    void recognizesTheInitialCeBannerWithoutMatchingPatchOrInnovationReleases() {
        assertTrue(HostChecks.reportsCe("GraalVM CE 25+37.1", "25.0.0"));
        assertTrue(HostChecks.reportsCe("GraalVM CE 25.6.5.1+2.1", "25.6.5.1"));
        assertFalse(HostChecks.reportsCe("GraalVM CE 25+37.1", "25.0.1"));
        assertFalse(HostChecks.reportsCe("GraalVM CE 25.1.3+1.1", "25.0.0"));
        assertFalse(HostChecks.reportsCe("Oracle GraalVM 25+37.1", "25.0.0"));
    }

    @Test
    void requiresHostCommunityEditionAndRejectsMissingEvidence(@TempDir Path home) throws IOException {
        var release = home.resolve("release");
        Files.writeString(release, RELEASE.replace("25.", "26."));
        assertEquals("26.2.4", HostChecks.release(home, "linux-x64").getProperty("GRAALVM_VERSION"));
        assertThrows(IOException.class, () -> HostChecks.release(home, "linux-aarch64"));
        for (var invalid : List.of(RELEASE.replace("GraalVM Community", "Oracle Corporation"),
                RELEASE.replace("25.0.4", "24.0.4"), RELEASE.replace("25.2.4", "24.2.4"),
                RELEASE.replace("25.2.4", "25junk"), RELEASE.replace("SOURCE", "OTHER"))) {
            Files.writeString(release, invalid);
            assertThrows(IOException.class, () -> HostChecks.release(home, "linux-x64"));
        }
    }

    @ParameterizedTest
    @CsvSource({"linux-x64, Linux, x86_64", "linux-aarch64, Linux, aarch64", "macos-aarch64, Mac OS X, aarch64"})
    void preparingWindowsInputsDoesNotRequireTheLinker(String host, String os, String arch,
            @TempDir Path home) throws Exception {
        Files.writeString(home.resolve("release"), RELEASE.replace("Linux", os).replace("x86_64", arch));
        var failures = HostChecks.check(home, host, List.of("windows-x64"), true);
        assertEquals(3, failures.size());
        assertTrue(failures.get(0).contains(home.resolve("bin/java").toString()));
        assertTrue(failures.get(1).contains(home.resolve("bin/javac").toString()));
        assertTrue(failures.get(2).contains(home.resolve("bin/native-image").toString()));
        assertTrue(failures.stream().allMatch(message -> message.contains("GRAALVM_HOME")));
    }

    @Test
    void linuxArmWindowsPreflightRequiresBothMicrosoftArchives(@TempDir Path home) throws Exception {
        var failures = HostChecks.check(home, "linux-aarch64", List.of("windows-x64"), false);
        assertTrue(failures.stream().anyMatch(message -> message.contains("linux-aarch64")
                && message.contains("goldberry.windowsCrt") && message.contains("goldberry.windowsSdk")));
    }

    @Test
    void windowsPreparationNeedsNoLinkersOrSysroots(@TempDir Path home) throws Exception {
        var targets = List.of("linux-x64", "linux-aarch64", "macos-aarch64");
        var prepare = HostChecks.check(home, "windows-x64", targets, true);
        assertEquals(1, prepare.size());
        assertTrue(prepare.get(0).contains("windows-x64 JDK"));
        var check = HostChecks.check(home, "windows-x64", targets, false);
        assertTrue(check.stream().anyMatch(line -> line.contains("native-image.exe")));
        assertTrue(check.stream().anyMatch(line -> line.contains("goldberry.linuxX64Sysroot")));
        assertTrue(check.stream().anyMatch(line -> line.contains("goldberry.linuxArm64Sysroot")));
    }

    @Test
    void reportsTheCompilerErrorAfterTracingWithoutLeakingCredentials() {
        var trace = ". /target/usr/include/stdio.h\n";
        var missing = "probe.c:2:10: fatal error: 'zlib.h' file not found";
        assertEquals(missing, HostChecks.diagnostic(trace + missing + "\n1 error generated."));
        assertEquals("[redacted]", HostChecks.diagnostic(trace + "ld.lld: error: token=example"));
        var cause = "> java.lang.IllegalArgumentException: Unsupported PECoff machine type: aarch64";
        assertEquals(cause, HostChecks.diagnostic("==========\nThe build process encountered an unexpected error:\n\n"
                + cause + "\nSee error report"));
        assertEquals("[redacted]", HostChecks.diagnostic("==========\nError: token=example"));
        assertEquals("missing tool", HostChecks.diagnostic("missing tool\nusage"));
    }

    @Test
    void darwinRequiresActualFlagsEvenWhenTheVersionMatches() throws IOException {
        var options = """
                  -arch <arch>
                  -platform_version <platform> <min_version> <sdk_version>
                  -exported_symbols_list <path>
                  -Z
                  -ignore_auto_link
                  -fatal_warnings
                  -S
                  -dead_strip
                  -dead_strip_dylibs
                  -fixup_chains
                  -adhoc_codesign
                """;
        HostChecks.verifyDarwin("LLD 21.1.8", options);
        var failure = assertThrows(IOException.class,
                () -> HostChecks.verifyDarwin("LLD 21.1.8", "  --version (also see -arch)"));
        assertTrue(failure.getMessage().contains("-arch"));
        assertTrue(failure.getMessage().contains("-adhoc_codesign"));
        assertThrows(IOException.class, () -> HostChecks.verifyDarwin("GNU ld", options));
    }

    @Test
    void detectsHostOutputOnACrossLinkAndRejectsObjectsAndBadHeaders() {
        var elf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        elf.putInt(0x464c457f).put((byte) 2).put((byte) 1).putShort(16, (short) 3).putShort(18, (short) 62);
        assertTrue(HostChecks.matches("linux-x64", elf.array()));
        assertFalse(HostChecks.matches("linux-aarch64", elf.array()));
        elf.putShort(18, (short) 183);
        assertTrue(HostChecks.matches("linux-aarch64", elf.array()));
        elf.putShort(16, (short) 1);
        assertFalse(HostChecks.matches("linux-aarch64", elf.array()));
        var mach = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        mach.putInt(0xfeedfacf).putInt(0x0100000c).putInt(12, 2);
        assertTrue(HostChecks.matches("macos-aarch64", mach.array()));
        assertFalse(HostChecks.matches("macos-aarch64", mach.array(), true));
        mach.putInt(12, 6);
        assertTrue(HostChecks.matches("macos-aarch64", mach.array(), true));
        assertFalse(HostChecks.matches("macos-aarch64", mach.array()));
        var pe = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN);
        pe.putShort((short) 0x5a4d).putInt(60, 64).putInt(64, 0x4550).putShort(68, (short) 0x8664)
                .putShort(88, (short) 0x20b);
        assertTrue(HostChecks.matches("windows-x64", pe.array()));
        assertFalse(HostChecks.matches("windows-x64", pe.array(), true));
        pe.putShort(86, (short) 0x2000);
        assertTrue(HostChecks.matches("windows-x64", pe.array(), true));
        assertFalse(HostChecks.matches("windows-x64", pe.array()));
        pe.putInt(60, Integer.MAX_VALUE);
        assertFalse(HostChecks.matches("windows-x64", pe.array()));
        assertFalse(HostChecks.matches("windows-x64", new byte[1]));
    }
}
