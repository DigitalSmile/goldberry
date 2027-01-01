package dev.goldberry.compiler.wala;

import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import com.ibm.wala.ssa.SSANewInstruction;

import dev.goldberry.compiler.runtime.ForeignCalls;
import dev.goldberry.compiler.wala.analysis.LiveReferences;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Downcall;
import dev.goldberry.natives.calls.ShimCalls;

class ForeignCallsTest {
    @SuppressWarnings("restricted")
    static int acrossCall(int x, int y) throws Throwable {
        var array = new int[x];
        var library = SymbolLookup.libraryLookup("fixture", Arena.global());
        var handle = Linker.nativeLinker().downcallHandle(library.findOrThrow("fixture_inc"),
                FunctionDescriptor.of(JAVA_INT, JAVA_INT));
        return (int) handle.invokeExact(y) + array.length;
    }

    @Test
    void publishesOnlyTheLiveJavaArrayAcrossAnExactCall() throws Exception {
        var owner = ForeignCallsTest.class;
        var input = Path.of(owner.getProtectionDomain().getCodeSource().getLocation().toURI());
        var program = WalaMain.graph(input, null, owner.getName() + ".acrossCall(II)I");
        var node = program.entry();
        var instructions = node.getIR().getInstructions();
        var array = Arrays.stream(instructions).filter(SSANewInstruction.class::isInstance).findFirst().orElseThrow();
        var call = Arrays.stream(instructions).filter(op -> {
            var site = program.foreign().site(node, op);
            return site != null && site.value() instanceof Downcall;
        }).findFirst().orElseThrow();
        var roots = new LiveReferences(node, program.foreign());
        assertArrayEquals(new int[]{array.getDef()}, roots.across(call));
    }

    @SuppressWarnings("restricted")
    static class Scalars {
        static final MethodHandle MIX = Linker.nativeLinker().downcallHandle(
                SymbolLookup.libraryLookup(Path.of("fixture"), Arena.global()).findOrThrow("fixture_mix"),
                FunctionDescriptor.of(JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_FLOAT, JAVA_DOUBLE));

