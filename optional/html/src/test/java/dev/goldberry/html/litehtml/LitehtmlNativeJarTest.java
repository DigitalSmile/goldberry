package dev.goldberry.html.litehtml;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.html.view.HtmlLayoutView;

@Tag("litehtml-natives-jar")
class LitehtmlNativeJarTest {

    @Test
    @SuppressWarnings("restricted") // The scratch library and callback stay inside the test arena.
    void packagedAdapterOpensLaysOutAndHitsAnOfflineLink(@TempDir Path scratch) throws Throwable {
        assertTrue(HtmlLayoutView.isAvailable());
        var target = System.getProperty("goldberry.html.classifierTest.target", "");
        var library = System.mapLibraryName("goldberry_litehtml");
        var nativePath = scratch.resolve(library);
        var resource = "dev/goldberry/html/natives/" + target + "/" + library;
        try (var input = ClassLoader.getSystemResourceAsStream(resource)) {
            assertNotNull(input, resource);
            Files.copy(input, nativePath);
        }
        assertNotNull(ClassLoader.getSystemResource("META-INF/litehtml-LICENSE.txt"));
        assertNotNull(ClassLoader.getSystemResource("META-INF/gumbo-LICENSE.txt"));

        try (var arena = Arena.ofConfined()) {
            var linker = Linker.nativeLinker();
            assertEquals(Long.BYTES, linker.canonicalLayouts().get("size_t").byteSize());
            var symbols = SymbolLookup.libraryLookup(nativePath, arena);
            assertTrue(symbols.find("goldberry_litehtml_probe").isEmpty());
            assertTrue(symbols.find("goldberry_litehtml_probe_frames").isEmpty());
            var abi = linker.downcallHandle(
                    symbols.find("goldberry_litehtml_abi").orElseThrow(), FunctionDescriptor.of(JAVA_INT));
            assertEquals(1, (int) abi.invokeExact());
            var open = linker.downcallHandle(
                    symbols.find("goldberry_litehtml_view_open").orElseThrow(),
                    FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS));
            var layout = linker.downcallHandle(
                    symbols.find("goldberry_litehtml_view_layout").orElseThrow(),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT));
            var hit = linker.downcallHandle(
                    symbols.find("goldberry_litehtml_view_hit").orElseThrow(),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_FLOAT, JAVA_FLOAT, ADDRESS, JAVA_INT));
            var close = linker.downcallHandle(
                    symbols.find("goldberry_litehtml_view_close").orElseThrow(), FunctionDescriptor.ofVoid(ADDRESS));
            var callback = MethodHandles.lookup()
                    .findStatic(
                            LitehtmlNativeJarTest.class,
                            "acknowledge",
                            MethodType.methodType(double.class, MemorySegment.class, long.class));
            var exchange = linker.upcallStub(callback, FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS, JAVA_LONG), arena);
            var html = arena.allocateFrom("""
                <style>body { margin: 0 } a { display: block; width: 40px; height: 40px }</style>
                <a id="local" href="layout.html"></a>
                """);
            var document = (MemorySegment) open.invokeExact(html, arena.allocateFrom(""), exchange);
            assertNotEquals(MemorySegment.NULL, document);
            try {
                assertEquals(0, (int) layout.invokeExact(document, 80, 80));
                var reply = arena.allocate(128);
                var length = (int) hit.invokeExact(document, 10f, 10f, reply, 128);
                assertTrue(length > 0);
                assertEquals(
                        "local\tlayout.html",
                        new String(reply.asSlice(0, length).toArray(JAVA_BYTE), StandardCharsets.UTF_8));
            } finally {
                close.invokeExact(document);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void namedHtmlModuleFindsTheOptionalClassifier(boolean withClassifier, @TempDir Path scratch)
            throws IOException, InterruptedException {
        var source = scratch.resolve("CheckHtmlEngine.java");
        Files.writeString(source, """
            import dev.goldberry.html.Html;
            import dev.goldberry.html.view.HtmlLayoutView;

            class CheckHtmlEngine {
                public static void main(String[] args) {
                    if (!Html.class.getModule().isNamed()
                            || !Html.parse("<p>Ordinary HTML</p>").text().equals("Ordinary HTML")
                            || HtmlLayoutView.isAvailable() != Boolean.parseBoolean(args[0])) {
                        throw new AssertionError("Unexpected HTML classifier availability");
                    }
                }
            }
            """);
        var modulePath = System.getProperty("goldberry.html.classifierTest.modulePath", "");
        var modules = "dev.goldberry.html";
        if (withClassifier) {
            modulePath += File.pathSeparator + System.getProperty("goldberry.html.classifierTest.jar");
            modules += ",dev.goldberry.html.natives."
                    + System.getProperty("goldberry.html.classifierTest.target", "")
                            .replace('-', '_');
        }
        var log = scratch.resolve("consumer.log");
        var java = ProcessHandle.current().info().command().orElseThrow();
        var consumer = new ProcessBuilder(
                        java,
                        "--module-path",
                        modulePath,
                        "--add-modules",
                        modules,
                        "--enable-native-access=dev.goldberry.html",
                        source.toString(),
                        Boolean.toString(withClassifier))
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
        try {
            assertTrue(consumer.waitFor(45, SECONDS), "HTML classifier consumer stalled");
            assertEquals(0, consumer.exitValue(), Files.readString(log));
        } finally {
            if (consumer.isAlive()) {
                consumer.destroyForcibly();
            }
        }
    }

    @SuppressWarnings("unused") // Invoked through the FFM upcall stub.
    private static double acknowledge(MemorySegment address, long length) {
        return 0;
    }
}
