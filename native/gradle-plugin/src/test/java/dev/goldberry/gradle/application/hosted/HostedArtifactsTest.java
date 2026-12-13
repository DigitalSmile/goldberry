package dev.goldberry.gradle.application.hosted;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import groovy.json.JsonOutput;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

class HostedArtifactsTest {

    private static final String REVISION = "0123456789abcdef0123456789abcdef01234567";
    private static final byte[] BINARY = {14, 22, 7};

    @Test
    void installsWindowsBinaryAndRetainsSmokeLog(@TempDir Path directory) throws IOException {
        var manifest = manifest("windows-x64", "counter.exe", REVISION, "passed");
        var archive = workerZip(directory, manifest, "payload.exe", BINARY);
        var target = directory.resolve("windows-x64");

        var executable = HostedArtifacts.install(archive, "windows-x64", REVISION, target);

        assertEquals(target.resolve("counter.exe"), executable);
        assertArrayEquals(BINARY, Files.readAllBytes(executable));
        assertEquals("Smoke passed\n", Files.readString(target.resolve("smoke.log")));
        assertArrayEquals(manifest, Files.readAllBytes(target.resolve("manifest.json")));
        assertFalse(Files.exists(target.resolve("payload.exe")));
    }

    @Test
    void preservesTheUnixExecutableMode(@TempDir Path directory) throws IOException {
        var payload = tar("app name", 0751, '0');
        var archive = workerZip(directory, manifest("linux-aarch64", "app name", REVISION, "passed"),
                "payload.tar", payload);
        var target = directory.resolve("linux-aarch64");

        var executable = HostedArtifacts.install(archive, "linux-aarch64", REVISION, target);

        if (supportsPosix(directory)) {
            assertEquals(target.resolve("app name"), executable);
            assertEquals(PosixFilePermissions.fromString("rwxr-x--x"), Files.getPosixFilePermissions(executable));
            assertArrayEquals(BINARY, Files.readAllBytes(executable));
        } else {
            assertEquals(target.resolve("payload.tar"), executable);
            assertArrayEquals(payload, Files.readAllBytes(executable));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1_032_704, 1_032_705, 1_033_216, 1_033_728})
    void acceptsWorkerTarRecordPadding(int size, @TempDir Path directory) throws IOException {
        var binary = Arrays.copyOf(BINARY, size);
        binary[size - 1] = 42;
        var minimal = tar("app", 0755, '0', binary);
        // Python tarfile rounds the archive up to a 10 KiB record after the two end blocks.
        var payload = Arrays.copyOf(minimal, (minimal.length + 10_239) / 10_240 * 10_240);
        var archive = workerZip(directory, manifest("linux-x64", "app", REVISION, "passed"), "payload.tar", payload);

        var installed = HostedArtifacts.install(archive, "linux-x64", REVISION, directory.resolve("linux-x64"));

        assertArrayEquals(supportsPosix(directory) ? binary : payload, Files.readAllBytes(installed));
    }

    @Test
    void rejectsMissingPartialExcessOrNonzeroTarEndBlocks(@TempDir Path directory) throws IOException {
        var payload = tar("app", 0755, '0');
        var path = directory.resolve("payload.tar");
        for (var delta : new int[] {-512, 1, 20 * 512}) {
            Files.write(path, Arrays.copyOf(payload, payload.length + delta));
            assertThrows(IOException.class, () -> WorkerTar.verify(path, "app", null));
        }
        var nonzero = Arrays.copyOf(payload, payload.length + 19 * 512);
        nonzero[nonzero.length - 1] = 1;
        Files.write(path, nonzero);
        assertThrows(IOException.class, () -> WorkerTar.verify(path, "app", null));
    }