        static int run(int x, int y) throws Throwable {
            var lookup = SymbolLookup.libraryLookup("fixture", Arena.global());
            if (lookup.find("fixture_missing").isPresent()) return -1;
            var unary = Linker.nativeLinker().downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_INT));
            var address = lookup.find("fixture_inc").orElseThrow();
            int first = (int) unary.invokeExact(address, x);
            return (int) (long) MIX.invokeExact(first, (long) y, (float) x, (double) y);
        }
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void bindsStaticAndUnboundHandlesWithExactScalarCarriers(@TempDir Path work) throws Throwable {
        var owner = Scalars.class;
        var input = Path.of(owner.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        WalaMain.main(new String[]{"x86_64-linux-gnu", owner.getName() + ".run(II)I", input, work.resolve("out").toString()});
        var c = Files.writeString(work.resolve("fixture.c"), """
                #include <stdint.h>
                int32_t fixture_inc(int32_t n) { return n + 1; }
                int64_t fixture_mix(int32_t a, int64_t b, float c, double d) {
                    return a + 3 * b + 5 * (int64_t)c + 7 * (int64_t)d;
                }
                """);
        try (var arena = Arena.ofConfined()) {
            var kernel = WalaMainTest.link(arena, work, "-fPIC", c.toString());
            var result = arena.allocate(JAVA_INT);
            for (int x : List.of(-4, 0, 15, 16_777_217)) {
                assertEquals(0, (int) kernel.invokeExact(x, -7, result));
                assertEquals(x + 1 - 70 + 5 * (int) (float) x, result.get(JAVA_INT, 0));
            }
        }
    }

    @SuppressWarnings("restricted")
    static class Invalid {
        static int initialized;

        static int wrongCarrier(int x, int y) throws Throwable {
            var png = SymbolLookup.libraryLookup("png", Arena.global());
            var handle = Linker.nativeLinker().downcallHandle(png.findOrThrow("png_access_version_number"),
                    FunctionDescriptor.of(JAVA_INT));
            return (int) (long) handle.invokeExact();
        }

        static int wrongAddressCarrier(int x, int y) throws Throwable {
            var handle = Linker.nativeLinker().downcallHandle(FunctionDescriptor.of(JAVA_INT));
            var png = SymbolLookup.libraryLookup("png", Arena.global());
            return (int) handle.invokeExact((Object) png.findOrThrow("png_access_version_number"));
        }

        static int missingAddress(int x, int y) throws Throwable {
            var handle = Linker.nativeLinker().downcallHandle(FunctionDescriptor.of(JAVA_INT));
            return (int) handle.invokeExact();
        }

        static int conditionalLayout(int x, int y) throws Throwable {
            var args = new MemoryLayout[1];
            if (x != 0) args[0] = JAVA_INT;
            var lookup = SymbolLookup.libraryLookup("probe", Arena.global());
            var handle = Linker.nativeLinker().downcallHandle(lookup.findOrThrow("identity"),
                    FunctionDescriptor.of(JAVA_INT, args));
            return (int) handle.invokeExact(y);
        }

        static int unknownSymbol(int x, int y) throws Throwable {
            var lookup = SymbolLookup.libraryLookup("goldberry", Arena.global());
            var name = x == 0 ? "goldberry_abi_version" : "goldberry_layout_count";
            var handle = Linker.nativeLinker().downcallHandle(lookup.findOrThrow(name), FunctionDescriptor.of(JAVA_INT));
            return (int) handle.invokeExact();
        }

        static int critical(int x, int y) throws Throwable {
            var png = SymbolLookup.libraryLookup("png", Arena.global());
            var handle = Linker.nativeLinker().downcallHandle(png.findOrThrow("png_access_version_number"),
                    FunctionDescriptor.of(JAVA_INT), Linker.Option.critical(false));
            return (int) handle.invokeExact();
        }

        static int outOfBounds(int x, int y) {
            var png = SymbolLookup.libraryLookup("png", Arena.global());
            return png.findOrThrow("png_access_version_number").get(JAVA_INT, 0);
        }

        static int unaligned(int x, int y) {
            return MemorySegment.ofArray(new int[2]).get(JAVA_INT, 1);
        }

        static int afterClose(int x, int y) throws Throwable {
            var arena = Arena.ofConfined();
            var png = SymbolLookup.libraryLookup("png", arena);
            var handle = Linker.nativeLinker().downcallHandle(png.findOrThrow("png_access_version_number"),
                    FunctionDescriptor.of(JAVA_INT));
            arena.close();
            return (int) handle.invokeExact();
        }

        static int closeTwice(int x, int y) {
            var arena = Arena.ofConfined();
            arena.close();
            arena.close();
            return x;
        }

        static int lateLookup(int x, int y) {
            var arena = Arena.ofConfined();
            arena.close();
            SymbolLookup.libraryLookup("png", arena);
            return x;
        }

        static MethodHandle bindAndCall(SymbolLookup lookup) throws Throwable {
            var linker = Linker.nativeLinker();
            var version = linker.downcallHandle(lookup.findOrThrow("goldberry_abi_version"), FunctionDescriptor.of(JAVA_INT));
            int ignored = (int) version.invokeExact();
            return linker.downcallHandle(lookup.findOrThrow("goldberry_layout_count"), FunctionDescriptor.of(JAVA_INT));
        }

        static int nestedCall(int x, int y) throws Throwable {
            var lookup = SymbolLookup.libraryLookup("goldberry", Arena.global());
            return (int) bindAndCall(lookup).invokeExact();
        }

        static class Factory {
            static { initialized = 43; }

            static MethodHandle bind(SymbolLookup lookup) {
                return Linker.nativeLinker().downcallHandle(lookup.findOrThrow("png_access_version_number"),
                        FunctionDescriptor.of(JAVA_INT));
            }
        }

        static int initializerEffect(int x, int y) throws Throwable {
            var png = SymbolLookup.libraryLookup("png", Arena.global());
            return (int) Factory.bind(png).invokeExact() + initialized;
        }
    }

    @Test
    void generatedBindingsCoverTheShimAndItsThreeDowncallShapes() throws IOException {
        var name = ShimCalls.class.getName();
        var holders = resource("/foreign-holders.txt").lines()
                .filter(line -> line.equals(name) || line.startsWith(name + "$")).toList();
        assertEquals(List.of(ShimCalls.class, ShimCalls.AbiVersion.class, ShimCalls.LayoutCount.class,
                ShimCalls.LayoutTable.class, ShimCalls.PreferGtkBackend.class).stream().map(Class::getName).toList(), holders);

        var metadata = resource("/META-INF/native-image/dev.goldberry/goldberry-natives/reachability-metadata.json");
        var downcalls = metadata.substring(metadata.indexOf("\"downcalls\""), metadata.indexOf("\"upcalls\""));
        assertTrue(downcalls.contains("{\"returnType\": \"jint\", \"parameterTypes\": []}"));
        assertTrue(downcalls.contains("{\"returnType\": \"void*\", \"parameterTypes\": []}"));
        assertTrue(downcalls.contains("{\"returnType\": \"void\", \"parameterTypes\": [\"void*\"]}"));
    }

    private static String resource(String path) throws IOException {
        try (var stream = ForeignCallsTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, path);
            return new String(stream.readAllBytes(), UTF_8);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void emitsLinkedAndRuntimeDowncallsFromTheSameJavaEntry(@TempDir Path work) throws Exception {
        var owner = ForeignCalls.class;
        var entry = owner.getName() + ".run(II)I";
        var input = Path.of(owner.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        var linked = work.resolve("linked");
        var runtime = work.resolve("runtime");
        WalaMain.main(new String[]{"x86_64-linux-gnu", entry, input, linked.toString()});
        WalaMain.main(new String[]{"x86_64-linux-gnu", entry, input, runtime.toString(), "--runtime-lookup"});
        for (var output : List.of(linked, runtime)) {
            var object = Files.readString(output.resolve("kernel.o"), ISO_8859_1);
            for (var symbol : List.of("goldberry_abi_version", "goldberry_layout_count", "png_access_version_number"))
                assertTrue(object.contains(symbol), symbol);
        }
    }

    @Test
    void rejectsInvalidBindingsAndSegmentAccessBeforeEmission(@TempDir Path work) throws Exception {
        var input = Path.of(Invalid.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        for (var method : List.of("wrongCarrier", "wrongAddressCarrier", "missingAddress", "conditionalLayout",
                "unknownSymbol", "critical", "outOfBounds", "unaligned", "afterClose", "closeTwice", "lateLookup",
                "nestedCall", "initializerEffect")) {
            var entry = Invalid.class.getName() + "." + method + "(II)I";
            var out = work.resolve(method);
            var error = assertThrows(IllegalArgumentException.class, () ->
                    WalaMain.main(new String[]{"x86_64-linux-gnu", entry, input, out.toString()}), entry);
            assertTrue(error.getMessage().contains(entry) && error.getMessage().matches("(?s).*at bytecode [0-9]+.*"),
                    error::getMessage);
            assertFalse(Files.exists(out), entry);
        }
    }
}
