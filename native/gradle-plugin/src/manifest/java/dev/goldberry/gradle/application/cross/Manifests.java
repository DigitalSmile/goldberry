package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import groovy.json.JsonOutput;
import groovy.json.JsonSlurper;

import dev.goldberry.gradle.application.HostTarget;
import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Produces measurement candidates only. No route is qualified by collecting its inputs.
final class Manifests {
    private Manifests() {}

    public static void main(String[] args) throws Exception {
        var root = Files.createDirectories(Path.of(args[1]));
        var platform = HostTarget.platform(System.getProperty("os.name"), System.getProperty("os.arch"));
        var home = Path.of(System.getProperty("java.home"));
        var release = HostChecks.release(home, platform);
        if (args[0].equals("crossReleases")) {
            var matrix = JsonOutput.toJson(CeReleases.discover());
            Files.writeString(root.resolve("releases.json"), matrix);
            if (System.getenv("GITHUB_OUTPUT") != null) {
                Files.writeString(Path.of(System.getenv("GITHUB_OUTPUT")), "releases=" + matrix + "\n",
                        StandardOpenOption.APPEND);
            }
            return;
        }
        if (args[0].equals("crossCatalog")) {
            var expected = System.getenv("GOLDBERRY_CE_RELEASES");
            var zip = assemble(root, expected == null ? null : (List<?>) new JsonSlurper().parseText(expected));
            var summary = ArchiveFiles.checksum(zip);
            System.out.print(summary);
            if (System.getenv("GITHUB_STEP_SUMMARY") != null) {
                Files.writeString(Path.of(System.getenv("GITHUB_STEP_SUMMARY")), "SHA-256\n\n    " + summary,
                        StandardOpenOption.APPEND);
            }
            return;
        }
        if (!args[2].isEmpty() && !args[2].equals(platform)) {
            throw new IOException("Expected " + args[2] + " runner, found " + platform);
        }
        var failures = HostChecks.check(home, platform, List.of(platform), false);
        if (!failures.isEmpty()) {
            throw new IOException(String.join("\n", failures));
        }
        var graal = release.getProperty("GRAALVM_VERSION");
        var selected = System.getenv("GOLDBERRY_CE_RELEASE");
        var candidates = selected == null ? CeReleases.discover() : List.of(Toolchain.json(selected.getBytes(StandardCharsets.UTF_8)));
        var row = candidates.stream().filter(item -> ("graal-" + graal).equals(item.get("tag"))
                || ("jdk-" + graal).equals(item.get("tag"))).findFirst()
                .orElseThrow(() -> new IOException("Installed GraalVM CE " + graal + " does not match the release selection"));
        var tag = Toolchain.field(row, "tag");
        var asset = asset(row, platform);
        var directory = Files.createDirectories(root.resolve(tag + "-" + platform));
        var abi = directory.resolve("abi.zip");
        AbiProbe.measure(home, platform, root, abi);
        var data = new TreeMap<String, String>();
        data.put("distribution", release.getProperty("IMPLEMENTOR"));
        data.put("java", release.getProperty("JAVA_VERSION"));
        data.put("runtime", release.getProperty("JAVA_RUNTIME_VERSION"));
        data.put("graal", graal);
        data.put("source", release.getProperty("SOURCE"));
        data.put("target", platform);
        data.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
        data.put("runner", System.getenv().getOrDefault("ImageVersion", "local"));
        data.put("revision", System.getenv().getOrDefault("GITHUB_SHA", "local"));
        data.put("url", Toolchain.field(asset, "url"));
        data.put("sha256", Toolchain.field(asset, "sha256"));
        data.put("abiSha256", ArchiveFiles.sha256(abi));
        var bytes = json(data);
        Toolchain.parse(platform, bytes).match(release);
        Files.write(directory.resolve("manifest.json"), bytes);
    }

    private static Map<?, ?> asset(Map<?, ?> row, String target) throws IOException {
        if (row.get("assets") instanceof Map<?, ?> assets && assets.get(target) instanceof Map<?, ?> asset) {
            return asset;
        }
        throw new IOException("Missing selected CE archive for " + target);
    }

    static Path assemble(Path root, List<?> expected) throws IOException {
        var files = new TreeMap<String, byte[]>();
        try (var inputs = Files.newDirectoryStream(root, "{jdk,graal}-*")) {
            for (var dir : inputs) {
                var bytes = Files.readAllBytes(dir.resolve("manifest.json"));
                var target = Toolchain.field(Toolchain.json(bytes), "target");
                var tool = Toolchain.parse(target, bytes);
                if (!dir.getFileName().toString().equals(tool.tag() + "-" + target)) {
                    throw new IOException("Mismatched measurement directory " + dir);
                }
                var abi = Files.readAllBytes(dir.resolve("abi.zip"));
                if (!Catalog.digest(abi).equals(tool.abiSha256())) {
                    throw new IOException("ABI digest mismatch for " + dir);
                }
                files.put(Catalog.manifest(target, tool.tag()), bytes);
                files.put(Catalog.abi(tool), abi);
            }
        }
        files.put("catalog.json", json(new TreeMap<>(Map.of(
                "schema", 2, "status", "candidate", "members", hashes(files)))));
        return write(root.resolve(Catalog.NAME), files, pending -> {
            var catalog = Catalog.read(pending);
            if (expected != null) verifySelection(catalog, expected);
        });
    }

    static Map<String, String> hashes(Map<String, byte[]> files) {
        var hashes = new TreeMap<String, String>();
        files.forEach((path, data) -> hashes.put(path, Catalog.digest(data)));
        return hashes;
    }

    @FunctionalInterface
    interface Verification {
        void verify(Path zip) throws IOException;
    }

    static Path write(Path output, Map<String, byte[]> files, Verification verification) throws IOException {
        var directory = Files.createDirectories(output.toAbsolutePath().getParent());
        var pending = Files.createTempFile(directory, "catalog-", ".tmp");
        try {
            try (var zip = new ZipOutputStream(Files.newOutputStream(pending))) {
                for (var file : files.entrySet()) {
                    var entry = new ZipEntry(file.getKey());
                    entry.setTimeLocal(LocalDateTime.of(2000, 1, 1, 0, 0));
                    zip.putNextEntry(entry);
                    zip.write(file.getValue());
                    zip.closeEntry();
                }
            }
            verification.verify(pending);
            return Files.move(pending, output, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static void verifySelection(Catalog catalog, List<?> expected) throws IOException {
        if (catalog.releases().size() != expected.size()) {
            throw new IOException("Incomplete CE release matrix");
        }
        for (var entry : expected) {
            if (!(entry instanceof Map<?, ?> row)) throw new IOException("Invalid CE matrix entry");
            var tag = Toolchain.field(row, "tag");
            var tools = catalog.releases().get(tag.substring(tag.indexOf('-') + 1));
            if (tools == null) throw new IOException("Missing CE release " + tag);
            for (var tool : tools.values()) {
                var expectedAsset = asset(row, tool.target());
                if (!tool.tag().equals(tag) || !tool.sha256().equals(expectedAsset.get("sha256"))
                        || !tool.archive().toString().equals(expectedAsset.get("url"))) {
                    throw new IOException("Stale CE measurement for " + tag + " " + tool.target());
                }
            }
        }
    }

    static byte[] json(Object data) {
        return JsonOutput.toJson(data).getBytes(StandardCharsets.UTF_8);
    }
}
