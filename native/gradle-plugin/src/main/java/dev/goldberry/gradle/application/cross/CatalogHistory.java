package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.gradle.api.logging.Logging;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Serializes pinned and moving decisions for one signer, outside Gradle's evictable cache.
final class CatalogHistory implements AutoCloseable {
    private static final Duration INTERVAL = Duration.ofDays(1);

    record Snapshot(String pin, SignedCatalog signed) {}

    @FunctionalInterface
    interface Source {
        String download(Path pending) throws IOException, InterruptedException;
    }

    private final PublicKey trusted;
    private final Path current;
    private final Path stamp;
    private final FileChannel channel;
    private final FileLock lock;

    CatalogHistory(Path history, PublicKey trusted) throws IOException {
        this.trusted = trusted;
        var directory = Files.createDirectories(history.resolve(Catalog.digest(trusted.getEncoded())));
        current = directory.resolve(Catalog.NAME);
        stamp = directory.resolve("stable.sha256");
        channel = FileChannel.open(directory.resolve("update.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            lock = channel.lock();
        } catch (IOException | OverlappingFileLockException busy) {
            channel.close();
            throw new IOException("Cannot lock the signed catalog history. Retry after other builds finish.", busy);
        }
    }

    @Override
    public void close() throws IOException {
        try (channel) {
            if (lock.isValid()) lock.release();
        }
    }

    SignedCatalog pinned(ToolchainCache cache, URI source, String pin, Clock clock)
            throws IOException, InterruptedException {
        // A stable refresh can also seed a later offline build pinned by digest.
        if (Files.isRegularFile(current) && ArchiveFiles.sha256(current).equals(pin)) {
            return SignedCatalog.read(current, trusted, clock.instant());
        }
        var zip = cache.fetch(source, Catalog.NAME, pin, Catalog.LIMIT);
        var pending = Files.createTempFile(current.getParent(), "catalog-", ".part");
        try {
            Files.copy(zip, pending, StandardCopyOption.REPLACE_EXISTING);
            return install(pending, pin, clock.instant(), false);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    Snapshot stable(Clock clock, boolean offline, boolean refresh, Source source) throws IOException, InterruptedException {
        var cached = published();
        var now = clock.instant();
        if (cached != null && cached.signed().validAt(now)) {
            var age = Duration.between(Files.getLastModifiedTime(stamp).toInstant(), now);
            if (offline || !refresh && !age.isNegative() && age.compareTo(INTERVAL) < 0) return cached;
        }
        if (offline) throw new IOException("Missing or expired stable catalog for this key. Run without --offline first.");

        var pending = Files.createTempFile(current.getParent(), "stable-", ".part");
        try {
            String pin;
            try {
                pin = source.download(pending);
            } catch (Ghcr.Unavailable unavailable) {
                if (cached == null || !cached.signed().validAt(clock.instant())) throw unavailable;
                Logging.getLogger(CatalogHistory.class).warn("{} — using verified catalog revision {} ({})",
                        unavailable.getMessage(), cached.signed().revision(), cached.pin());
                return cached;
            }
            now = clock.instant();
            var signed = install(pending, pin, now, true);
            Files.writeString(pending, pin, StandardOpenOption.CREATE_NEW);
            Files.setLastModifiedTime(pending, FileTime.from(now));
            Files.move(pending, stamp, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return new Snapshot(pin, signed);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    // An explicit pin can advance history without ever having been promoted to stable.
    private Snapshot published() throws IOException {
        if (!Files.isRegularFile(stamp) || Files.size(stamp) != 64 || !Files.isRegularFile(current)
                || Files.size(current) > Catalog.LIMIT) return null;
        var pin = Files.readString(stamp);
        if (!pin.equals(ArchiveFiles.sha256(current))) return null;
        var signed = SignedCatalog.authenticate(current, trusted);
        Qualification.require(signed);
        return new Snapshot(pin, signed);
    }

    private SignedCatalog install(Path pending, String pin, Instant now, boolean stable) throws IOException {
        if (!ArchiveFiles.sha256(pending).equals(pin)) throw new IOException("Signed catalog SHA-256 mismatch");
        var next = SignedCatalog.read(pending, trusted, now);
        var previous = next.checkPrevious(current, trusted);
        if (stable) Qualification.require(next, previous);
        // Commit withdrawals even when the requested route will subsequently fail selection.
        Files.move(pending, current, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        return next;
    }
}
