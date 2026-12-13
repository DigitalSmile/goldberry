package dev.goldberry.gradle.application.archive;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import dev.goldberry.gradle.application.progress.BuildProgress;

/// The release identity and file layout expected by this version of the bindings.
record NativeArchive(String version, String target, String linkage) {
    private static final String MANIFEST = "manifest.properties";
    static final long MAX_BYTES = 512L * 1024 * 1024;
    private static final int MAX_METADATA = 1024 * 1024;
    private static final Map<String, String> ABI = Map.of("core", "30", "media", "3", "vector", "1", "html", "1");
    private static final Pattern NOTICE = Pattern.compile(
            "notices/(?:NOTICE|LICENSE|THIRD-PARTY-NOTICES\\.md|[a-zA-Z0-9_-]+-(?:LICENSE|NOTICE)\\.txt"
                    + "|licenses/[a-zA-Z0-9_-]+\\.txt)");

    String name() {
        return "goldberry-" + version + "-" + target + "-" + linkage + ".zip";
    }

    void install(Path local, ReleaseArchives releases, Path checksums, List<String> selected,
            Path destination, BuildProgress progress) throws IOException {
        if (local != null && !name().equals(local.getFileName().toString())) {
            throw new IOException("Expected " + name());
        }
        var pin = checksum(checksums, name());
        ArchiveFiles.publish(destination, (temporary, result) -> {
            var snapshot = temporary.resolve("archive.zip");
            if (local == null) {
                releases.fetch(this, pin, snapshot, progress);
            } else if (!verifiedCopy(local, snapshot, pin)) {
                throw new IOException("SHA-256 mismatch. Check the archive against the trusted release manifest.");
            }
            try (var zip = new ZipFile(snapshot.toFile())) {
                var files = expectedFiles(zip, selected);
                checkEntries(zip, files, result);
                int completed = 0;
                for (var module : selected) {
                    for (var path : files) {
                        if (path.startsWith(module + "/")) {
                            copy(zip, zip.getEntry(path), result.resolve(path));
                        }
                    }
                    progress.progress(++completed, selected.size());
                }
            }
            return MANIFEST;
        });
    }

