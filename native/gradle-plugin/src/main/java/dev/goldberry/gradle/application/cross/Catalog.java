package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.zip.ZipInputStream;

import dev.goldberry.gradle.application.HostTarget;

/// Reads a pinned candidate as data. No entry name becomes a filesystem path.
record Catalog(Map<String, Toolchain> tools, Map<String, byte[]> payload) {
    static final String NAME = "goldberry-toolchains.zip";
    static final int LIMIT = 8 << 20;
    private static final int MAX_MEMBERS = 1 + 2 * HostTarget.values().length;

    static Catalog read(Path zip) throws IOException {
        var files = new HashMap<String, byte[]>();
        try (var input = new ZipInputStream(Files.newInputStream(zip))) {
            int remaining = LIMIT;
            for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                var bytes = input.readNBytes(remaining + 1);
                remaining -= bytes.length;
                if (remaining < 0 || files.size() >= MAX_MEMBERS || files.put(entry.getName(), bytes) != null) {
                    throw new IOException("Oversized or duplicate toolchain ZIP member");
                }
            }
        }
        var index = Toolchain.json(require(files, "catalog.json"));
        files.remove("catalog.json");
        if (!Integer.valueOf(1).equals(index.get("schema")) || !"candidate".equals(index.get("status"))
                || !(index.get("members") instanceof Map<?, ?> members) || !members.keySet().equals(files.keySet())) {
            throw new IOException("Expected a complete schema 1 candidate catalog");
        }
        for (var file : files.entrySet()) {
            if (!digest(file.getValue()).equals(members.get(file.getKey()))) {
                throw new IOException("Catalog checksum mismatch for " + file.getKey());
            }
        }
        var tools = new HashMap<String, Toolchain>();
        var unused = new HashMap<>(files);
        for (var platform : HostTarget.values()) {
            var target = platform.classifier();
            var manifest = manifest(target);
            var tool = Toolchain.parse(target, require(files, manifest));
            var abi = abi(tool);
            if (!tool.abiSha256().equals(members.get(abi)) || files.get(abi).length == 0) {
                throw new IOException("Missing ABI measurements for " + target);
            }
            unused.remove(abi);
            unused.remove(manifest);
            tools.put(target, tool);
        }
        if (!unused.isEmpty()) {
            throw new IOException("Unexpected toolchain ZIP members");
        }
        return new Catalog(tools, files);
    }

    private static byte[] require(Map<String, byte[]> files, String name) throws IOException {
        var bytes = files.get(name);
        if (bytes == null || bytes.length == 0) {
            throw new IOException("Missing " + name);
        }
        return bytes;
    }

    static String manifest(String target) {
        return "manifests/" + target + "/candidate.json";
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
