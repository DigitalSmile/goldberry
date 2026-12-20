package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import groovy.json.JsonOutput;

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
        if (args[0].equals("crossCatalog")) {
            var zip = assemble(root);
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
        var failures = HostChecks.check(home, platform, List.of(platform));
        if (!failures.isEmpty()) {
            throw new IOException(String.join("\n", failures));
        }
        var directory = Files.createDirectories(root.resolve(platform));
        var graal = release.getProperty("GRAALVM_VERSION");
        var asset = archive(platform, graal, metadata(graal));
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
        data.put("url", Toolchain.field(asset, "browser_download_url"));
        data.put("sha256", Toolchain.field(asset, "digest").substring("sha256:".length()));
        data.put("abiSha256", ArchiveFiles.sha256(abi));
        var bytes = json(data);
        Toolchain.parse(platform, bytes).match(release);
        Files.write(directory.resolve("manifest.json"), bytes);
    }

    private static byte[] metadata(String graal) throws IOException, InterruptedException {
        var url = URI.create("https://api.github.com/repos/graalvm/graalvm-ce-builds/releases/tags/graal-" + graal);
        var request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(45));
        if (System.getenv("GITHUB_TOKEN") != null) {
            request.header("Authorization", "Bearer " + System.getenv("GITHUB_TOKEN"));
        }
        try (var client = HttpClient.newHttpClient()) {
            var result = client.send(request.build(), BodyHandlers.ofByteArray());
            if (result.statusCode() != 200) {
                throw new IOException(url + " returned HTTP " + result.statusCode());
            }
            return result.body();
        }
    }

    static Map<?, ?> archive(String target, String graal, byte[] metadata) throws IOException {
        var release = Toolchain.json(metadata);
        var suffix = "_" + target + "_bin" + (target.startsWith("windows") ? ".zip" : ".tar.gz");
        if (("graal-" + graal).equals(release.get("tag_name"))
                && Boolean.FALSE.equals(release.get("prerelease")) && Boolean.FALSE.equals(release.get("draft"))
                && release.get("assets") instanceof List<?> assets) {
            for (var entry : assets) {
                if (entry instanceof Map<?, ?> asset && Toolchain.field(asset, "name").endsWith(suffix)
                        && Toolchain.field(asset, "digest").matches("sha256:[0-9a-f]{64}")) {
                    return asset;
                }
            }
        }
        throw new IOException("No released GraalVM CE " + graal + " archive with SHA-256 for " + target);
    }

    static Path assemble(Path root) throws IOException {
        var files = new TreeMap<String, byte[]>();
        for (var platform : HostTarget.values()) {
            var target = platform.classifier();
            var dir = root.resolve(target);
            var bytes = Files.readAllBytes(dir.resolve("manifest.json"));
            var tool = Toolchain.parse(target, bytes);
            var abi = Files.readAllBytes(dir.resolve("abi.zip"));
            if (!Catalog.digest(abi).equals(tool.abiSha256())) {
                throw new IOException("ABI digest mismatch for " + target);
            }
            files.put(Catalog.manifest(target), bytes);
            files.put(Catalog.abi(tool), abi);
        }
        var hashes = new TreeMap<String, String>();
        files.forEach((path, data) -> hashes.put(path, Catalog.digest(data)));
        files.put("catalog.json", json(new TreeMap<>(Map.of("schema", 1, "status", "candidate", "members", hashes))));
        var pending = Files.createTempFile(root, "catalog-", ".tmp");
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
            Catalog.read(pending);
            return Files.move(pending, root.resolve(Catalog.NAME), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static byte[] json(Object data) {
        return JsonOutput.toJson(data).getBytes(StandardCharsets.UTF_8);
    }
}
