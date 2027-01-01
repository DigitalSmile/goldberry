package dev.goldberry.compiler.wala;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class WalaMainTest {
    static class Base {
        static int mix(long bits, int distance) {
            return (int) ((bits / distance) >> 32) ^ (int) (bits % distance);
        }
    }

    enum Level { LOW, HIGH }

    static class Example extends Base {
        static int run(int x, int y) {
            long high = (long) x << 32;
            for (int i = 0; i < (y & 3); i++) high = (high >>> y) ^ (high << i);
            int offset = switch (x) {
                case -1, 0, 1 -> x + 7;
                case 10 -> x - 2;
                default -> x;
            };
            return offset + mix(high, y) + x / y;
        }

        static int level(int x, int y) { return x + Level.HIGH.ordinal(); }
        static int library(int x, int y) { return Integer.rotateLeft(x, y); }
        static int recursive(int x, int y) { return x == 0 ? y : recursive(x - 1, y); }
    }

    static class Initialized {
        static final int VALUE = Integer.getInteger("test", 5);
    }

    static class Child extends Initialized {
        static int run(int x, int y) { return x + y; }
    }

    @TempDir Path work;

    private static Path classes() throws Exception {
        return Path.of(Example.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    @Test
    void resolvesInheritedStaticMethodsInTheCallGraph() throws Exception {
        var graph = WalaMain.graph(classes(), null, Example.class.getName() + ".run(II)I");
        var entry = graph.getEntrypointNodes().iterator().next();
        assertEquals(1, graph.getSuccNodeCount(entry));
        var target = graph.getSuccNodes(entry).next().getMethod();
        assertEquals(Base.class.getName() + ".mix(JI)I", target.getSignature());
        assertTrue(entry.getIR().iteratePhis().hasNext());
    }

    @Test
    void rejectsRecursionBeforeEmission() {
        var error = assertThrows(IllegalArgumentException.class, () ->
                WalaMain.graph(classes(), null, Example.class.getName() + ".recursive(II)I"));
        assertTrue(error.getMessage().contains("Recursive calls"), error::getMessage);
    }

    private void compile(String entry) throws Exception {
        WalaMain.main(new String[]{"x86_64-linux-gnu", entry + "(II)I", classes().toString(), work.resolve("out").toString()});
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void refusesUnresolvedLibraryCallsAndClassInitializationWithoutWritingOutput() {
        var error = assertThrows(IllegalArgumentException.class, () -> compile(Example.class.getName() + ".library"));
        assertTrue(error.getMessage().contains("library(II)I at bytecode") && error.getMessage().contains("rotateLeft"),
                error::getMessage);
        var field = assertThrows(IllegalArgumentException.class, () -> compile(Example.class.getName() + ".level"));
        assertTrue(field.getMessage().contains("level(II)I at bytecode") && field.getMessage().contains("HIGH"),
                field::getMessage);
        var init = assertThrows(IllegalArgumentException.class, () -> compile(Child.class.getName() + ".run"));
        assertTrue(init.getMessage().contains("class initialization"), init::getMessage);
        assertFalse(Files.exists(work.resolve("out")));
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    @SuppressWarnings("restricted")
    void linksWithoutRuntimeLibrariesAndPropagatesDivisionFailure() throws Throwable {
        compile(Example.class.getName() + ".run");
        var object = work.resolve("out/kernel.o");
        var library = work.resolve("kernel.so");
        var linker = new ProcessBuilder("cc", "-shared", "-nostdlib", "-Wl,-z,defs", object.toString(),
                "-o", library.toString()).inheritIO().start();
        if (!linker.waitFor(30, TimeUnit.SECONDS)) {
            linker.destroyForcibly();
            throw new AssertionError("Native linker hung");
        }
        assertEquals(0, linker.exitValue());
        try (var arena = Arena.ofConfined()) {
            var symbol = SymbolLookup.libraryLookup(library, arena).findOrThrow("kernel");
            var kernel = Linker.nativeLinker().downcallHandle(symbol,
                    FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS));
            var result = arena.allocate(JAVA_INT);
            for (int x : List.of(Integer.MIN_VALUE, -1, 0, 1, 10, Integer.MAX_VALUE)) {
                for (int y : List.of(-65, -1, 32, 63, 64, 65)) {
                    assertEquals(0, (int) kernel.invokeExact(x, y, result));
                    assertEquals(Example.run(x, y), result.get(JAVA_INT, 0));
                }
            }
            result.set(JAVA_INT, 0, 123);
            assertEquals(2, (int) kernel.invokeExact(1, 0, result));
            assertEquals(123, result.get(JAVA_INT, 0));
        }
    }
}
