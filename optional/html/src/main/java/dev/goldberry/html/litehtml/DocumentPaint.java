package dev.goldberry.html.litehtml;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.assets.BundledFont;
import dev.goldberry.content.ImageSource;
import dev.goldberry.css.Corners;
import dev.goldberry.css.Corners.Radius;
import dev.goldberry.image.Image;
import dev.goldberry.paint.Frame;
import dev.goldberry.paint.Gradient;
import dev.goldberry.paint.Layer;
import dev.goldberry.paint.Path;
import dev.goldberry.paint.stroke.Stroke;
import dev.goldberry.text.font.Font;

/// Records the HTML engine's drawing callbacks and replays them into Goldberry.
final class DocumentPaint implements AutoCloseable {

    private static final int MAX_ROW_BYTES = 4096;
    private static final int MAX_BATCH_BYTES = 8 * 1024 * 1024;
    private static final MemorySegment BATCH_PREFIX =
            MemorySegment.ofArray("BATCH\t".getBytes(StandardCharsets.US_ASCII));
    private static final ValueLayout.OfInt BATCH_LENGTH = JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    private final @Nullable Observer observer;
    private final ImageSource imageSource;
    private final Map<String, Optional<Image>> images = new HashMap<>();
    private final Map<Double, Font> fonts = new HashMap<>();
    private final ArrayDeque<Clip> clips = new ArrayDeque<>();
    private final List<Consumer<Frame>> commands = new ArrayList<>();
    private final Map<String, Integer> counts = new HashMap<>();
    private final Set<String> stylesheets = new LinkedHashSet<>();
    private final Set<String> requestedImages = new LinkedHashSet<>();
    private int roundedClips;
    private int nestedRoundedClips;
    private long frames;
    private boolean drawing;
    private boolean inFrame;
    private int paintCallbacks;
    private int paintRows;
    private int lookupCallbacks;
    private long paintBytes;
    private long lookupBytes;
    private int batches;
    private @Nullable WidthStats widthStats;
    private @Nullable Throwable failure;

    DocumentPaint(@Nullable Observer observer, ImageSource imageSource) {
        this.observer = observer;
        this.imageSource = Objects.requireNonNull(imageSource, "images");
    }

    // Exceptions must return through the downcall before the test rethrows them.
    @SuppressWarnings("restricted") // The synchronous callback bounds the borrowed bytes before reading them.
    double exchange(MemorySegment address, long length) {
        if (failure != null) {
            return -1;
        }
        try {
            if (address.equals(MemorySegment.NULL) || length < 1 || length > MAX_BATCH_BYTES) {
                throw new IllegalArgumentException("invalid probe callback length " + length);
            }
            var bytes = address.reinterpret(length);
            if (length >= BATCH_PREFIX.byteSize()
                    && bytes.get(JAVA_BYTE, 0) == 'B'
                    && bytes.asSlice(0, BATCH_PREFIX.byteSize()).mismatch(BATCH_PREFIX) == -1) {
                if (!drawing || paintCallbacks != 0) {
                    throw new IllegalStateException("unexpected probe drawing batch");
                }
                paintCallbacks++;
                paintBytes += length;
                batches++;
                decodeBatch(bytes.asSlice(BATCH_PREFIX.byteSize()), row -> accept(row, 0, true));
                return 0;
            }
            if (length > MAX_ROW_BYTES) {
                throw new IllegalArgumentException("invalid probe row length " + length);
            }
            return accept(text(bytes), length, false);
        } catch (Throwable problem) {
            failure = problem;
            return -1;
        }
    }

    static void decodeBatch(MemorySegment bytes, Consumer<String> receive) {
        for (long offset = 0; offset < bytes.byteSize(); ) {
            if (bytes.byteSize() - offset < Integer.BYTES) {
                throw new IllegalArgumentException("truncated probe row length");
            }
            int length = bytes.get(BATCH_LENGTH, offset);
            offset += Integer.BYTES;
            if (length <= 0 || length > MAX_ROW_BYTES || length > bytes.byteSize() - offset) {
                throw new IllegalArgumentException("invalid probe batch row length " + length);
            }
            receive.accept(text(bytes.asSlice(offset, length)));
            offset += length;
        }
    }

    private static String text(MemorySegment bytes) {
        return new String(bytes.toArray(JAVA_BYTE), StandardCharsets.UTF_8);
    }

    void verifyCallbacks() {
        if (failure != null) {
            throw new AssertionError("litehtml callback failed", failure);
        }
        if (!clips.isEmpty()) {
            throw new AssertionError("litehtml left clips open");
        }
    }

    void verifyFrames() {
        verifyFrames(2);
    }

    void verifyFrames(long expected) {
        verifyCallbacks();
        if (inFrame || frames != expected) {
            throw new AssertionError("litehtml produced " + frames + " completed frames, expected " + expected);
        }
    }

    Transport transport() {
        return new Transport(paintCallbacks, paintRows, lookupCallbacks, paintBytes, lookupBytes, batches);
    }

    record Transport(
            int paintCallbacks, int paintRows, int lookupCallbacks, long paintBytes, long lookupBytes, int batches) {}