    @Test
    void keepsACompletedTargetWhenAnotherArtifactUsesTheWrongRevision(@TempDir Path directory) throws IOException {
        var selected = directory.resolve("macos-aarch64");
        Files.createDirectories(selected);
        Files.writeString(selected.resolve("old"), "previous build");
        ArchiveFiles.removeOutput(selected);
        var current = directory.resolve("windows-x64");
        var valid = workerZip(directory, manifest("windows-x64", "app.exe", REVISION, "passed"), "payload.exe", BINARY);
        var installed = HostedArtifacts.install(valid, "windows-x64", REVISION, current);
        var wrong = workerZip(directory, manifest("macos-aarch64", "app", "e".repeat(40), "passed"),
                "payload.tar", tar("app", 0755, '0'));

        assertThrows(IOException.class, () -> HostedArtifacts.install(wrong, "macos-aarch64", REVISION, selected));

        assertFalse(Files.exists(selected));
        assertArrayEquals(BINARY, Files.readAllBytes(installed));
        try (var entries = Files.list(directory)) {
            assertTrue(entries.noneMatch(path -> path.getFileName().toString().startsWith(".goldberry-target-")));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"../escape.exe", "sub\\escape.exe", "C:escape.exe", "NUL.exe", "CON .exe", "app"})
    void rejectsUnsafeWindowsExecutableNames(String name, @TempDir Path directory) throws IOException {
        var archive = workerZip(directory, manifest("windows-x64", name, REVISION, "passed"), "payload.exe", BINARY);
        var target = directory.resolve("windows-x64");

        assertThrows(IOException.class, () -> HostedArtifacts.install(archive, "windows-x64", REVISION, target));
        assertFalse(Files.exists(target));
    }

    @ParameterizedTest
    @ValueSource(chars = {'1', '2', '3', 'x'})
    void rejectsTarLinksAndSpecialEntries(char type, @TempDir Path directory) throws IOException {
        var archive = workerZip(directory, manifest("linux-x64", "app", REVISION, "passed"),
                "payload.tar", tar("app", 0755, type));
        var target = directory.resolve("linux-x64");

        assertThrows(IOException.class, () -> HostedArtifacts.install(archive, "linux-x64", REVISION, target));
        assertFalse(Files.exists(target));
    }

    @Test
    void rejectsExtraTarMembersAndInvalidModes(@TempDir Path directory) throws IOException {
        var extra = tar("app", 0755, '0');
        System.arraycopy(tar("other", 0755, '0'), 0, extra, 1024, 512);
        var manifest = manifest("linux-x64", "app", REVISION, "passed");
        var target = directory.resolve("linux-x64");
        var extraEntry = workerZip(directory, manifest, "payload.tar", extra);
        var noExecute = workerZip(directory, manifest, "payload.tar", tar("app", 0644, '0'));
        var specialBit = workerZip(directory, manifest, "payload.tar", tar("app", 0b1_111_111_111, '0'));

        assertThrows(IOException.class, () -> HostedArtifacts.install(extraEntry, "linux-x64", REVISION, target));
        assertThrows(IOException.class, () -> HostedArtifacts.install(noExecute, "linux-x64", REVISION, target));
        assertThrows(IOException.class, () -> HostedArtifacts.install(specialBit, "linux-x64", REVISION, target));
        assertFalse(Files.exists(target));
    }

    @Test
    void rejectsUnexpectedZipPathsAndOversizeMetadata(@TempDir Path directory) throws IOException {
        var manifest = manifest("windows-x64", "app.exe", REVISION, "passed");
        var traversal = workerZip(directory, manifest, "../escape.exe", BINARY);
        var oversize = workerZip(directory, new byte[4097], "payload.exe", BINARY);
        var target = directory.resolve("windows-x64");

        assertThrows(IOException.class, () -> HostedArtifacts.install(traversal, "windows-x64", REVISION, target));
        assertThrows(IOException.class, () -> HostedArtifacts.install(oversize, "windows-x64", REVISION, target));
        assertFalse(Files.exists(directory.resolve("escape.exe")));
        assertFalse(Files.exists(target));
    }

