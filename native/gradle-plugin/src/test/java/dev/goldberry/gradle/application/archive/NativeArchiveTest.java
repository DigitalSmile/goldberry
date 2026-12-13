package dev.goldberry.gradle.application.archive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.gradle.api.logging.Logging;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.gradle.application.progress.BuildProgress;

class NativeArchiveTest {
    private static final String MANIFEST = """
            schema=1
            version=2026.4
            target=windows-x64
            linkage=static
            modules=core,vector
            core.abi=30
            webview.abi=9
            vector.abi=1
            toolchain=msvc
            systemLibraries=user32
            """;

    @TempDir
    Path root;
    private final Map<String, String> entries = new LinkedHashMap<>(Map.of(
            "manifest.properties", MANIFEST,
            "core/goldberry.lib", "core",
            "core/goldberry-webview.lib", "webview",
            "vector/goldberry-vector.lib", "vector",
            "vector/vector.properties", "abi=1\ntarget=windows-x64\n",
            "notices/NOTICE", "notice"));

    @Test
    void stagesTheSelectedLibrariesWithLayoutsAndNotices() throws Exception {
        var output = install();
        for (var entry : entries.entrySet()) {
            assertEquals(entry.getValue(), Files.readString(output.resolve(entry.getKey())));
        }
    }

    @ParameterizedTest
    @CsvSource({"schema=1,schema=2", "version=2026.4,version=2026.3", "target=windows-x64,target=linux-x64",
            "linkage=static,linkage=dynamic", "core.abi=30,core.abi=29", "webview.abi=9,webview.abi=8",
            "vector.abi=1,vector.abi=0"})
    void rejectsMismatchedMetadata(String expected, String wrong) {
        entries.put("manifest.properties", MANIFEST.replace(expected, wrong));
        reject(expected);
    }

    @Test
    void rejectsAmbiguousMetadata() {
        entries.put("manifest.properties", "core.abi=29\n" + MANIFEST);
        reject("Malformed manifest.properties");
    }

    @Test
    void rejectsAnotherTargetsLayout() {
        entries.put("vector/vector.properties", "abi=1\ntarget=linux-x64\n");
        reject("target=windows-x64");
    }

    @ParameterizedTest
    @ValueSource(strings = {"notices/NOTICE", "core/goldberry.lib", "vector/vector.properties"})
    void requiresAllDeclaredFiles(String missing) {
        entries.remove(missing);
        reject(missing);
    }

    @ParameterizedTest
    @ValueSource(strings = {"../escape", "core/../../escape", "core/..\\escape", "/absolute", "C:/escape", "extra.dll"})
    void refusesUnexpectedPathsEvenWithAValidDigest(String path) {
        entries.put(path, "bad");
        reject("unsafe");
    }

    private void reject(String diagnostic) {
        var failure = assertThrows(IOException.class, this::install);
        assertTrue(failure.getMessage().contains(diagnostic), failure::getMessage);
        assertFalse(Files.exists(root.resolve("staged")));
        assertFalse(Files.exists(root.resolve("escape")));
    }

    private Path install() throws Exception {
        var archive = root.resolve("goldberry-2026.4-windows-x64-static.zip");
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        var digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(archive));
        var pins = Files.writeString(root.resolve("SHA256SUMS"), HexFormat.of().formatHex(digest) + " *" + archive.getFileName());
        var output = root.resolve("staged");
        try (var progress = new BuildProgress(root.resolve("logs"), "windows-x64", ":goldberryResolveNativeLibraries",
                Logging.getLogger(NativeArchiveTest.class))) {
            new NativeArchive("2026.4", "windows-x64", "static").install(archive, new ReleaseArchives(root, true),
                    pins, List.of("core", "vector"), output, progress);
            progress.success();
        }
        return output;
    }
}