    WidthStats widthStats() {
        var stats = widthStats;
        if (stats == null) {
            throw new IllegalStateException("missing probe width stats");
        }
        return stats;
    }

    record WidthStats(long attempts, long hits, long entries, long keyBytes) {}

    interface Observer {
        void begin(int width, int height);

        void ready();

        default double interaction(String command, String[] fields) {
            throw new IllegalStateException("unexpected probe interaction " + command);
        }

        void end(DocumentPaint paint);
    }

    int calls(String command) {
        return counts.getOrDefault(command, 0);
    }

    int nestedRoundedClips() {
        return nestedRoundedClips;
    }

    Set<String> stylesheets() {
        return Set.copyOf(stylesheets);
    }

    Set<String> requestedImages() {
        return Set.copyOf(requestedImages);
    }

    void replay(Frame frame) {
        verifyCallbacks();
        commands.forEach(command -> command.accept(frame));
    }

    private double accept(String message, long length, boolean batched) {
        var command = message.split("\t", 2)[0];
        // Text occupies the tail so a tab in a glyph run remains a glyph input.
        var fields = message.split(
                "\t",
                switch (command) {
                    case "WIDTH" -> 3;
                    case "TEXT" -> 6;
                    case "LOAD_IMAGE", "IMAGE_WIDTH", "IMAGE_HEIGHT" -> 2;
                    case "IMAGE" -> 6;
                    case "SEMANTIC" -> 6;
                    case "LINK" -> 3;
                    case "HIT" -> 4;
                    default -> -1;
                });
        switch (command) {
            case "CLIP_HIT" -> {
                if (batched || observer == null || inFrame || fields.length != 15) {
                    throw new IllegalStateException("unexpected probe clip hit query");
                }
                return rect(fields).path(corners(fields)).contains(number(fields, 13), number(fields, 14)) ? 1 : 0;
            }
            case "BEGIN", "READY", "WIDTH_STATS", "END" -> {
                if (batched || observer == null) {
                    throw new IllegalStateException("unexpected probe frame boundary " + command);
                }
                boundary(observer, command, fields);
                return 0;
            }
            case "SEMANTIC", "LINK", "REGION", "POINT_COUNT", "POINT_X", "POINT_Y", "HIT" -> {
                if (batched || observer == null || widthStats == null) {
                    throw new IllegalStateException("unexpected probe interaction " + command);
                }
                return observer.interaction(command, fields);
            }
            case "FONT", "WIDTH", "CSS", "LOAD_IMAGE", "IMAGE_WIDTH", "IMAGE_HEIGHT" -> {
                if (batched || (observer != null && !inFrame)) {
                    throw new IllegalStateException("unexpected probe layout callback " + command);
                }
                lookupCallbacks++;
                lookupBytes += length;
            }
            default -> {
                if ((observer != null && !drawing) || (!batched && batches != 0)) {
                    throw new IllegalStateException("unexpected probe paint callback " + command);
                }
                paintRows++;
                if (!batched) {
                    paintCallbacks++;
                    paintBytes += length;
                }
            }
        }
        counts.merge(command, 1, Integer::sum);
        switch (command) {
            case "FONT" -> {
                return metric(font(number(fields, 1)), fields[2]);
            }
            case "WIDTH" -> {
                return font(number(fields, 1)).widthOf(fields[2]);
            }
            case "TEXT" -> {
                var font = font(number(fields, 3));
                var x = number(fields, 1);
                var baseline = number(fields, 2) + font.ascent();
                var color = color(fields, 4);
                var text = fields[5];
                add(frame -> font.draw(frame, x, baseline, text, color));
            }
            case "CSS" -> {
                stylesheets.add(fields[1]);
                return fields[1].equals("fixture.css") ? 1 : 0;
            }
            case "LOAD_IMAGE" -> {
                return image(fields[1]).isPresent() ? 1 : 0;
            }
            case "IMAGE_WIDTH" -> {
                return image(fields[1]).map(Image::width).orElse(0);
            }
            case "IMAGE_HEIGHT" -> {
                return image(fields[1]).map(Image::height).orElse(0);
            }
            case "IMAGE" -> {
                var image = image(fields[5]).orElseThrow(() -> new IllegalArgumentException("unresolved paint image"));
                var rect = rect(fields);
                add(frame -> frame.drawImage(image, rect.x(), rect.y(), rect.width(), rect.height()));
            }
            case "RECT" -> {
                var rect = rect(fields);
                var color = color(fields, 5);
                add(frame -> frame.fillPath(rect.path(), color));
            }
            case "BORDER" -> {
                var rect = rect(fields);
                var width = number(fields, 5);
                var radius = number(fields, 6);
                var color = color(fields, 7);
                // The stroke is centred on the path rather than inset by itself.
                var path = rect.inset(width / 2).path(Corners.all(radius).shrunkBy(width / 2));
                add(frame -> frame.strokePath(path, Stroke.of(width), color));
            }
            case "LINEAR" -> {
                var rect = rect(fields);
                var stops = new ArrayList<Gradient.Stop>();
                for (int i = 9; i < fields.length; i += 2) {
                    stops.add(new Gradient.Stop(number(fields, i), color(fields, i + 1)));
                }
                var gradient = new Gradient.Linear(
                        number(fields, 5), number(fields, 6), number(fields, 7), number(fields, 8), stops);
                add(frame -> frame.fillPath(rect.path(), gradient));
            }
            case "PUSH_CLIP" -> pushClip(fields);
            case "POP_CLIP" -> popClip();
            default -> throw new IllegalArgumentException("unknown probe callback " + command);
        }
        return 0;
    }

