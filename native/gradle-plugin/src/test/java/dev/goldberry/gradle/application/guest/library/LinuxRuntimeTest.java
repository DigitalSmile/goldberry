package dev.goldberry.gradle.application.guest.library;

import static dev.goldberry.gradle.application.guest.library.ElfFileTest.executable;
import static dev.goldberry.gradle.application.guest.library.ElfFileTest.library;
import static dev.goldberry.gradle.application.guest.model.GuestTarget.LINUX_ARM64;
import static dev.goldberry.gradle.application.guest.model.GuestTarget.LINUX_X64;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

class LinuxRuntimeTest {
    private static final String LOADER = "/lib64/ld-linux-x86-64.so.2";
    @TempDir
    Path root;

    @Test
    void checksFinalLayoutAfterMovingAndRequiresTheActualAlias() throws IOException {
        var dist = Files.createDirectory(root.resolve("dist"));
        var launcher = Files.write(dist.resolve("counter"), executable(LOADER, "GLIBC_2.34").array());
        var lib = Files.createDirectory(dist.resolve("lib"));
        Files.write(lib.resolve("codec.so"), library("support.so.1", null, null, "${ORIGIN}/../support"));
        Files.writeString(lib.resolve("codec.so.sha256"), "data");
        var support = Files.createDirectory(dist.resolve("support"));
        Files.write(support.resolve("support.so.1"), library("libm.so.6", "support.so.1", null, null));
        var report = LinuxRuntime.inspect(dist, Path.of("counter"), true);
        assertTrue(report.contains("sha256=" + ArchiveFiles.sha256(launcher)));
        assertTrue(report.contains("NEEDED support.so.1 -> " + Path.of("support/support.so.1")));
        assertTrue(report.contains("SONAME support.so.1"));
        assertTrue(report.contains("NEEDED libm.so.6 -> system"));
        assertTrue(report.contains("VERNEED [GLIBC_2.34, GLIBC_2.2.5]"));
        assertFalse(report.contains(root.toString()));
        var moved = Files.move(dist, root.resolve("moved counter"));
        assertEquals(report, LinuxRuntime.inspect(moved, Path.of("counter"), true));
        Files.move(moved.resolve("support/support.so.1"), moved.resolve("support/support.so.1.2"));
        var missing = assertThrows(IOException.class, () -> LinuxRuntime.inspect(moved, Path.of("counter"), true));
        assertTrue(missing.getMessage().contains("codec.so needs support.so.1"), missing::getMessage);
    }

    @Test
    void resolvesEachDirectImportWithItsOwnRunpathBeforeRpath() throws IOException {
        var dir = Files.createDirectory(root.resolve("lib"));
        Files.write(root.resolve("a.so"), library("b.so", null, "$ORIGIN/lib", null));
        Files.write(dir.resolve("b.so"), library("c.so", null, null, null));
        Files.write(dir.resolve("c.so"), library(null, null, null, null));
        var launcher = Files.writeString(root.resolve("start"), "#!/bin/sh");
        assertThrows(IOException.class, () -> LinuxRuntime.inspect(root, launcher.getFileName(), false));
        Files.write(dir.resolve("b.so"), library("c.so", null, "$ORIGIN", "$ORIGIN/other"));
        assertThrows(IOException.class, () -> LinuxRuntime.inspect(root, launcher.getFileName(), false));
        Files.write(dir.resolve("b.so"), library("c.so", null, "$ORIGIN/other", "$ORIGIN"));
        assertTrue(LinuxRuntime.inspect(root, launcher.getFileName(), false).contains("NEEDED c.so"));
        Files.writeString(dir.resolve("c.so"), "non-ELF shadow");
        assertThrows(IOException.class, () -> LinuxRuntime.inspect(root, launcher.getFileName(), false));
    }

    @Test
    void treatsWebKitAsOptionalOnlyForThePackagedToolkitSidecar() throws IOException {
        var launcher = Files.writeString(root.resolve("start"), "#!/bin/sh").getFileName();
        var core = Files.createDirectories(root.resolve("goldberry-libs/core"));
        var optional = Files.write(core.resolve("libgoldberry-webview.so"),
                library("libwebkit2gtk-4.1.so.0", null, null, null));
        assertTrue(LinuxRuntime.inspect(root, launcher, false).contains("optional WebView system dependency"));
        Files.move(optional, root.resolve(optional.getFileName()));
        assertThrows(IOException.class, () -> LinuxRuntime.inspect(root, launcher, false));
    }

