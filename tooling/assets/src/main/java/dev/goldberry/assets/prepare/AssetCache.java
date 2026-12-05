package dev.goldberry.assets.prepare;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.CopyOption;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import dev.goldberry.assets.download.Downloader;

/// Fetches pinned archives and proves they are the ones that were pinned.
///
/// The cache is the reason a build that downloads 90 MB of fonts is tolerable:
/// an archive whose checksum already matches is not fetched again, so the cost
/// is paid once per checkout rather than once per build.
///
/// The checksum is not an integrity nicety. It is the difference between "we
/// pinned a version" and "we pinned an artifact": GitHub permits a release asset
/// to be replaced and a tag to be moved, and a font that changed underneath us
/// would change how every application renders, with no version number moving to
/// say so.
///
/// Closing the cache closes its [Downloader].
public final class AssetCache implements AutoCloseable {

    /// Moves a checked download into place with the requested copy options.
    @FunctionalInterface
    interface Mover {
        void move(Path partial, Path target, CopyOption... options) throws IOException;
    }

    private final Path directory;
    private final Downloader downloader;
    private final Mover mover;

    public AssetCache(Path directory) {
        this(directory, Downloader.standard());
    }

    /// A cache that downloads through `downloader` — a test's, or the build's.
    public AssetCache(Path directory, Downloader downloader) {
        this(directory, downloader, Files::move);
    }

    AssetCache(Path directory, Downloader downloader, Mover mover) {
        this.directory = directory;
        this.downloader = downloader;
        this.mover = mover;
    }

    /// Returns the archive's path, downloading it only if what is on disk is not
    /// already the right bytes.
    ///
    /// A transient failure is retried by the [Downloader]; a wrong hash is not.
    ///
    /// @throws IOException if the download fails, or succeeds and hashes wrong
    public Path fetch(Asset asset) throws IOException {
        var target = directory.resolve(asset.archiveName());
        if (Files.isRegularFile(target) && sha256(target).equals(asset.sha256())) {
            return target;
        }

        Files.createDirectories(directory);
        // Downloaded beside the target and moved into place, so an interrupted
        // build leaves no half-file that the next one would treat as a cache hit
        // -- it would fail the checksum, but it would fail it every time, and the
        // error would be about corruption rather than about being interrupted.
        var partial = Files.createTempFile(directory, asset.name(), ".part");
        try {
            System.out.println("  downloading " + asset.name() + " from " + asset.url());
            downloader.copyTo(URI.create(asset.url()), partial);
            var actual = sha256(partial);
            if (!actual.equals(asset.sha256())) {
                throw new IOException(
                        asset.name() + ": expected SHA-256 " + asset.sha256()
                                + " but " + asset.url() + " hashed to " + actual
                                + ".\nThe upstream release changed, or the download was corrupted."
                                + " Do not update the checksum without establishing which.");
            }
            try {
                // Readers must see the previous archive or the verified replacement.
                mover.move(partial, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (FileSystemException e) {
                // Two builds fetching one archive at once, as two modules'
                // tasks do on a cold cache: Windows refuses to replace a file
                // the other has open to hash it. What it has open is the same
                // archive, checked, so it is the cache hit this one was after.
                if (!(Files.isRegularFile(target) && sha256(target).equals(asset.sha256()))) {
                    throw e;
                }
            }
            return target;
        } finally {
            Files.deleteIfExists(partial);
        }
    }

    /// Closes the downloader, and with the standard one its `HttpClient`.
    @Override
    public void close() {
        downloader.close();
    }

    /// Downloads a small text file — a licence — straight into memory.
    public String fetchText(String url) throws IOException {
        return new String(downloader.readAll(URI.create(url)), StandardCharsets.UTF_8);
    }

    /// The SHA-256 of a file, as lowercase hex.
    public static String sha256(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("a JDK without SHA-256", e);
        }
        try (var in = Files.newInputStream(file)) {
            var buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