    private void boundary(Observer target, String command, String[] fields) {
        switch (command) {
            case "BEGIN" -> {
                if (inFrame) {
                    throw new IllegalStateException("unexpected probe frame start");
                }
                counts.clear();
                commands.clear();
                paintCallbacks = paintRows = lookupCallbacks = batches = 0;
                paintBytes = lookupBytes = 0;
                widthStats = null;
                inFrame = true;
                target.begin(Integer.parseInt(fields[1]), Integer.parseInt(fields[2]));
            }
            case "READY" -> {
                if (!inFrame || drawing) {
                    throw new IllegalStateException("unexpected probe layout finish");
                }
                drawing = true;
                target.ready();
            }
            case "WIDTH_STATS" -> {
                if (!drawing || widthStats != null || fields.length != 5) {
                    throw new IllegalStateException("unexpected probe width stats");
                }
                widthStats = new WidthStats(
                        Long.parseLong(fields[1]),
                        Long.parseLong(fields[2]),
                        Long.parseLong(fields[3]),
                        Long.parseLong(fields[4]));
            }
            case "END" -> {
                if (!drawing) {
                    throw new IllegalStateException("unexpected probe frame end");
                }
                verifyCallbacks();
                var widths = widthStats();
                if (widths.hits() < 0
                        || widths.attempts() < widths.hits()
                        || widths.attempts() - widths.hits() != calls("WIDTH")
                        || widths.entries() < 0
                        || widths.keyBytes() < 0) {
                    throw new IllegalStateException("invalid probe width stats " + widths);
                }
                target.end(this);
                drawing = false;
                inFrame = false;
                frames++;
            }
            default -> throw new AssertionError(command);
        }
    }

    private void pushClip(String[] fields) {
        var corners = corners(fields);
        var rounded = !corners.isSquare();
        if (rounded) {
            if (roundedClips > 0) {
                nestedRoundedClips++;
            }
            roundedClips++;
        }
        clips.addLast(new Clip(rect(fields).path(corners), rounded, new ArrayList<>()));
    }

    private void popClip() {
        var clip = clips.removeLast();
        if (clip.rounded()) {
            roundedClips--;
        }
        add(frame -> {
            try (var layer = Layer.of(frame.pixelSize())) {
                layer.paint(frame.scale(), child -> {
                    clip.commands().forEach(command -> command.accept(child));
                    child.keepInside(clip.path(), false);
                });
                frame.drawLayer(0, 0, layer, 1);
            }
        });
    }

    private void add(Consumer<Frame> command) {
        var clip = clips.peekLast();
        (clip == null ? commands : clip.commands()).add(command);
    }

    private Font font(double size) {
        return fonts.computeIfAbsent(size, value -> Font.bundled(BundledFont.UI, value));
    }

    private Optional<Image> image(String name) {
        if (name.isEmpty()) {
            return Optional.empty();
        }
        requestedImages.add(name);
        return images.computeIfAbsent(name, key -> Optional.ofNullable(imageSource.image(key)));
    }

    private static double metric(Font font, String name) {
        return switch (name) {
            case "ascent" -> font.ascent();
            case "descent" -> font.descent();
            case "height" -> font.lineHeight();
            case "x_height" -> font.xHeight();
            default -> throw new IllegalArgumentException("unknown probe font metric " + name);
        };
    }

    private static Rect rect(String[] fields) {
        return new Rect(number(fields, 1), number(fields, 2), number(fields, 3), number(fields, 4));
    }

    private static Corners corners(String[] fields) {
        return new Corners(radius(fields, 5), radius(fields, 7), radius(fields, 9), radius(fields, 11));
    }

    private static Radius radius(String[] fields, int index) {
        return new Radius(number(fields, index), number(fields, index + 1), 0, 0);
    }

    private static double number(String[] fields, int index) {
        var value = Double.parseDouble(fields[index]);
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("non-finite probe coordinate");
        }
        return value;
    }

    private static int color(String[] fields, int index) {
        return Integer.parseUnsignedInt(fields[index]);
    }

    @Override
    public void close() {
        try {
            fonts.values().forEach(Font::close);
        } finally {
            commands.clear();
            clips.clear();
            images.clear();
        }
    }

    private record Clip(Path path, boolean rounded, List<Consumer<Frame>> commands) {}

    private record Rect(double x, double y, double width, double height) {

        Rect inset(double inset) {
            return new Rect(x + inset, y + inset, width - inset * 2, height - inset * 2);
        }

        Path path() {
            return Path.rect(x, y, width, height);
        }

        Path path(Corners corners) {
            return Path.roundRect(x, y, width, height, corners);
        }
    }
}