    // Unpack the exact bytes we hashed, even if another process replaces the ZIP.
    static boolean verifiedCopy(Path archive, Path snapshot, String pin) throws IOException {
        try (var input = new DigestInputStream(Files.newInputStream(archive), sha256())) {
            ArchiveFiles.copyAtMost(input, snapshot, MAX_BYTES);
            if (input.read() != -1) {
                throw new IOException("Native archive exceeds the size limit.");
            }
            return pin.equals(HexFormat.of().formatHex(input.getMessageDigest().digest()));
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static String checksum(Path checksums, String name) throws IOException {
        var pattern = Pattern.compile("([a-fA-F0-9]{64}) [ *]" + Pattern.quote(name));
        try (var input = checksums == null ? NativeArchive.class.getResourceAsStream("SHA256SUMS")
                : Files.newInputStream(checksums)) {
            if (input == null) {
                throw new IOException("No bundled checksums. Set -Pgoldberry.nativeChecksums=<trusted SHA256SUMS file>.");
            }
            var bytes = input.readNBytes(MAX_METADATA + 1);
            if (bytes.length > MAX_METADATA) {
                throw new IOException("SHA-256 manifest exceeds the size limit.");
            }
            var pins = new String(bytes, StandardCharsets.UTF_8).lines()
                    .filter(line -> pattern.matcher(line).matches()).limit(2).toList();
            if (pins.size() != 1) {
                throw new IOException("Expected one SHA-256 entry for " + name);
            }
            return pins.get(0).substring(0, 64).toLowerCase(Locale.ROOT);
        }
    }

    private Set<String> expectedFiles(ZipFile zip, List<String> selected) throws IOException {
        var manifest = properties(zip, MANIFEST);
        require(manifest, "schema", "1");
        require(manifest, "version", version);
        require(manifest, "target", target);
        require(manifest, "linkage", linkage);
        if (manifest.getProperty("toolchain", "").isBlank() || !manifest.containsKey("systemLibraries")) {
            throw new IOException("The manifest must declare toolchain and systemLibraries.");
        }
        var modules = List.of(manifest.getProperty("modules", "").split(",", -1));
        if (!ABI.keySet().containsAll(modules) || new HashSet<>(modules).size() != modules.size()) {
            throw new IOException("Unknown or repeated module in native manifest.");
        }
        for (var module : selected) {
            if (!modules.contains(module)) {
                throw new IOException("Missing native module " + module);
            }
        }
        var expected = new HashSet<>(Set.of(MANIFEST, "notices/NOTICE"));
        for (var module : modules) {
            require(manifest, module + ".abi", ABI.get(module));
            var library = library(switch (module) {
                case "core" -> "goldberry";
                case "html" -> "goldberry_litehtml";
                default -> "goldberry-" + module;
            });
            expected.add(module + "/" + library);
            if (module.equals("media")) {
                var path = "media/media-layout.properties";
                require(properties(zip, path), "abi", ABI.get(module));
                expected.add(path);
            } else if (module.equals("vector")) {
                var path = "vector/vector.properties";
                var layout = properties(zip, path);
                require(layout, "abi", ABI.get(module));
                require(layout, "target", target);
                expected.add(path);
            }
        }
        if (manifest.containsKey("webview.abi")) {
            require(manifest, "webview.abi", "9");
            expected.add("core/" + library("goldberry-webview"));
        }
        return expected;
    }

    private static void checkEntries(ZipFile zip, Set<String> expected, Path result) throws IOException {
        var seen = new HashSet<String>();
        var missing = new HashSet<>(expected);
        long remaining = MAX_BYTES;
        var entries = zip.entries();
        while (entries.hasMoreElements()) {
            var entry = entries.nextElement();
            var path = entry.getName();
            if (!seen.add(path.toLowerCase(Locale.ROOT)) || seen.size() > 1024) {
                throw new IOException("Repeated entry or too many files in native archive.");
            }
            if (entry.isDirectory() && expected.stream().anyMatch(file -> file.startsWith(path))) {
                continue;
            }
            if (!missing.remove(path) && !NOTICE.matcher(path).matches()) {
                throw new IOException("Unexpected or unsafe native archive path.");
            }
            if (entry.getSize() <= 0 || entry.getSize() > remaining) {
                throw new IOException("Invalid native archive entry size.");
            }
            remaining -= entry.getSize();
            if (path.equals(MANIFEST) || path.startsWith("notices/")) {
                copy(zip, entry, result.resolve(path));
            }
        }
        if (!missing.isEmpty()) {
            throw new IOException("Missing native archive files " + missing);
        }
    }

    private String library(String base) {
        var shared = linkage.equals("dynamic");
        return switch (target) {
            case "windows-x64" -> base + (shared ? ".dll" : ".lib");
            case "macos-aarch64" -> "lib" + base + (shared ? ".dylib" : ".a");
            default -> "lib" + base + (shared ? ".so" : ".a");
        };
    }

    private static void copy(ZipFile zip, ZipEntry entry, Path file) throws IOException {
        Files.createDirectories(file.getParent());
        try (var input = zip.getInputStream(entry)) {
            var size = entry.getSize();
            if (ArchiveFiles.copyAtMost(input, file, size) != size || input.read() != -1) {
                throw new IOException("Native archive entry size does not match its directory.");
            }
        }
    }

    private static Properties properties(ZipFile zip, String path) throws IOException {
        var entry = zip.getEntry(path);
        if (entry == null || entry.getSize() <= 0 || entry.getSize() > MAX_METADATA) {
            throw new IOException("Missing or invalid " + path);
        }
        var properties = new Properties() {
            @Override
            public synchronized Object put(Object key, Object value) {
                if (containsKey(key)) {
                    throw new IllegalArgumentException("Repeated key");
                }
                return super.put(key, value);
            }
        };
        try (var input = zip.getInputStream(entry)) {
            var bytes = input.readNBytes(MAX_METADATA + 1);
            if (bytes.length != entry.getSize()) {
                throw new IOException("Invalid metadata size for " + path);
            }
            properties.load(new ByteArrayInputStream(bytes));
        } catch (IllegalArgumentException malformed) {
            throw new IOException("Malformed " + path);
        }
        return properties;
    }

    private static void require(Properties properties, String key, String expected) throws IOException {
        if (!expected.equals(properties.getProperty(key))) {
            throw new IOException("Expected " + key + "=" + expected + " in native archive metadata.");
        }
    }
}
