package dev.goldberry.html.litehtml;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jspecify.annotations.Nullable;

import dev.goldberry.RendererRequirement;
import dev.goldberry.content.ImageSource;
import dev.goldberry.image.Image;

/// Keeps document inputs and the private probe symbols alive across measurements.
final class LitehtmlProbe implements AutoCloseable {

    static final int CHECKER_A = 0xff216e84;
    static final int CHECKER_B = 0xffefb950;
    private static final Image CHECKER = checker();
    static final ImageSource FIXTURE_IMAGES = name -> name.equals("fixture-image") ? CHECKER : null;

    private static final String LIBRARY = "goldberry.litehtml.probe.library";
    private static final int BATCHED = 1;
    private static final int MEMO_WIDTHS = 2;
    private static final int INTERACTION = 4;
    private static final FunctionDescriptor EXCHANGE = FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS, JAVA_LONG);
    private static final MethodHandle CALLBACK = callback();

    private final Arena arena;
    private final Linker linker;
    private final SymbolLookup symbols;
    private final MemorySegment html;
    private final MemorySegment css;

    private @Nullable MethodHandle frames;

    @SuppressWarnings("restricted") // The lookup and fixed input strings live in this confined arena.
    LitehtmlProbe(Path library, String html, String css) {
        linker = Linker.nativeLinker();
        assertEquals(
                JAVA_LONG.byteSize(), linker.canonicalLayouts().get("size_t").byteSize());
        arena = Arena.ofConfined();
        try {
            symbols = SymbolLookup.libraryLookup(library, arena);
            this.html = arena.allocateFrom(html);
            this.css = arena.allocateFrom(css);
        } catch (RuntimeException | Error problem) {
            arena.close();
            throw problem;
        }
    }

    static Path library() {
        var library = System.getProperty(LIBRARY, "");
        assumeTrue(!library.isBlank(), () -> "Set -D" + LIBRARY + " to the standalone litehtml probe");
        var path = Path.of(library).toAbsolutePath();
        assertTrue(Files.isRegularFile(path), () -> "Missing probe library " + path);
        RendererRequirement.enforce();
        return path;
    }

    static String resource(String name) throws IOException {
        try (var input = LitehtmlProbe.class.getResourceAsStream(name)) {
            assertNotNull(input, name);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    void render(int width, int height, DocumentPaint paint) throws Throwable {
        var probe = downcall(
                "goldberry_litehtml_probe",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS));
        try (var call = Arena.ofConfined()) {
            int status = (int) probe.invokeExact(html, css, width, height, stub(paint, call));
            paint.verifyCallbacks();
            assertEquals(0, status, "litehtml layout and draw status");
        }
    }

    void renderFrames(
            int width,
            int height,
            int resizedWidth,
            int resizedHeight,
            boolean batched,
            DocumentPaint.Observer observer)
            throws Throwable {
        renderFrames(width, height, resizedWidth, resizedHeight, batched, false, observer);
    }

    void renderFrames(
            int width,
            int height,
            int resizedWidth,
            int resizedHeight,
            boolean batched,
            boolean memo,
            DocumentPaint.Observer observer)
            throws Throwable {
        renderFrames(
                width,
                height,
                resizedWidth,
                resizedHeight,
                (batched ? BATCHED : 0) | (memo ? MEMO_WIDTHS : 0),
                observer);
    }

    void renderInteractiveFrames(
            int width, int height, int resizedWidth, int resizedHeight, DocumentPaint.Observer observer)
            throws Throwable {
        renderFrames(width, height, resizedWidth, resizedHeight, BATCHED | MEMO_WIDTHS | INTERACTION, observer);
    }

    private void renderFrames(
            int width, int height, int resizedWidth, int resizedHeight, int flags, DocumentPaint.Observer observer)
            throws Throwable {
        var probe = frames;
        if (probe == null) {
            probe = downcall(
                    "goldberry_litehtml_probe_frames",
                    FunctionDescriptor.of(
                            JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS));
            frames = probe;
        }
        try (var call = Arena.ofConfined();
                var paint = new DocumentPaint(observer, FIXTURE_IMAGES)) {
            int status = (int)
                    probe.invokeExact(html, css, width, height, resizedWidth, resizedHeight, flags, stub(paint, call));
            paint.verifyCallbacks();
            assertEquals(0, status, "litehtml first render and resize status");
            paint.verifyFrames();
        }
    }

    @SuppressWarnings("restricted") // The C entry points match the handwritten descriptors.
    private MethodHandle downcall(String symbol, FunctionDescriptor descriptor) {
        return linker.downcallHandle(symbols.find(symbol).orElseThrow(), descriptor);
    }

    @SuppressWarnings("restricted") // The callback is only used during this synchronous call.
    private MemorySegment stub(DocumentPaint paint, Arena call) {
        return linker.upcallStub(CALLBACK.bindTo(paint), EXCHANGE, call);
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

    private static Image checker() {
        var size = 8;
        var pixels = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                pixels[y * size + x] = ((x < size / 2) == (y < size / 2)) ? CHECKER_A : CHECKER_B;
            }
        }
        return Image.ofArgb(size, size, pixels);
    }

    @Override
    public void close() {
        arena.close();
    }
}
