package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

class AbiProbeTest {
    @TempDir Path work;
    private Path home;
    private Path output;

    @BeforeEach
    void prepare() throws IOException {
        home = work.resolve("CE home");
        output = work.resolve("out/abi.zip");
        Files.createDirectories(home.resolve("jmods"));
        Files.writeString(home.resolve("release"), "CE");
        for (var name : List.of("java.base", "java.prefs", "jdk.net")) {
            Files.writeString(home.resolve("jmods/" + name + ".jmod"), name);
        }
        Files.createDirectory(work.resolve("queries"));
        Files.createDirectory(work.resolve("cache"));
        for (var name : List.of("BuiltinDirectives", "JNIHeaderDirectives", "PosixDirectives")) {
            var key = "NativeCodeInfo:" + name + ":ConstantInfo:EXAMPLE:PropertyInfo:value=";
            Files.writeString(work.resolve("queries/" + name + ".c"),
                    "#include \"" + home.toString().replace('\\', '/') + "/include/jni.h\"\n"
                            + ("printf(\"" + key + "%lX\\n\", 1);\n").repeat(2));
            Files.writeString(work.resolve("cache/" + name + ".cap"), (key + "1\r").repeat(2));
        }
    }

    @Test
    void exportsOnlyMeasurementsAndChecksumsAndIgnoresTheInstallationPath() throws IOException {
        Files.writeString(work.resolve("cache/private.log"), "private");
        Files.writeString(work.resolve("queries/ContainerLibraryDirectives.c"), "int main() { return 0; }");
        Files.createFile(work.resolve("cache/ContainerLibraryDirectives.cap"));
        AbiProbe.export(home, "linux-x64", "25.1.3", work, output);
        var digest = ArchiveFiles.sha256(output);
        try (var zip = new ZipFile(output.toFile())) {
            assertEquals(List.of("BuiltinDirectives.cap", "ContainerLibraryDirectives.cap", "JNIHeaderDirectives.cap",
                    "PosixDirectives.cap", "SHA256SUMS", "QUERIES.sha256", "TARGET.sha256"),
                    zip.stream().map(entry -> entry.getName()).toList());
            assertTrue(text(zip, "SHA256SUMS").contains(ArchiveFiles.checksum(work.resolve("cache/PosixDirectives.cap"))));
            assertTrue(text(zip, "TARGET.sha256").contains(ArchiveFiles.sha256(home.resolve("jmods/java.base.jmod"))
                    + "  jmods/java.base.jmod\n"));
            var c = Files.readString(work.resolve("queries/BuiltinDirectives.c"))
                    .replace(home.toString().replace('\\', '/'), "$JAVA_HOME");
            assertTrue(text(zip, "QUERIES.sha256").contains(
                    Catalog.digest(c.getBytes(StandardCharsets.UTF_8)) + "  BuiltinDirectives.cap\n"));
        }
        home = Files.move(home, work.resolve("relocated"));
        try (var files = Files.newDirectoryStream(work.resolve("queries"))) {
            for (var query : files) {
                Files.writeString(query, Files.readString(query).replace("CE home", "relocated"));
            }
        }
        AbiProbe.export(home, "linux-x64", "25.1.3", work, output);
        assertEquals(digest, ArchiveFiles.sha256(output));
    }

    @Test
    void missingOrConflictingMeasurementsCannotReplaceAPreviousExport() throws IOException {
        AbiProbe.export(home, "linux-x64", "25.1.3", work, output);
        var original = ArchiveFiles.sha256(output);
        var file = work.resolve("cache/PosixDirectives.cap");
        var row = Files.readString(file).lines().findFirst().orElseThrow() + "\r";
        for (var invalid : List.of(row, row.repeat(3), row + row.replace("=1", "=A"), row + "unmeasured\r")) {
            Files.writeString(file, invalid);
            assertThrows(IOException.class, () -> AbiProbe.export(home, "linux-x64", "25.1.3", work, output));
            assertEquals(original, ArchiveFiles.sha256(output));
        }
    }

