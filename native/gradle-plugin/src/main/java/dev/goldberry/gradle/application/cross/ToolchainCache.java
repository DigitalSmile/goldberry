package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;

import org.gradle.api.logging.Logging;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.download.GithubDownload;

/// Content-addressed inputs. Only the caller can supply the expected digest.
record ToolchainCache(Path root, boolean offline) {
    private static final long MAX_JDK = 1L << 30;

    Path archive(Toolchain tool) throws IOException, InterruptedException {
        var url = tool.archive();
        return fetch(url, url.getPath().substring(url.getPath().lastIndexOf('/') + 1), tool.sha256(), MAX_JDK);
    }

    Path fetch(URI url, String name, String pin, long limit) throws IOException, InterruptedException {
        var file = root.resolve(Toolchain.pin(pin)).resolve(name);
        if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) <= limit
                && ArchiveFiles.sha256(file).equals(pin)) {
            return file;
        }
        boolean local = "file".equals(url.getScheme());
        if (!local && offline) {
            throw new IOException("Missing or corrupt " + file + ". Run without --offline to populate the cache.");
        }
        var pending = Files.createTempFile(Files.createDirectories(file.getParent()), "pending-", ".part");
        try {
            if (url.equals(Ghcr.CATALOG)) {
                Logging.getLogger(ToolchainCache.class).lifecycle("Downloading {} from {} by SHA-256", name, url);
                new Ghcr().download(pin, pending);
            } else if (local) {
                var source = Path.of(url);
                if (!Files.isRegularFile(source) || Files.size(source) > limit) {
                    throw new IOException("Missing or oversized " + source);
                }
                Files.copy(source, pending, StandardCopyOption.REPLACE_EXISTING);
            } else {
                if (!"https".equals(url.getScheme()) || url.getHost() == null || url.getUserInfo() != null) {
                    throw new IOException("Expected a public HTTPS URL for " + name);
                }
                var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30))
                        .followRedirects(HttpClient.Redirect.NORMAL).build();
                var logger = Logging.getLogger(ToolchainCache.class);
                logger.lifecycle("Downloading {}", name);
                GithubDownload.download(client, url, name, pending, limit,
                        (bytes, total) -> logger.info("{} received {} of {} bytes", name, bytes, total),
                        Duration.ofMinutes(20));
            }
            if (Files.size(pending) > limit || !ArchiveFiles.sha256(pending).equals(pin)) {
                throw new IOException(name + " failed SHA-256 verification");
            }
            Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return file;
        } finally {
            Files.deleteIfExists(pending);
        }
    }
}
