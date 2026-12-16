package dev.goldberry.gradle.application.archive;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;

import dev.goldberry.gradle.application.download.GithubDownload;
import dev.goldberry.gradle.application.progress.BuildProgress;

/// Retrieves one pinned release ZIP. Only verified bytes can replace a cache entry.
record ReleaseArchives(Path cache, boolean offline, URI base) {
    ReleaseArchives(Path cache, boolean offline) {
        this(cache, offline, URI.create("https://github.com/DigitalSmile/goldberry/releases/download/"));
    }

    void fetch(NativeArchive archive, String pin, Path snapshot, BuildProgress progress) throws IOException {
        if (!archive.version().matches("[0-9]{4}\\.[1-9][0-9]*(?:\\.[1-9][0-9]*)?")) {
            throw new IOException("Only numbered releases have downloads. Set -Pgoldberry.nativeArchives=<directory>.");
        }
        var name = archive.name();
        var directory = cache.resolve(pin);
        var cached = directory.resolve(name);
        if (Files.isRegularFile(cached, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.size(cached) <= NativeArchive.MAX_BYTES && NativeArchive.verifiedCopy(cached, snapshot, pin)) {
                progress.verified(true, Files.size(snapshot));
                return;
            }
            Files.deleteIfExists(snapshot);
            if (offline) {
                throw new IOException("Cached ZIP failed SHA-256 verification. Run without --offline to replace it.");
            }
        } else if (offline) {
            throw new IOException("No cached ZIP for this SHA-256. Run without --offline or set -Pgoldberry.nativeArchives.");
        }

        progress.downloading();
        var uri = base.resolve("v" + archive.version() + "/" + name);
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        var pending = Files.createTempFile(Files.createDirectories(directory), "download-", ".part");
        try {
            GithubDownload.download(client, uri, name, pending, NativeArchive.MAX_BYTES, progress::transfer);
            if (!NativeArchive.verifiedCopy(pending, snapshot, pin)) {
                throw new IOException("Downloaded ZIP failed SHA-256 verification. Check the trusted release manifest.");
            }
            Files.move(pending, cached, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            progress.verified(false, Files.size(snapshot));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Release archive download interrupted.");
        } finally {
            Files.deleteIfExists(pending);
        }
    }
}