    @Test
    void rejectsNestedMetadataWithoutParsingItRecursively(@TempDir Path directory) throws IOException {
        var nested = "{\"target\":" + "[".repeat(1900) + "0" + "]".repeat(1900) + "}";
        var archive = workerZip(directory, nested.getBytes(StandardCharsets.UTF_8), "payload.exe", BINARY);
        var target = directory.resolve("windows-x64");

        assertThrows(IOException.class, () -> HostedArtifacts.install(archive, "windows-x64", REVISION, target));
        assertFalse(Files.exists(target));
    }

    @Test
    void recordsLocalRevisionAndSkipsSmoke(@TempDir Path directory) throws IOException {
        var binary = Files.write(directory.resolve("app"), BINARY);
        if (supportsPosix(directory)) {
            Files.setPosixFilePermissions(binary, PosixFilePermissions.fromString("rwxr-----"));
        }
        var target = directory.resolve("linux-x64");

        var installed = HostedArtifacts.installLocal(binary, "linux-x64", null, true, target);

        assertArrayEquals(BINARY, Files.readAllBytes(installed));
        assertEquals("{\"target\":\"linux-x64\",\"revision\":null,\"executable\":\"app\",\"smoke\":\"skipped\",\"dirty\":true}\n",
                Files.readString(target.resolve("manifest.json")));
        if (supportsPosix(directory)) {
            assertEquals(Files.getPosixFilePermissions(binary), Files.getPosixFilePermissions(installed));
        }
    }

    @Test
    void removesAStaleTargetLinkWithoutFollowingIt(@TempDir Path directory) throws IOException {
        assumeTrue(supportsPosix(directory));
        var unrelated = Files.createDirectory(directory.resolve("outside"));
        var ignored = Files.writeString(unrelated.resolve("keep"), "other work");
        var target = Files.createSymbolicLink(directory.resolve("linux-x64"), unrelated);

        ArchiveFiles.removeOutput(target);

        assertFalse(Files.isSymbolicLink(target));
        assertEquals("other work", Files.readString(ignored));
    }

    private static boolean supportsPosix(Path path) throws IOException {
        return Files.getFileStore(path).supportsFileAttributeView(PosixFileAttributeView.class);
    }

    private static byte[] manifest(String target, String executable, String revision, String smoke) {
        var fields = Map.of("target", target, "executable", executable, "revision", revision, "smoke", smoke);
        return JsonOutput.toJson(fields).getBytes(StandardCharsets.UTF_8);
    }

    private static Path workerZip(Path directory, byte[] manifest, String payloadName, byte[] payload)
            throws IOException {
        var archive = Files.createTempFile(directory, "artifact-", ".zip");
        try (var output = new ZipOutputStream(Files.newOutputStream(archive))) {
            put(output, payloadName, payload);
            put(output, "smoke.log", "Smoke passed\n".getBytes(StandardCharsets.UTF_8));
            put(output, "manifest.json", manifest);
        }
        return archive;
    }

    private static void put(ZipOutputStream output, String name, byte[] contents) throws IOException {
        output.putNextEntry(new ZipEntry(name));
        output.write(contents);
        output.closeEntry();
    }

    private static byte[] tar(String name, int mode, char type) {
        return tar(name, mode, type, BINARY);
    }

    private static byte[] tar(String name, int mode, char type, byte[] binary) {
        var bytes = new byte[(3 + (binary.length + 511) / 512) * 512];
        put(bytes, 0, name);
        put(bytes, 100, String.format(Locale.ROOT, "%07o", mode));
        put(bytes, 124, String.format(Locale.ROOT, "%011o", binary.length));
        bytes[156] = (byte) type;
        put(bytes, 257, "ustar\0" + "00");
        Arrays.fill(bytes, 148, 156, (byte) ' ');
        var checksum = 0;
        for (var index = 0; index < 512; index++) {
            checksum += Byte.toUnsignedInt(bytes[index]);
        }
        put(bytes, 148, String.format(Locale.ROOT, "%06o\0 ", checksum));
        System.arraycopy(binary, 0, bytes, 512, binary.length);
        return bytes;
    }

    private static void put(byte[] archive, int offset, String contents) {
        var text = contents.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(text, 0, archive, offset, text.length);
    }
}
