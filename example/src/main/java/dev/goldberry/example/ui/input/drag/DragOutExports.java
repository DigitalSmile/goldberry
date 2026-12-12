package dev.goldberry.example.ui.input.drag;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.goldberry.image.Image;
import dev.goldberry.input.dragout.DragOffer;

/// The offers behind the drag-out card: the picture as a PNG and the note as
/// text, each also written to a file when its drag starts, for the targets that
/// take only files.
///
/// The files go to one folder, made the first time one is needed, and are
/// removed when the application exits. A folder that cannot be written leaves
/// the file out and keeps the rest of the offer.
public final class DragOutExports {

    private static final Logger LOG = LoggerFactory.getLogger(DragOutExports.class);

    /// The note's text.
    public static final String NOTE = "A note dragged out of the Goldberry showcase.";

    /// The picture's size, in pixels.
    public static final int PICTURE_WIDTH = 192;

    public static final int PICTURE_HEIGHT = 120;

    private final @Nullable Path parent;

    private @Nullable Path made;

    private @Nullable Image picture;

    private DragOutExports(@Nullable Path parent) {
        this.parent = parent;
    }

    /// Offers whose files are written to a temporary folder of their own,
    /// removed at exit.
    static DragOutExports temporary() {
        return new DragOutExports(null);
    }

    /// Offers whose files are written to a private subdirectory of the existing `folder`.
    public static DragOutExports in(Path folder) {
        return new DragOutExports(Objects.requireNonNull(folder, "folder"));
    }

    /// What a drag of `keepsake` carries out of the window.
    public DragOffer offer(Keepsake keepsake) {
        return switch (keepsake) {
            case PICTURE -> withFile(DragOffer.image(this::png), keepsake, this::png);
            case NOTE -> withFile(DragOffer.text(NOTE), keepsake, () -> (NOTE + "\n").getBytes(StandardCharsets.UTF_8));
        };
    }

    /// The landscape the card shows and the offer encodes, painted once.
    Image picture() {
        var painted = picture;
        if (painted == null) {
            painted = Landscape.paint(PICTURE_WIDTH, PICTURE_HEIGHT);
            picture = painted;
        }
        return painted;
    }

    private byte[] png() {
        return picture().encodePng();
    }

    /// `offer`, also offering the file `bytes` are written to now, or `offer`
    /// alone when the file cannot be written.
    private DragOffer withFile(DragOffer offer, Keepsake keepsake, Supplier<byte[]> bytes) {
        try {
            var file = folder().resolve(keepsake.fileName());
            file.toFile().deleteOnExit();
            Files.write(file, bytes.get());
            return offer.withFiles(file);
        } catch (IOException | UncheckedIOException e) {
            LOG.warn("Could not write {} for a drag out; offering it without the file", keepsake.fileName(), e);
            return offer;
        }
    }

    private Path folder() throws IOException {
        var known = made;
        if (known == null) {
            var prefix = "goldberry-drag-out-";
            known = parent == null ? Files.createTempDirectory(prefix) : Files.createTempDirectory(parent, prefix);
            known.toFile().deleteOnExit();
            made = known;
        }
        return known;
    }
}
