package dev.goldberry;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.CopyOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

/// A window's picture written to a file: what `--capture=` and
/// [Host#capture(Path)] share.
final class Captures {

    private Captures() {}

    /// Writes `window`'s last frame to `path` as a PNG, making the directories
    /// on the way.
    ///
    /// @return false when the window has no frame to capture yet
    /// @throws UncheckedIOException when the file cannot be written
    static boolean write(Window window, Path path) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(path, "path");
        var picture = window.capture();
        if (picture.isEmpty()) {
            return false;
        }
        try {
            replace(path, picture.get().encodePng(), Files::move);
            return true;
        } catch (IOException e) {
            throw new UncheckedIOException(path + " could not be written", e);
        }
    }

    @FunctionalInterface
    interface Mover {
        void move(Path from, Path to, CopyOption... options) throws IOException;
    }

    static void replace(Path path, byte[] png, Mover mover) throws IOException {
        var parent = path.toAbsolutePath().getParent();
        if (parent == null) {
            throw new IOException("A capture needs a file name");
        }
        Files.createDirectories(parent);
        var partial = Files.createTempFile(parent, ".goldberry-", ".png");
        try {
            Files.write(partial, png);
            mover.move(partial, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(partial);
        }
    }
}