    @Test
    void rejectsUnsafeAndWorkingDirectoryDependentPaths() throws IOException {
        var support = Files.write(root.resolve("support.so"), library(null, null, null, null));
        var launcher = Files.writeString(root.resolve("start"), "#!/bin/sh").getFileName();
        for (var bad : List.of("", "/tmp", ".", "$ORIGIN:", "$ORIGIN/..", "$ORIGIN/absent/..",
                "$ORIGIN;$ORIGIN", "$ORIGIN/$LIB", "$ORIGINsuffix")) {
            Files.write(root.resolve("codec.so"), library("support.so", null, null, bad));
            assertThrows(IOException.class, () -> LinuxRuntime.inspect(root, launcher, false), bad);
        }
        Files.write(root.resolve("codec.so"), library(support.toString(), null, null, "$ORIGIN"));
        assertThrows(IOException.class, () -> LinuxRuntime.inspect(root, launcher, false));
    }

    @Test
    void checksArchitectureTypeAndInterpreterBeforeAcceptingTheNativeLauncher() throws IOException {
        var arm = executable(LOADER, "GLIBC_2.34").putShort(18, (short) 183);
        var file = root.resolve("counter");
        for (var invalid : List.of(arm.array(), executable("/tmp/ld.so", "GLIBC_2.34").array(),
                executable(LOADER, "GLIBC_2.44").array(), executable(LOADER, "GLIBCXX_3.4.36").array(),
                executable(LOADER, "CXXABI_1.3.18").array(), library(null, null, null, null), new byte[8])) {
            Files.write(file, invalid);
            assertThrows(IOException.class, () -> LinuxRuntime.inspect(root, file.getFileName(), true));
        }
    }

    @Test
    void requiresArmMachineAndInterpreterForTheLauncherAndAllItsLibraries() throws IOException {
        var app = Path.of("counter");
        var loader = "/lib/ld-linux-aarch64.so.1";
        Files.write(root.resolve(app), executable(loader, "GLIBC_2.34").putShort(18, (short) 183).array());
        var lib = library("ld-linux-aarch64.so.1", null, null, null);
        var codec = Files.write(root.resolve("codec.so"), lib);
        assertThrows(IOException.class, () -> LinuxRuntime.inspect(LINUX_ARM64, root, app, true));
        lib[18] = (byte) 183;
        Files.write(codec, lib);
        var report = LinuxRuntime.inspect(LINUX_ARM64, root, app, true);
        assertTrue(report.startsWith("linux-arm64 ELF64"));
        assertTrue(report.contains("NEEDED ld-linux-aarch64.so.1 -> system"));
        var plan = new DeclaredNativePlan(LINUX_ARM64,
                Map.of("codec", new NativeVariant(new NativeSource.Local("codec.so"), "codec.so")));
        var stage = root.resolve("stage");
        StageNativeLibraries.stage(plan, root, stage, root, Map.of(), true);
        assertTrue(Files.readString(stage.resolve(StageNativeLibraries.DESCRIPTOR)).contains("\tlinux-arm64\n"));
        Files.write(root.resolve(app), executable(LOADER, "GLIBC_2.34").putShort(18, (short) 183).array());
        assertThrows(IOException.class, () -> LinuxRuntime.inspect(LINUX_ARM64, root, app, true));
        Files.write(codec, library(null, null, null, null));
        assertThrows(IOException.class, () -> StageNativeLibraries.stage(plan, root, stage, root, Map.of(), true));
    }

    @Test
    void checksDeclaredEntriesRegardlessOfSuffixAndValidatesAllSourcesTogether() throws IOException {
        var entry = Files.write(root.resolve("codec"), library("support.so", null, null, "$ORIGIN"));
        var support = Files.write(root.resolve("support.so"), library(null, null, null, null));
        var plan = new DeclaredNativePlan(LINUX_X64, Map.of(
                "codec", new NativeVariant(new NativeSource.Local("codec"), "codec"),
                "support", new NativeVariant(new NativeSource.GuestTask(":produce", List.of(), ""), "support.so")));
        var stage = root.resolve("stage");
        StageNativeLibraries.stage(plan, root, stage, root, Map.of("support", support), true);
        for (var bytes : List.of(new byte[8], executable(LOADER, "GLIBC_2.34").array())) {
            Files.write(entry, bytes);
            assertThrows(IOException.class, () ->
                    StageNativeLibraries.stage(plan, root, stage, root, Map.of("support", support), true));
        }
        assertEquals("support.so", ElfFile.read(stage.resolve("codec")).needed().get(0));
    }
}