    private void prepareDarwinInputs() throws IOException {
        var keys = List.of("ConstantInfo:MAP_JIT:PropertyInfo:value", "StructInfo:struct___darwin_mcontext64:size");
        var code = new StringBuilder();
        var values = new StringBuilder();
        for (var key : keys) {
            var name = "NativeCodeInfo:PosixDirectives:" + key + "=";
            code.append("printf(\"").append(name).append("%lX\\n\", 1);\n");
            values.append(name).append("1\n");
        }
        Files.writeString(work.resolve("queries/PosixDirectives.c"), code);
        Files.writeString(work.resolve("cache/PosixDirectives.cap"), values);
        var library = "lib/static/darwin-aarch64/libjava.a";
        try (var files = AbiProbe.class.getResourceAsStream("/target-files.txt")) {
            for (var file : new String(files.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
                if (!file.endsWith(".symbols") || file.equals(library + ".symbols")) {
                    Files.createDirectories(home.resolve(file).getParent());
                    Files.writeString(home.resolve(file), file);
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"25.0.0", "25.0.1", "25.0.2"})
    void legacyDarwinUsesPosixMeasurementsWithoutInventingASeparateDirective(String version) throws IOException {
        prepareDarwinInputs();
        AbiProbe.export(home, "macos-aarch64", version, work, output);
        try (var zip = new ZipFile(output.toFile())) {
            assertTrue(text(zip, "PosixDirectives.cap").contains("MAP_JIT"));
            assertNull(zip.getEntry("DarwinDirectives.cap"));
            assertFalse(text(zip, "QUERIES.sha256").contains("DarwinDirectives"));
        }
        Files.createFile(work.resolve("queries/DarwinDirectives.c"));
        assertThrows(IOException.class, () -> AbiProbe.export(home, "macos-aarch64", version, work, output));
    }

    @ParameterizedTest
    @ValueSource(strings = {"MAP_JIT", "struct___darwin_mcontext64"})
    void legacyDarwinRequiresBothPlatformMeasurements(String marker) throws IOException {
        prepareDarwinInputs();
        for (var file : List.of(work.resolve("queries/PosixDirectives.c"), work.resolve("cache/PosixDirectives.cap"))) {
            Files.writeString(file, Files.readString(file).replace(marker, "OTHER"));
        }
        var failure = assertThrows(IOException.class,
                () -> AbiProbe.export(home, "macos-aarch64", "25.0.2", work, output));
        assertTrue(failure.getMessage().contains("Missing Darwin POSIX measurements"));
    }

    @Test
    void darwinFingerprintsAvailableSymbolListsAndAlwaysRequiresTheirLibraries() throws IOException {
        prepareDarwinInputs();
        assertThrows(IOException.class, () -> AbiProbe.export(home, "macos-aarch64", "25.1.3", work, output));
        Files.createFile(work.resolve("queries/DarwinDirectives.c"));
        Files.createFile(work.resolve("cache/DarwinDirectives.cap"));
        var library = "lib/static/darwin-aarch64/libjava.a";
        AbiProbe.export(home, "macos-aarch64", "25.1.3", work, output);
        try (var zip = new ZipFile(output.toFile())) {
            var inputs = text(zip, "TARGET.sha256");
            assertTrue(inputs.contains("  " + library + "\n"));
            assertTrue(inputs.contains("  lib/libnet.dylib\n"));
            assertTrue(inputs.contains("  lib/libmanagement_ext.dylib\n"));
            assertTrue(inputs.contains("  lib/static/darwin-aarch64/libmanagement_ext.a\n"));
            assertEquals(List.of(library + ".symbols"), inputs.lines().filter(line -> line.endsWith(".symbols"))
                    .map(line -> line.split("  ")[1]).toList());
        }
        Files.delete(home.resolve(library));
        assertThrows(IOException.class, () -> AbiProbe.export(home, "macos-aarch64", "25.1.3", work, output));
    }

    @Test
    void requiresTheActualPlatformAndMatchingQuerySet() throws IOException {
        assertThrows(IOException.class, () -> AbiProbe.export(home, "windows-x64", "25.1.3", work, output));
        Files.createFile(work.resolve("queries/DarwinDirectives.c"));
        assertThrows(IOException.class, () -> AbiProbe.export(home, "linux-aarch64", "25.1.3", work, output));
        Files.createFile(work.resolve("cache/DarwinDirectives.cap"));
        assertThrows(IOException.class, () -> AbiProbe.export(home, "macos-aarch64", "25.1.3", work, output));
        Files.createFile(work.resolve("cache/unsafe.cap"));
        assertThrows(IOException.class, () -> AbiProbe.export(home, "linux-aarch64", "25.1.3", work, output));
    }

    @Nested
    class LinuxArm64 {
        private Path queries;
        private Path cache;
        private Path host;

        @BeforeEach
        void export() throws IOException {
            queries = work.resolve("queries");
            cache = work.resolve("checked");
            host = Files.createDirectory(work.resolve("builder"));
            var name = "AArch64LibCHelperDirectives";
            var key = "NativeCodeInfo:" + name + ":StructInfo:CPUFeatures:";
            Files.writeString(queries.resolve(name + ".c"), "printf(\"" + key + "a=%lX\\n\", 1);\n"
                    + "printf(\"" + key + "b=%lX\\n\", 2);\n");
            Files.writeString(work.resolve("cache/" + name + ".cap"), key + "a=1\r" + key + "b=2\r");
            Files.writeString(queries.resolve("ContainerLibraryDirectives.c"), "int main() { return 0; }");
            Files.createFile(work.resolve("cache/ContainerLibraryDirectives.cap"));
            AbiProbe.export(home, "linux-aarch64", "25.6.5.1", work, output);
            try (var files = Files.list(queries)) {
                for (var path : files.toList()) {
                    Files.writeString(path, Files.readString(path).replace("CE home", "builder"));
                }
            }
        }

        private void verify() throws IOException {
            LinuxMeasurements.verify(LinuxTarget.ARM64, output, queries, host, home, cache);
        }

        @Test
        void rejectsMixedPlatformQueriesBeforeReadingTheAbi() throws IOException {
            Files.createFile(queries.resolve("AMD64LibCHelperDirectives.c"));
            Files.createFile(queries.resolve("WindowsDirectives.c"));
            assertTrue(assertThrows(IOException.class, this::verify).getMessage().contains("linux-aarch64 CAP queries"));
            var windows = assertThrows(IOException.class, () ->
                    WindowsMeasurements.verify(output, queries, host, home, cache));
            assertTrue(windows.getMessage().contains("windows-x64 CAP queries"));
            assertFalse(Files.exists(cache));
        }

        @Test
        void x64RequiresItsOwnCpuQueriesAndRejectsAnArmOnlySet() throws IOException {
            assertThrows(IOException.class, () ->
                    LinuxMeasurements.verify(LinuxTarget.X64, output, queries, host, home, cache));
            assertFalse(Files.exists(cache));
            var name = "AMD64LibCHelperDirectives";
            var key = "NativeCodeInfo:" + name + ":StructInfo:CPUFeatures:";
            Files.writeString(queries.resolve(name + ".c"), "printf(\"" + key + "x=%lX\\n\", 1);\n");
            Files.writeString(work.resolve("cache/" + name + ".cap"), key + "x=1\r");
            for (var input : CapMeasurements.JDK_FILES) {
                Files.createDirectories(host.resolve(input).getParent());
                Files.copy(home.resolve(input), host.resolve(input));
            }
            AbiProbe.export(host, "linux-x64", "25.6.5.1", work, output);
            LinuxMeasurements.verify(LinuxTarget.X64, output, queries, host, home, cache);
            assertTrue(Files.exists(cache.resolve(name + ".cap")));
        }

        @Test
        void stagesOnlyVerifiedMeasurementsAndRequiresAFreshCache() throws IOException {
            verify();
            try (var files = Files.list(cache)) {
                var paths = files.toList();
                assertEquals(5, paths.size());
                for (var file : paths) {
                    assertEquals(-1, Files.mismatch(file, work.resolve("cache").resolve(file.getFileName())));
                }
            }
            assertThrows(IOException.class, this::verify);
        }

        @Test
        void checksTheExpressionAndTargetJdkBeforeCreatingTheCache() throws IOException {
            var file = queries.resolve("PosixDirectives.c");
            var code = Files.readString(file);
            Files.writeString(file, code.replace(", 1);", ", 2);"));
            var failure = assertThrows(IOException.class, this::verify).getMessage();
            assertTrue(failure.contains("QUERIES.sha256") && failure.contains("PosixDirectives.cap"), failure);
            Files.writeString(file, code);
            Files.writeString(home.resolve("jmods/java.base.jmod"), "changed");
            assertTrue(assertThrows(IOException.class, this::verify).getMessage().contains("TARGET.sha256"));
            assertFalse(Files.exists(cache));
        }

        @Test
        void rejectsReorderedRowsEvenWithAValidChecksum() throws IOException {
            var files = Catalog.unpack(output);
            var cap = "AArch64LibCHelperDirectives.cap";
            var rows = text(files.get(cap)).lines().toList();
            var reversed = (rows.get(1) + "\r" + rows.get(0) + "\r").getBytes(StandardCharsets.UTF_8);
            var original = files.put(cap, reversed);
            files.put("SHA256SUMS", text(files.get("SHA256SUMS"))
                    .replace(Catalog.digest(original), Catalog.digest(reversed)).getBytes(StandardCharsets.UTF_8));
            Manifests.write(output, files, ignored -> {});
            assertTrue(assertThrows(IOException.class, this::verify).getMessage().contains("Unexpected CAP row"));
            assertFalse(Files.exists(cache));
        }

        @ParameterizedTest
        @ValueSource(strings = {"../private.cap", "extra.cap", "SHA256SUMS", "QUERIES.sha256", "TARGET.sha256",
                "ContainerLibraryDirectives.cap", "BuiltinDirectives.cap"})
        void rejectsUnexpectedOrAlteredMeasurements(String name) throws IOException {
            var files = Catalog.unpack(output);
            files.put(name, new byte[]{1});
            Manifests.write(output, files, ignored -> {});
            assertThrows(IOException.class, this::verify);
            assertFalse(Files.exists(cache));
        }

        private static String text(byte[] bytes) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private static String text(ZipFile zip, String name) throws IOException {
        try (var input = zip.getInputStream(zip.getEntry(name))) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
