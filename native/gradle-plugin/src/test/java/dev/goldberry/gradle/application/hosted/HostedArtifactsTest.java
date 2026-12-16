package dev.goldberry.gradle.application.hosted;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import groovy.json.JsonOutput;
import groovy.json.JsonSlurper;
import org.gradle.api.logging.Logging;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.progress.BuildProgress;

class HostedArtifactsTest {

    private static final String REVISION = "0123456789abcdef0123456789abcdef01234567";
    private static final byte[] BINARY = {14, 22, 7};
    private static final HostedPackage PACKAGE = new HostedPackage("linux-aarch64", "app", "org.example.app",
            "dynamic", null);

    @ParameterizedTest
    @CsvSource({"linux-aarch64,app,libgoldberry.so,org.example.app.deb",
            "macos-aarch64,app,libgoldberry.dylib,org.example.app.dmg",
            "windows-x64,app.exe,goldberry.dll,org.example.app.msi"})
    void installsTheSmokeTestedDistributionWithItsInstallerAndChecksum(String classifier, String executable,
            String library, String filename, @TempDir Path directory) throws Exception {
        var zip = packageZip(directory, "distribution/resources/themes/hello.css", "",
                classifier, executable, library, filename);
        var target = directory.resolve(classifier);
        var expected = new HostedPackage(classifier, "app", PACKAGE.identifier(), "dynamic", null);
        var installed = HostedArtifacts.install(zip, classifier, REVISION, target, expected);

        var distribution = target.resolve("distribution");
        assertEquals(target.resolve("package").resolve(filename), installed);
        if (classifier.equals("windows-x64")) {
            assertArrayEquals(BINARY, Files.readAllBytes(distribution.resolve(executable)));
        } else if (supportsPosix(directory)) {
            assertTrue(Files.isExecutable(distribution.resolve(executable)));
            assertArrayEquals(BINARY, Files.readAllBytes(distribution.resolve(executable)));
        } else {
            assertTrue(Files.isRegularFile(distribution.resolve("payload.tar")));
        }
        assertArrayEquals(BINARY, Files.readAllBytes(distribution.resolve("resources/themes/hello.css")));
        assertArrayEquals(BINARY, Files.readAllBytes(distribution.resolve("goldberry-libs/core").resolve(library)));
        assertEquals(ArchiveFiles.checksum(installed), Files.readString(installed.resolveSibling(filename + ".sha256")));
        assertFalse(Files.exists(target.resolve("files.zip")));
    }

    @ParameterizedTest
    @CsvSource({"windows-x64,app.exe,goldberry.dll,org.example.app.dmg",
            "macos-aarch64,app,libgoldberry.so,org.example.app.dmg",
            "windows-x64,app,goldberry.dll,org.example.app.msi"})
    void requiresTheRequestedPlatformLayout(String classifier, String executable, String library, String installer,
            @TempDir Path directory) throws Exception {
        var zip = packageZip(directory, "distribution/resources/style.css", "",
                classifier, executable, library, installer);
        var target = directory.resolve(classifier);
        var expected = new HostedPackage(classifier, "app", PACKAGE.identifier(), "dynamic", null);
        assertThrows(IOException.class, () -> HostedArtifacts.install(zip, classifier, REVISION, target, expected));
        assertFalse(Files.exists(target));
    }

    @ParameterizedTest
    @ValueSource(strings = {"distribution/resources/../../../escape", "distribution/resources/..\\escape",
            "distribution/resources//blank", "distribution/resources/NUL", "distribution/resources/dir/",
            "distribution/app", "package/other.deb", "smoke.log", "distribution/build.log"})
    void rejectsUnexpectedOrEscapingDistributionPaths(String name, @TempDir Path directory) throws Exception {
        var zip = packageZip(directory, name, "");
        var target = directory.resolve("linux-aarch64");
        assertThrows(IOException.class, () -> HostedArtifacts.install(zip, "linux-aarch64", REVISION, target, PACKAGE));
        assertFalse(Files.exists(target));
    }

    @ParameterizedTest
    @ValueSource(strings = {"tar", "files", "log", "checksum", "smoke", "installer", "library"})
    void rejectsTamperedOrIncompletePackageArtifacts(String fault, @TempDir Path directory) throws Exception {
        var zip = packageZip(directory, "distribution/resources/style.css", fault);
        var target = directory.resolve("linux-aarch64");
        var progress = new BuildProgress(directory.resolve("logs"), PACKAGE.target(), ":goldberryPackageTargets",
                Logging.getLogger(HostedArtifactsTest.class), BuildProgress.Step.COLLECT);
        try (progress) {
            assertThrows(IOException.class,
                    () -> HostedArtifacts.install(zip, PACKAGE.target(), REVISION, target, PACKAGE, progress));
        }
        assertFalse(Files.exists(target));
        var events = Files.readAllLines(progress.logFile().resolveSibling("events.jsonl"));
        var smoke = events.stream().map(line -> (Map<?, ?>) new JsonSlurper().parseText(line))
                .filter(event -> "native-smoke".equals(event.get("stepId")))
                .map(event -> event.get("status")).toList();
        var invalidEvidence = fault.equals("log") || fault.equals("smoke");
        assertEquals(List.of("started", invalidEvidence ? "failed" : "success"), smoke);
        assertFalse(events.toString().contains("Smoke passed"));
    }

