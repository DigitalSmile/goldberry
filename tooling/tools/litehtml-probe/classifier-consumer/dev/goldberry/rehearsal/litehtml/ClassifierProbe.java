package dev.goldberry.rehearsal.litehtml;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import dev.goldberry.assets.BundledFont;
import dev.goldberry.html.Html;
import dev.goldberry.text.font.Font;

/// Loads the separately packaged probe and exercises its font callbacks.
public final class ClassifierProbe {

    private static final String HTML = "<p>Packaging rehearsal</p>";
    static final String LIBRARY = System.mapLibraryName("goldberry_litehtml_probe");
    private static final String CLASSIFIER = classifier();
    private static final String RESOURCE = "/dev/goldberry/html/natives/" + CLASSIFIER + "/" + LIBRARY;

    private ClassifierProbe() {}

    public static void main(String[] args) throws Throwable {
        if (!Html.parse(HTML).text().equals("Packaging rehearsal")) {
            throw new IllegalStateException("Goldberry HTML could not parse the fixture");
        }
        System.out.println("Goldberry HTML parsed an ordinary document on the module path.");

        try (var resource = libraryResource()) {
            var directory = Files.createTempDirectory("goldberry-litehtml-probe");
            var path = directory.resolve(LIBRARY);
            try {
                Files.copy(resource, path);
                exercise(path);
            } finally {
                Files.deleteIfExists(path);
                Files.delete(directory);
            }
        }
        System.out.println("Named consumer loaded natives-" + CLASSIFIER + " and ran litehtml with Goldberry fonts.");
    }

    static InputStream libraryResource() {
        var resource = ClassifierProbe.class.getResourceAsStream(RESOURCE);
        if (resource == null) {
            resource = ClassLoader.getSystemResourceAsStream(RESOURCE.substring(1));
        }
        if (resource == null) {
            throw new IllegalStateException("Add the litehtml probe natives-" + CLASSIFIER + " classifier JAR to the class path.");
        }
        return resource;
    }

    private static String classifier() {
        var osName = System.getProperty("os.name");
        var archName = System.getProperty("os.arch");
        var os = switch (osName.split(" ", 2)[0]) {
            case "Linux" -> "linux";
            case "Mac" -> "macos";
            case "Windows" -> "windows";
            default -> "";
        };
        var arch = switch (archName) {
            case "amd64", "x86_64" -> "x64";
            case "aarch64", "arm64" -> "aarch64";
            default -> "";
        };
        var target = os + "-" + arch;
        return switch (target) {
            case "linux-x64", "linux-aarch64", "macos-aarch64", "windows-x64" -> target;
            default -> throw new UnsupportedOperationException("No litehtml probe classifier for " + osName + " " + archName);
        };
    }

    @SuppressWarnings("restricted") // The private probe and its callback share the confined call lifetime.
    private static void exercise(Path path) throws Throwable {
        try (var arena = Arena.ofConfined(); var fonts = new FontCallbacks()) {
            var linker = Linker.nativeLinker();
            var symbol = SymbolLookup.libraryLookup(path, arena)
                    .find("goldberry_litehtml_probe")
                    .orElseThrow();
            var render = linker.downcallHandle(
                    symbol, FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS));
            var exchange = MethodHandles.lookup()
                    .findVirtual(
                            FontCallbacks.class, "exchange", MethodType.methodType(double.class, MemorySegment.class, long.class))
                    .bindTo(fonts);
            var callback = linker.upcallStub(exchange, FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS, JAVA_LONG), arena);
            var html = arena.allocateFrom(HTML);
            var css = arena.allocateFrom("");
            int status = (int) render.invokeExact(html, css, 320, 200, callback);
            if (status != 0 || fonts.widthCalls == 0 || fonts.textCalls == 0) {
                throw new IllegalStateException("litehtml failed to lay out and draw the fixture, status " + status, fonts.failure);
            }
        }
    }

    private static final class FontCallbacks implements AutoCloseable {

        private final Map<Double, Font> fonts = new HashMap<>();
        private int widthCalls;
        private int textCalls;
        private Throwable failure;

        @SuppressWarnings("restricted") // The synchronous callback bounds the borrowed bytes before reading them.
        double exchange(MemorySegment address, long length) {
            try {
                if (address.equals(MemorySegment.NULL) || length < 1 || length > 4096) {
                    throw new IllegalArgumentException("invalid probe record length " + length);
                }
                var fields = new String(address.reinterpret(length).toArray(JAVA_BYTE), StandardCharsets.UTF_8)
                        .split("\t", 3);
                return switch (fields[0]) {
                    case "FONT" -> fontMetric(font(fields[1]), fields[2]);
                    case "WIDTH" -> {
                        var width = font(fields[1]).widthOf(fields[2]);
                        if (width > 0) {
                            widthCalls++;
                        }
                        yield width;
                    }
                    case "TEXT" -> {
                        textCalls++;
                        yield 0;
                    }
                    case "RECT", "PUSH_CLIP", "POP_CLIP" -> 0;
                    default -> throw new IllegalArgumentException("unexpected probe record " + fields[0]);
                };
            } catch (RuntimeException | Error problem) {
                failure = problem;
                return -1;
            }
        }

        private Font font(String size) {
            return fonts.computeIfAbsent(Double.parseDouble(size), em -> Font.bundled(BundledFont.UI, em));
        }

        private static double fontMetric(Font font, String name) {
            return switch (name) {
                case "ascent" -> font.ascent();
                case "descent" -> font.descent();
                case "height" -> font.lineHeight();
                case "x_height" -> font.xHeight();
                default -> throw new IllegalArgumentException("unexpected font metric " + name);
            };
        }

        @Override
        public void close() {
            fonts.values().forEach(Font::close);
        }
    }
}
