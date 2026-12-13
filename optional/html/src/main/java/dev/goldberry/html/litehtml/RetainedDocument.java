package dev.goldberry.html.litehtml;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.content.ImageSource;
import dev.goldberry.image.Image;
import dev.goldberry.paint.Frame;
import dev.goldberry.render.PixelBuffer;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.render.model.PhysicalSize;
import dev.goldberry.render.model.PixelFormat;

/// Owns a retained litehtml document and the foreign call resources it borrows.
/// Open, lay out, and close it on the same worker. A finished snapshot can
/// be sent to another thread. Replace the document after a failed layout.
public final class RetainedDocument implements AutoCloseable {

    private static final int ABI = 1;
    private static final int MAX_INPUT_LENGTH = 1_048_576;
    private static final int MAX_PIXELS = 4_194_304;
    private static final int MAX_INTERACTIVE_RECORDS = 4096;
    private static final int MAX_POINTER_REPLY_BYTES = 4096;
    private static final FunctionDescriptor EXCHANGE = FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS, JAVA_LONG);
    private static final MethodHandle CALLBACK = callback();

    private final Thread owner = Thread.currentThread();
    private final Capture capture = new Capture();
    private final DocumentPaint paint;
    private final Arena arena;
    private final MethodHandle layout;
    private final MethodHandle hit;
    private final MethodHandle release;
    private final MemorySegment document;
    private final MemorySegment hitReply;
    private @Nullable Snapshot current;
    private long frames;
    private boolean failed;
    private boolean closed;

    /// Opens an offline document without prepared images.
    public RetainedDocument(Path probeSo, String html, String css) {
        this(probeSo, html, css, ImageSource.none());
    }

    /// Opens prepared HTML and CSS with a nonblocking resolver on the opening thread.
    /// A null library selects the application's HTML engine.
    @SuppressWarnings({"restricted", "MustBeClosedChecker"}) // The document owns the confined arena until close.
    public RetainedDocument(@Nullable Path probeSo, String html, String css, ImageSource images) {
        checkInput(html, "HTML");
        checkInput(css, "CSS");
        paint = new DocumentPaint(capture, images);
        var linker = Linker.nativeLinker();
        var size = linker.canonicalLayouts().get("size_t");
        if (size == null || size.byteSize() != JAVA_LONG.byteSize()) {
            throw new IllegalStateException("the litehtml rehearsal requires 64-bit size_t");
        }
        arena = Arena.ofConfined();
        try {
            var symbols =
                    probeSo == null ? HtmlNativeLibrary.symbols(arena) : SymbolLookup.libraryLookup(probeSo, arena);
            var abi = linker.downcallHandle(
                    symbols.find("goldberry_litehtml_abi")
                            .orElseThrow(() -> new IllegalStateException("HTML engine library has no ABI marker")),
                    FunctionDescriptor.of(JAVA_INT));
            int version = (int) abi.invokeExact();
            if (version != ABI) {
                throw new IllegalStateException("HTML engine library is ABI " + version + " and requires ABI " + ABI);
            }
            var open = linker.downcallHandle(
                    symbols.find("goldberry_litehtml_view_open").orElseThrow(),
                    FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS));
            layout = linker.downcallHandle(
                    symbols.find("goldberry_litehtml_view_layout").orElseThrow(),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT));
            hit = linker.downcallHandle(
                    symbols.find("goldberry_litehtml_view_hit").orElseThrow(),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_FLOAT, JAVA_FLOAT, ADDRESS, JAVA_INT));
            release = linker.downcallHandle(
                    symbols.find("goldberry_litehtml_view_close").orElseThrow(), FunctionDescriptor.ofVoid(ADDRESS));
            hitReply = arena.allocate(MAX_POINTER_REPLY_BYTES);
            var stub = linker.upcallStub(CALLBACK.bindTo(paint), EXCHANGE, arena);
            document = (MemorySegment) open.invokeExact(arena.allocateFrom(html), arena.allocateFrom(css), stub);
            if (document.equals(MemorySegment.NULL)) {
                throw new IllegalStateException("litehtml could not open the rehearsal document");
            }
        } catch (Throwable problem) {
            arena.close();
            throw failure("opening the litehtml rehearsal document", problem);
        }
    }

    /// Produces a frame and its matching semantic and link geometry.
    public Snapshot layout(int width, int height) {
        requireOwner();
        if (closed || failed) {
            throw new IllegalStateException("the litehtml rehearsal document can no longer lay out");
        }
        if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) {
            throw new IllegalArgumentException("invalid litehtml viewport " + width + "x" + height);
        }
        capture.prepare(width, height);
        try {
            int status = (int) layout.invokeExact(document, width, height);
            paint.verifyCallbacks();
            if (status != 0) {
                throw new IllegalStateException("litehtml layout returned status " + status);
            }
            paint.verifyFrames(++frames);
            var snapshot = capture.take();
            current = snapshot;
            return snapshot;
        } catch (Throwable problem) {
            failed = true;
            current = null;
            throw failure("laying out the litehtml rehearsal document", problem);
        }
    }

    /// Resolves the topmost link at a logical point in the current snapshot.
    /// A miss or an obsolete snapshot returns null. The query leaves the layout unchanged.
    public @Nullable Hit hit(Snapshot snapshot, float x, float y) {
        requireOwner();
        if (closed || failed) {
            throw new IllegalStateException("the litehtml rehearsal document can no longer resolve pointer hits");
        }
        if (current != snapshot || !(x >= 0 && x < snapshot.width() && y >= 0 && y < snapshot.height())) {
            return null;
        }
        try {
            int length = (int) hit.invokeExact(document, x, y, hitReply, MAX_POINTER_REPLY_BYTES);
            paint.verifyCallbacks();
            if (length == 0) {
                return null;
            }
            if (length < 0 || length > MAX_POINTER_REPLY_BYTES) {
                throw new IllegalStateException("invalid litehtml pointer reply length " + length);
            }
            var row = new String(hitReply.asSlice(0, length).toArray(JAVA_BYTE), StandardCharsets.UTF_8);
            var separator = row.indexOf('\t');
            if (separator <= 0) {
                throw new IllegalStateException("invalid litehtml pointer reply");
            }
            return new Hit(row.substring(0, separator), row.substring(separator + 1));
        } catch (Throwable problem) {
            throw failure("resolving a litehtml pointer hit", problem);
        }
    }

    /// The stable link identity and original destination selected by litehtml.
    public record Hit(String id, String destination) {}

    /// The raster and interaction metadata captured from the same layout.
    public record Snapshot(Image image, List<Node> nodes, int width, int height) {
        public Snapshot {
            Objects.requireNonNull(image, "image");
            nodes = List.copyOf(nodes);
        }
    }

    /// A named landmark, heading or link in document order. Only links have
    /// destinations and per-fragment hit regions.
    public record Node(
            String id,
            String parentId,
            String role,
            int headingLevel,
            String name,
            String destination,
            List<LogicalRect> regions) {
        public Node {
            regions = List.copyOf(regions);
        }
    }

    @Override
    public void close() {
        requireOwner();
        if (closed) {
            return;
        }
        closed = true;
        current = null;
        try {
            release.invokeExact(document);
        } catch (Throwable problem) {
            throw failure("closing the litehtml rehearsal document", problem);
        } finally {
            try {
                paint.close();
            } finally {
                arena.close();
            }
        }
    }

    private void requireOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("the litehtml rehearsal document belongs to its opening thread");
        }
    }

    private static void checkInput(String value, String kind) {
        if (Objects.requireNonNull(value, kind).length() > MAX_INPUT_LENGTH || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("invalid litehtml rehearsal " + kind + " input");
        }
    }

    private static RuntimeException failure(String action, Throwable problem) {
        if (problem instanceof RuntimeException runtime) {
            return runtime;
        }
        if (problem instanceof Error error && !(error instanceof AssertionError)) {
            throw error;
        }
        return new IllegalStateException(action + " failed", problem);
    }

    private static MethodHandle callback() {
        try {
            return MethodHandles.lookup()
                    .findVirtual(
                            DocumentPaint.class,
                            "exchange",
                            MethodType.methodType(double.class, MemorySegment.class, long.class));
        } catch (ReflectiveOperationException problem) {
            throw new ExceptionInInitializerError(problem);
        }
    }

    private static final class Capture implements DocumentPaint.Observer {

        private final Map<String, CapturedNode> nodes = new LinkedHashMap<>();
        private int width;
        private int height;
        private int regionCount;
        private @Nullable Snapshot snapshot;

        void prepare(int width, int height) {
            this.width = width;
            this.height = height;
            snapshot = null;
        }

        Snapshot take() {
            var completed = Objects.requireNonNull(snapshot, "missing litehtml snapshot");
            snapshot = null;
            return completed;
        }

        @Override
        public void begin(int width, int height) {
            if (width != this.width || height != this.height) {
                throw new IllegalStateException("litehtml returned another viewport");
            }
            nodes.clear();
            regionCount = 0;
        }

        @Override
        public void ready() {}

        @Override
        public double interaction(String command, String[] fields) {
            switch (command) {
                case "SEMANTIC" -> {
                    var node = new CapturedNode(fields);
                    if (nodes.size() == MAX_INTERACTIVE_RECORDS
                            || (!node.parentId.isEmpty() && !nodes.containsKey(node.parentId))
                            || nodes.putIfAbsent(node.id, node) != null) {
                        throw new IllegalStateException("invalid litehtml semantic hierarchy");
                    }
                }
                case "LINK" -> {
                    var link = link(fields[1]);
                    if (link.destination != null) {
                        throw new IllegalStateException("duplicate litehtml link destination");
                    }
                    link.destination = fields[2];
                }
                case "REGION" -> {
                    if (++regionCount > MAX_INTERACTIVE_RECORDS) {
                        throw new IllegalStateException("too many litehtml link regions");
                    }
                    var box = LogicalRect.of(
                            Float.parseFloat(fields[2]), Float.parseFloat(fields[3]),
                            Float.parseFloat(fields[4]), Float.parseFloat(fields[5]));
                    if (!(box.left() >= 0
                            && box.top() >= 0
                            && box.width() > 0
                            && box.height() > 0
                            && box.right() <= width + Math.ulp((float) width)
                            && box.bottom() <= height + Math.ulp((float) height))) {
                        throw new IllegalStateException("litehtml link region is outside the viewport");
                    }
                    link(fields[1]).regions.add(box);
                }
                case "POINT_COUNT" -> {
                    /* The application dispatches pointer input from the snapshot. */
                }
                default -> throw new IllegalStateException("unexpected litehtml interaction " + command);
            }
            return 0;
        }

        private CapturedNode link(String id) {
            var node = nodes.get(id);
            if (node == null || !node.role.equals("link")) {
                throw new IllegalStateException("unknown litehtml link " + id);
            }
            return node;
        }

        @Override
        public void end(DocumentPaint paint) {
            var metadata = nodes.values().stream().map(CapturedNode::freeze).toList();
            var buffer = PixelBuffer.allocate(new PhysicalSize(width, height), PixelFormat.BGRA32_PREMULTIPLIED);
            var frame = Frame.over(buffer, DisplayScale.ONE, 0);
            try {
                paint.replay(frame);
            } finally {
                frame.end();
            }
            snapshot = new Snapshot(Image.of(buffer), metadata, width, height);
        }
    }

    private static final class CapturedNode {

        private final String id;
        private final String parentId;
        private final String role;
        private final int headingLevel;
        private final String name;
        private final List<LogicalRect> regions = new ArrayList<>();
        private @Nullable String destination;

        private CapturedNode(String[] fields) {
            id = fields[1];
            parentId = fields[2];
            role = fields[3];
            headingLevel = Integer.parseInt(fields[4]);
            name = fields[5];
            var validRole = switch (role) {
                case "main", "group", "link" -> headingLevel == 0;
                case "heading" -> headingLevel >= 1 && headingLevel <= 6;
                default -> false;
            };
            if (id.isBlank() || !validRole) {
                throw new IllegalStateException("invalid litehtml semantic node " + id);
            }
        }

        private Node freeze() {
            var href = role.equals("link") ? Objects.requireNonNull(destination, "missing link destination") : "";
            return new Node(id, parentId, role, headingLevel, name, href, regions);
        }
    }
}
