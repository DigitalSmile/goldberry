package dev.goldberry.gradle.application.guest;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Locale;
import java.util.Properties;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.download.GithubDownload;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

/// Host package identity pinned independently of the application plugin release.
record GuestEngine(String version, String abi, String host, String sha256) {
    static final long MAX_ARCHIVE = 512L << 20;
    private static final String LOCAL = "Set -Pgoldberry.guestEngine.archive=<file> and "
            + "-Pgoldberry.guestEngine.sha256=<trusted SHA-256> together for a local archive.";

    static GuestEngine select(String classifier, Path archive, String digest) throws IOException {
        var host = GuestTarget.defaultForHost(classifier).orElseThrow(() ->
                new IOException("No Goldberry guest engine for host " + classifier + ".")).id();
        var pins = new Properties();
        try (var input = GuestEngine.class.getResourceAsStream("/dev/goldberry/gradle/guest-engine.properties")) {
            if (input == null) {
                throw new IOException("Missing bundled guest engine metadata.");
            }
            pins.load(input);
        }
        var version = pins.getProperty("version", "");
        var abi = pins.getProperty("abi", "");
        if (!version.matches("[0-9]+\\.[0-9]+\\.[0-9]+") || !abi.matches("[1-9][0-9]*")) {
            throw new IOException("Invalid bundled guest engine identity.");
        }
        if ((archive == null) != (digest == null)) {
            throw new IOException(LOCAL);
        }
        var pin = archive == null ? pins.getProperty("sha256." + host) : digest;
        if (pin == null || !pin.matches("[0-9a-fA-F]{64}")) {
            throw new IOException("No valid SHA-256 pin for guest engine " + version + " on " + host + ". " + LOCAL);
        }
        return new GuestEngine(version, abi, host, pin.toLowerCase(Locale.ROOT));
    }

    URI release() {
        return URI.create("https://github.com/DigitalSmile/goldberry/releases/download/guest-engine-" + version
                + "/goldberry-engine-" + host + ".tar.gz");
    }

    Path install(Path cache, Path local, boolean offline) throws IOException {
        var parent = Files.createDirectories(cache.resolve(version).resolve(host));
        var root = parent.resolve(sha256);
        var lock = parent.resolve(sha256 + ".lock");
        // In-process contenders must wait before taking the cross-process lock.
        synchronized (parent.toRealPath().resolve(sha256).toString().intern()) {
            try (var channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS); var lease = channel.lock()) {
                if (!lease.isValid()) {
                    throw new IOException("Lost guest engine cache lock.");
                }
                var archive = new GuestEngineArchive(this);
                if (Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
                    return root.resolve(archive.check(root, false));
                }
                if (local == null && offline) {
                    throw new IOException("No cached guest engine for " + host + " in --offline mode. " + LOCAL);
                }
                return ArchiveFiles.publish(root, (temporary, result) -> {
                    Files.setPosixFilePermissions(result, PosixFilePermissions.fromString("rwx------"));
                    var target = result.resolve(GuestEngineArchive.SNAPSHOT);
                    if (local == null) {
                        download(target);
                    } else {
                        if (!Files.isRegularFile(local, LinkOption.NOFOLLOW_LINKS) || Files.size(local) > MAX_ARCHIVE) {
                            throw new IOException("Expected a local guest engine archive of at most 512 MiB.");
                        }
                        try (var source = Files.newInputStream(local, LinkOption.NOFOLLOW_LINKS)) {
                            ArchiveFiles.copyAtMost(source, target, MAX_ARCHIVE);
                            if (source.read() != -1) {
                                throw new IOException("Guest engine archive exceeds 512 MiB.");
                            }
                        }
                    }
                    return archive.check(result, true);
                });
            }
        }
    }

    private void download(Path target) throws IOException {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        try {
            GithubDownload.download(client, release(), "guest engine for " + host, Files.createFile(target), MAX_ARCHIVE);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Guest engine download interrupted.");
        }
    }
}