    @Test
    void verifiesTheRequestedSignatureBeforePublishing(@TempDir Path directory) throws Exception {
        var target = directory.resolve("linux-aarch64");
        var signed = new HostedPackage(PACKAGE.target(), "app", PACKAGE.identifier(), "dynamic", (deb, signature) -> {
            assertFalse(Files.exists(target));
            assertArrayEquals(BINARY, Files.readAllBytes(deb));
            assertArrayEquals(BINARY, Files.readAllBytes(signature));
            throw new IOException("Wrong signing key");
        });
        var zip = packageZip(directory, "distribution/resources/style.css", "");
        assertThrows(IOException.class, () -> HostedArtifacts.install(zip, "linux-aarch64", REVISION, target, signed));
        packageZip(directory, "package/" + PACKAGE.installer() + ".asc", "");
        assertThrows(IOException.class, () -> HostedArtifacts.install(zip, "linux-aarch64", REVISION, target, PACKAGE));
        var error = assertThrows(IOException.class,
                () -> HostedArtifacts.install(zip, "linux-aarch64", REVISION, target, signed));
        assertEquals("Wrong signing key", error.getMessage());
        assertFalse(Files.exists(target));
    }

    @Test
    void rejectsUnrequestedFilesBesideTheLocalPackage(@TempDir Path directory) throws IOException {
        assumeTrue(supportsPosix(directory));
        var app = Files.createDirectories(directory.resolve("nativeDistribution/" + PACKAGE.target())).resolve("app");
        Files.write(app, BINARY);
        Files.setPosixFilePermissions(app, PosixFilePermissions.fromString("rwxr-xr-x"));
        var packages = Files.createDirectories(directory.resolve("nativePackage/" + PACKAGE.target()));
        Files.writeString(packages.resolve("build.log"), "private data");
        var target = directory.resolve(PACKAGE.target());
        var error = assertThrows(IOException.class,
                () -> HostedArtifacts.installLocal(directory, PACKAGE.target(), null, true, target, PACKAGE));
        assertTrue(error.getMessage().contains("Unexpected file"));
        assertFalse(Files.exists(target));
    }

    private static Path packageZip(Path directory, String extra, String fault)
            throws IOException, NoSuchAlgorithmException {
        return packageZip(directory, extra, fault, PACKAGE.target(), "app", "libgoldberry.so", PACKAGE.installer());
    }

    private static Path packageZip(Path directory, String extra, String fault, String target, String executable,
            String library, String installer) throws IOException, NoSuchAlgorithmException {
        var windows = target.equals("windows-x64");
        var payload = windows ? BINARY : tar(executable, 0755, '0');
        var log = "Smoke passed\n".getBytes(StandardCharsets.UTF_8);
        var output = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(output)) {
            put(zip, extra, BINARY);
            if (!fault.equals("library")) {
                put(zip, "distribution/goldberry-libs/core/" + library, BINARY);
            }
            put(zip, "distribution/goldberry-libs/manifest.properties", BINARY);
            put(zip, "distribution/goldberry-libs/notices/NOTICE", BINARY);
            if (!fault.equals("installer")) {
                put(zip, "package/" + installer, BINARY);
            }
            var checksum = (fault.equals("checksum") ? "0".repeat(64) : digest(BINARY))
                    + "  " + installer + "\n";
            put(zip, "package/" + installer + ".sha256", checksum.getBytes(StandardCharsets.UTF_8));
        }
        var files = output.toByteArray();
        var manifest = Map.of("target", target, "revision", REVISION, "executable", executable,
                "smoke", fault.equals("smoke") ? "failed" : "passed", "sha256", digest(payload),
                "filesSha256", digest(files), "smokeSha256", digest(log));
        var archive = directory.resolve("artifact.zip");
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            put(zip, windows ? "payload.exe" : "payload.tar", fault.equals("tar") ? tar("app", 0751, '0') : payload);
            put(zip, "files.zip", fault.equals("files") ? BINARY : files);
            put(zip, "smoke.log", fault.equals("log") ? BINARY : log);
            put(zip, "manifest.json", JsonOutput.toJson(manifest).getBytes(StandardCharsets.UTF_8));
        }
        return archive;
    }

    private static String digest(byte[] bytes) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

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

        var installed = HostedArtifacts.installLocal(binary, "linux-x64", null, true, target, null);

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
