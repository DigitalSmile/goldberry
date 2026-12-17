package dev.goldberry.guest.probe.linux;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_16BE;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/// Reads the seed independently of libarchive, without mounting a filesystem.
public final class NoCloudSeedTest {
    private NoCloudSeedTest() {}

    public static void main(String[] args) throws IOException {
        var directory = Files.createTempDirectory("nocloud");
        var output = directory.resolve("seed.iso");
        try {
            reject(output, "test\nlocal-hostname: injected", "#cloud-config\n");
            reject(output, "test", "a\0b");
            reject(output, "test", "☕".repeat(1 << 19));
            var script = "#!/bin/sh\necho " + "☕".repeat(8192) + "\n";
            NoCloudSeed.write(output, "test-01", script);
            try {
                NoCloudSeed.write(output, "test-02", "#cloud-config\n");
                throw new AssertionError("Replaced an existing seed");
            } catch (FileAlreadyExistsException expected) {
                var expectedFiles = Map.of("meta-data", "instance-id: 'test-01'\n",
                        "user-data", script, "network-config", "version: 2\nethernets: {}\n");
                if (!readSeed(Files.readAllBytes(output)).equals(expectedFiles)) {
                    throw new AssertionError("Incorrect NoCloud seed contents");
                }
            }
        } finally {
            Files.deleteIfExists(output);
            Files.delete(directory);
        }
    }

    private static void reject(Path output, String id, String text) throws IOException {
        try {
            NoCloudSeed.write(output, id, text);
            throw new AssertionError("Accepted invalid seed input");
        } catch (IllegalArgumentException expected) {
            if (Files.exists(output)) {
                throw new AssertionError("Published an invalid seed");
            }
        }
    }

    private static Map<String, String> readSeed(byte[] image) {
        int sector = 2048;
        if (!new String(image, 16 * sector + 40, 32, US_ASCII).strip().equals("CIDATA")) {
            throw new AssertionError("Missing CIDATA label");
        }
        // Joliet preserves the lowercase names. The root record starts at byte 156.
        var iso = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN);
        int root = iso.getInt(17 * sector + 156 + 2) * sector;
        var files = new HashMap<String, String>();
        for (int i = root; image[i] != 0; i += Byte.toUnsignedInt(image[i])) {
            int length = Byte.toUnsignedInt(image[i + 32]);
            if (length > 1) {
                var name = new String(image, i + 33, length, UTF_16BE);
                var text = new String(image, iso.getInt(i + 2) * sector, iso.getInt(i + 10), UTF_8);
                if (files.put(name, text) != null) {
                    throw new AssertionError("Duplicate seed entry " + name);
                }
            }
        }
        return files;
    }
}
