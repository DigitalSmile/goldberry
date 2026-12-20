package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.zip.ZipInputStream;

import dev.goldberry.gradle.application.HostTarget;

/// Reads a pinned candidate as data. No entry name becomes a filesystem path.
record Catalog(int schema, Map<String, Map<String, Toolchain>> releases, Map<String, byte[]> payload) {
    static final String NAME = "goldberry-toolchains.zip";
    static final int LIMIT = 8 << 20;
    private static final int MAX_MEMBERS = 4096;

    static Catalog read(Path zip) throws IOException {
        var files = new HashMap<String, byte[]>();
        try (var input = new ZipInputStream(Files.newInputStream(zip))) {
            int remaining = LIMIT;
            for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                var bytes = input.readNBytes(remaining + 1);
                remaining -= bytes.length;
                if (remaining < 0 || files.size() >= MAX_MEMBERS || entry.getName().length() > 256
                        || files.put(entry.getName(), bytes) != null) {
                    throw new IOException("Oversized or duplicate toolchain ZIP member");
                }
            }
        }
        var index = Toolchain.json(require(files, "catalog.json"));
        files.remove("catalog.json");
        if (!(index.get("schema") instanceof Integer schema) || (schema != 1 && schema != 2)
                || !"candidate".equals(index.get("status"))
                || !(index.get("members") instanceof Map<?, ?> members) || !members.keySet().equals(files.keySet())) {
            throw new IOException("Expected a complete schema 1 or 2 candidate catalog");
        }
        for (var file : files.entrySet()) {
            if (!digest(file.getValue()).equals(members.get(file.getKey()))) {
                throw new IOException("Catalog checksum mismatch for " + file.getKey());
            }
        }
        var releases = new TreeMap<String, Map<String, Toolchain>>();
        var unused = new HashSet<>(files.keySet());
        for (var platform : HostTarget.values()) {
            var target = platform.classifier();
            var prefix = "manifests/" + target + "/";
            for (var name : files.keySet()) {
                if (!name.startsWith(prefix)) {
                    continue;
                }
                var tool = Toolchain.parse(target, require(files, name));
                var tools = releases.computeIfAbsent(tool.graal(), ignored -> new HashMap<>());
                if (!name.equals(manifest(schema, tool)) || tools.put(target, tool) != null) {
                    throw new IOException("Unexpected or duplicate manifest for " + target + " " + tool.tag());
                }
                var abi = abi(tool);
                if (!tool.abiSha256().equals(members.get(abi)) || files.get(abi).length == 0) {
                    throw new IOException("Missing ABI measurements for " + target + " " + tool.tag());
                }
                unused.remove(abi);
                unused.remove(name);
            }
        }
        if (releases.isEmpty() || !unused.isEmpty()) {
            throw new IOException("Missing manifests or unexpected toolchain ZIP members");
        }
        for (var tools : releases.values()) {
            var reference = tools.values().iterator().next();
            for (var platform : HostTarget.values()) {
                var tool = tools.get(platform.classifier());
                if (tool == null || !tool.tag().equals(reference.tag()) || !tool.java().equals(reference.java())) {
                    throw new IOException("Missing or mismatched " + platform.classifier() + " for " + reference.tag());
                }
            }
        }
        return new Catalog(schema, releases, files);
    }

    Map<String, Toolchain> select(String host, Properties release) throws IOException {
        var graal = release.getProperty("GRAALVM_VERSION");
        var tools = releases.get(graal);
        if (tools == null) {
            throw new IOException("No manifest for GraalVM CE " + graal + " on " + host
                    + ". Available CE releases: " + releases.keySet());
        }
        tools.get(host).match(release);
        return tools;
    }

    private static byte[] require(Map<String, byte[]> files, String name) throws IOException {
        var bytes = files.get(name);
        if (bytes == null || bytes.length == 0) {
            throw new IOException("Missing " + name);
        }
        return bytes;
    }

    static String manifest(String target, String tag) {
        return "manifests/" + target + "/" + tag + ".json";
    }

    private static String manifest(int schema, Toolchain tool) {
        return manifest(tool.target(), schema == 1 ? "candidate" : tool.tag());
    }

    byte[] manifest(Toolchain tool) {
        return payload.get(manifest(schema, tool));
    }

    static String abi(Toolchain tool) {
        return "abi/" + tool.abiSha256() + ".zip";
    }

    static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
