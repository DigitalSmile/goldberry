package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/// Runs directly from source before Gradle or Native Image starts on a hosted runner.
final class Fingerprint {
    public static void main(String[] args) throws IOException, NoSuchAlgorithmException {
        var release = Path.of(System.getProperty("java.home"), "release");
        var image = System.getenv("ImageVersion");
        if (image == null || image.isBlank()) {
            throw new IOException("Missing hosted runner ImageVersion");
        }
        var key = key(System.getProperty("os.version"), image, Files.readAllBytes(release));
        Files.writeString(Path.of(System.getenv("GITHUB_OUTPUT")), "key=" + key + "\n", StandardOpenOption.APPEND);
    }

    static String key(String os, String image, byte[] release) throws NoSuchAlgorithmException {
        var digest = MessageDigest.getInstance("SHA-256");
        digest.update((os + "\n" + image + "\n").getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest.digest(release));
    }
}
