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
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.IntBinaryOperator;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.compiler.runtime.KeepAlive;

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
        static int clock(int x, int y) { return x + (int) System.nanoTime(); }
        static int mirror(int x, int y) {
            Class<?> chosen = x == 0 ? Child.class : Example.class;
            return chosen == Child.class ? x : y;
        }
        static int mirrorStore(int x, int y) {
            var failure = new Dormant();
            failure.value = Example.class;
            return y;
        }
        static int textStore(int x, int y) { return new Object[]{"unsafe"}.length; }
        static int message(int x, int y) {
            RuntimeException error = new ArithmeticException("test");
            return error.getMessage().length();
        }
        static int recursive(int x, int y) { return x == 0 ? y : recursive(x - 1, y); }
    }

    static class Dormant extends RuntimeException {
        static int seed = 1;
        Object value;
        @Override public String getMessage() { return "unused"; }
    }

    static class Initialized {
        static final int VALUE = Integer.getInteger("test", 5);
    }

    static class Child extends Initialized {
        static int run(int x, int y) { return x + y; }
    }

    static class Comparison {
        static final int BIAS = Integer.compareUnsigned(-1, 0);
        static int compare(int x, int y) { return Integer.compareUnsigned(x, y) + BIAS; }
    }

    static class Unused extends Comparison {
        static final int BAD = Failing.value;
    }

    static class Inherited {
        static int run(int x, int y) { return Unused.compare(x, y); }
    }

    static class Parent {
        static int seed = Ordered.read();
    }

    interface WithDefault {
        int VALUE = Parent.seed + 1;
        default int value() { return VALUE; }
    }

    static class Ordered extends Parent implements WithDefault {
        static int read() { return 7; }
        static int run(int x, int y) { return VALUE + seed + x + y; }
    }

    static class Table {
        static int count;
        static final int[] VALUES = new int[3];
        static final long WIDE = initialize();
        static long initialize() { return (long) (count + 7) << 32; }
        static void check(int n) { int ignored = 1 / n; }
        static {
            count++;
            check(count);
            int[] alias = VALUES;
            alias[1] = count + (int) (WIDE >>> 32);
        }

        static int run(int x, int y) {
            int[] local = new int[2];
            int[] values = y == 0 ? local : VALUES;
            return values[x] + values.length + count + count;
        }
        static int change(int x, int y) { return count += x; }
        static int mutate(int x, int y) {
            int[] alias = x == 0 ? new int[1] : VALUES;
            return alias[0] = y;
        }
    }

    static class Allocations {
        static int repeat(int x, int y) {
            for (int i = 0; i < x; i++) y += (new int[2])[i];
            return y;
        }
        static int huge(int x, int y) { return (new int[Integer.MAX_VALUE])[x]; }
        static int[] escape(int x) { return new int[]{x}; }
        static int returned(int x, int y) { return escape(x)[y]; }
    }

    static class Failing {
        static int zero;
        static int value = 7 / zero;
    }

    static class Source {
        static int number;
        static final int[] ARRAY = {7};
        static int inherited(int x, int y) { return y == 0 ? number : Derived.load(); }
        static int shared(int x, int y) { return y == 0 ? ARRAY[0] : Alias.load(); }
    }

    static class Derived extends Source {
        static { number = 42; }
        static int load() { return number; }
    }

    static class Alias {
        static final int[] COPY = Source.ARRAY;
        static { COPY[0] = 42; }
        static int load() { return COPY[0]; }
    }

    static class Lazy {
        static int run(int x, int y) { return y == 0 ? x : Failing.value; }
        static int literal(int x, int y) { return Failing[][].class == null ? x : y; }
        static int missing(int x, int y) {
            int[] array = x == 0 ? null : new int[1];
            return array[y];
        }
    }

    @TempDir Path work;

    private static Path classes() throws Exception {
        return Path.of(Example.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    @Test
    void resolvesInheritedStaticMethodsInTheCallGraph() throws Exception {
        var program = WalaMain.graph(classes(), null, Example.class.getName() + ".run(II)I");
        var graph = program.graph();
        var entry = program.entry();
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
    void refusesUnsupportedNativeCallsAndInitializersWithoutWritingOutput() {
        var error = assertThrows(IllegalArgumentException.class, () -> compile(Example.class.getName() + ".clock"));
        assertTrue(error.getMessage().contains("clock(II)I at bytecode")
                        && error.getMessage().contains("Unsupported native call java.lang.System.nanoTime()J"),
                error::getMessage);
        var field = assertThrows(IllegalArgumentException.class, () -> compile(Example.class.getName() + ".level"));
        assertTrue(field.getMessage().contains("level(II)I at bytecode") && field.getMessage().contains("HIGH"),
                field::getMessage);
        var init = assertThrows(IllegalArgumentException.class, () -> compile(Child.class.getName() + ".run"));
        assertTrue(init.getMessage().contains("Initialized.<clinit>()V at bytecode"), init::getMessage);
        assertFalse(Files.exists(work.resolve("out")));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void diagnosesTheMissingComponentOfAnArrayLiteralBeforeWritingOutput() throws Exception {
        var input = classes().resolve(Lazy.class.getName().replace('.', '/') + ".class");
        var error = assertThrows(IllegalArgumentException.class, () -> WalaMain.main(new String[]{
                "x86_64-linux-gnu", Lazy.class.getName() + ".literal(II)I", input.toString(), work.resolve("out").toString()}));
        assertTrue(error.getMessage().contains("literal(II)I at bytecode")
                && error.getMessage().contains("Unresolved class literal") && error.getMessage().contains("Failing"),
                error::getMessage);
        assertFalse(Files.exists(work.resolve("out")));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void compilesLiteralsAndRuntimeTypeQueries() throws Exception {
        compile("dev.goldberry.compiler.runtime.ClassMirrors.run");
        assertTrue(Files.size(work.resolve("out/kernel.o")) > 0);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void compilesManagedArrayServicesAndRejectsPermanentReferencesInTracedSlots() throws Exception {
        var failure = assertThrows(IllegalArgumentException.class, () -> compile(Example.class.getName() + ".textStore"));
        assertTrue(failure.getMessage().contains("Cannot store text"), failure::getMessage);
        var mirror = assertThrows(IllegalArgumentException.class, () -> compile(Example.class.getName() + ".mirrorStore"));
        assertTrue(mirror.getMessage().contains("metadata in traced fields"), mirror::getMessage);
        assertFalse(Files.exists(work.resolve("out")));
        compile("dev.goldberry.compiler.runtime.ArrayCopies.run");
        var symbols = Files.readString(work.resolve("out/kernel.o"), StandardCharsets.ISO_8859_1);
        assertTrue(symbols.contains("gb_rt_require_abi_1"));
        assertFalse(symbols.contains("gb_rt_v1_"));
        for (var operation : List.of("arraycopy", "array_clone", "array_store", "array_type"))
            assertTrue(symbols.contains("gb_rt_" + operation), operation);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void doesNotRequireInitializationForAnUnallocatedOverride() throws Exception {
        compile(Example.class.getName() + ".message");
        assertTrue(Files.size(work.resolve("out/kernel.o")) > 0);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void emitsACatchForAProtectedStaticRead() throws Exception {
        compile(ExceptionHandlersTest.Sample.class.getName() + ".directRead");
        assertTrue(Files.size(work.resolve("out/kernel.o")) > 0);
    }

    private MethodHandle link(Arena arena) throws Exception {
        return link(arena, work);
    }

    @SuppressWarnings("restricted")
    static MethodHandle link(Arena arena, Path work, String... libraries) throws Exception {
        var object = work.resolve("out/kernel.o");
        var library = work.resolve("kernel.so");
        var command = new ProcessBuilder("cc", "-shared", "-nostdlib", "-Wl,-z,defs", object.toString());
        command.command().addAll(List.of(libraries));
        command.command().addAll(List.of("-o", library.toString()));
        var linker = command.inheritIO().start();
        if (!linker.waitFor(30, TimeUnit.SECONDS)) {
            linker.destroyForcibly();
            throw new AssertionError("Native linker hung");
        }
        assertEquals(0, linker.exitValue());
        var symbol = SymbolLookup.libraryLookup(library, arena).findOrThrow("kernel");
        return Linker.nativeLinker().downcallHandle(symbol, FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS));
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void matchesJdkRotationAndTransitiveCallsWithoutRuntimeImports() throws Throwable {
        compare(Example.class.getName() + ".library", Example::library);
        compare(Inherited.class.getName() + ".run", Inherited::run);
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void linksClassLiteralsWithoutInitializingTheNamedClassOrImportingTheRuntime() throws Throwable {
        compare(Example.class.getName() + ".mirror", Example::mirror);
    }

    private void compare(String entry, IntBinaryOperator reference) throws Throwable {
        var dir = Files.createDirectory(work.resolve(entry));
        WalaMain.main(new String[]{"x86_64-linux-gnu", entry + "(II)I", classes().toString(), dir.resolve("out").toString()});
        try (var arena = Arena.ofConfined()) {
            var kernel = link(arena, dir);
            var result = arena.allocate(JAVA_INT);
            for (int x : List.of(Integer.MIN_VALUE, -1, 0, 1, 0x12345678, Integer.MAX_VALUE)) {
                for (int y : List.of(Integer.MIN_VALUE, -65, -32, -1, 0, 1, 31, 32, 65, Integer.MAX_VALUE)) {
                    assertEquals(0, (int) kernel.invokeExact(x, y, result));
                    assertEquals(reference.applyAsInt(x, y), result.get(JAVA_INT, 0));
                }
            }
        }
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void linksWithoutRuntimeLibrariesAndPropagatesDivisionFailure() throws Throwable {
        compile(Example.class.getName() + ".run");
        try (var arena = Arena.ofConfined()) {
            var kernel = link(arena);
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

    @Test
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void selectsPersistentStorageForMutableFieldsAndTableAliases() throws Exception {
        for (var entry : List.of(Table.class.getName() + ".change", Table.class.getName() + ".mutate",
                Source.class.getName() + ".inherited", Source.class.getName() + ".shared")) {
            var out = work.resolve(entry);
            WalaMain.main(new String[]{"x86_64-linux-gnu", entry + "(II)I", classes().toString(), out.toString()});
            var object = Files.readAllBytes(out.resolve("kernel.o"));
            assertTrue(new String(object, StandardCharsets.ISO_8859_1).contains("gb_rt_state"));
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void selectsTheHeapForDynamicRepeatedOversizedAndReturnedArrays() throws Exception {
        for (var entry : List.of(KeepAlive.class.getName() + ".run", Allocations.class.getName() + ".repeat",
                Allocations.class.getName() + ".huge", Allocations.class.getName() + ".returned")) {
            var out = work.resolve(entry);
            String[] args = {"x86_64-linux-gnu", entry + "(II)I", classes().toString(), out.toString()};
            WalaMain.main(args);
            var object = Files.readAllBytes(out.resolve("kernel.o"));
            assertTrue(new String(object, StandardCharsets.ISO_8859_1).contains("gb_rt_alloc_array"));
            assertThrows(FileAlreadyExistsException.class, () -> WalaMain.main(args));
        }
        assertEquals(14, KeepAlive.run(1, 7));
        assertEquals(7, KeepAlive.run(2, 7));
        assertThrows(NegativeArraySizeException.class, () -> KeepAlive.run(-1, 7));
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> KeepAlive.run(0, 7));
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void matchesHotSpotForEveryQrProductFromTheOriginalClassFile() throws Throwable {
        var owner = Class.forName("dev.goldberry.image.qr.encoding.GaloisField");
        var reference = MethodHandles.privateLookupIn(owner, MethodHandles.lookup()).findStatic(owner, "multiply",
                MethodType.methodType(int.class, int.class, int.class));
        var input = classes().resolve(owner.getName().replace('.', '/') + ".class");
        WalaMain.main(new String[]{"x86_64-linux-gnu", owner.getName() + ".multiply(II)I",
                input.toString(), work.resolve("out").toString()});
        try (var arena = Arena.ofConfined()) {
            var kernel = link(arena);
            var result = arena.allocate(JAVA_INT);
            for (int x = 0; x < 256; x++) {
                for (int y = 0; y < 256; y++) {
                    result.set(JAVA_INT, 0, -1);
                    assertEquals(0, (int) kernel.invokeExact(x, y, result));
                    assertEquals((int) reference.invokeExact(x, y), result.get(JAVA_INT, 0));
                }
            }
            assertEquals(0, (int) kernel.invokeExact(0, 256, result));
            assertEquals(0, result.get(JAVA_INT, 0));
            result.set(JAVA_INT, 0, 123);
            assertEquals(3, (int) kernel.invokeExact(1, 256, result));
            assertEquals(3, (int) kernel.invokeExact(-1, 1, result));
            assertEquals(123, result.get(JAVA_INT, 0));
        }
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void resolvesInheritedFieldsAndInitializersFromAJar() throws Throwable {
        var jar = work.resolve("read.jar");
        try (var out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (var type : List.of(ProgramTest.Read.class, ProgramTest.Bias.class, ProgramTest.Seed.class,
                    ProgramTest.Inherited.class)) {
                var name = type.getName().replace('.', '/') + ".class";
                out.putNextEntry(new JarEntry(name));
                Files.copy(classes().resolve(name), out);
                out.closeEntry();
            }
        }
        WalaMain.main(new String[]{"x86_64-linux-gnu", ProgramTest.Read.class.getName() + ".run(II)I",
                jar.toString(), work.resolve("out").toString()});
        try (var arena = Arena.ofConfined()) {
            var kernel = link(arena);
            var result = arena.allocate(JAVA_INT);
            for (int y : List.of(0, 1, 1, 0)) {
                assertEquals(0, (int) kernel.invokeExact(5, y, result));
                assertEquals(y == 0 ? 5 : 19, result.get(JAVA_INT, 0));
            }
        }
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void initializesParentsInOrderEvenOnReentryWithoutALocalInitializer() throws Throwable {
        compile(Ordered.class.getName() + ".run");
        try (var arena = Arena.ofConfined()) {
            var kernel = link(arena);
            var result = arena.allocate(JAVA_INT);
            assertEquals(0, (int) kernel.invokeExact(0, 0, result));
            assertEquals(15, result.get(JAVA_INT, 0));
        }
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void initializesOnceAndPreservesZeroesAndAliasesAtJoins() throws Throwable {
        compile(Table.class.getName() + ".run");
        try (var arena = Arena.ofConfined()) {
            var kernel = link(arena);
            var result = arena.allocate(JAVA_INT);
            for (int x : List.of(1, 0, 1)) {
                for (int y : List.of(0, 1)) {
                    assertEquals(0, (int) kernel.invokeExact(x, y, result));
                    assertEquals(Table.run(x, y), result.get(JAVA_INT, 0));
                }
            }
        }
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void triggersInitializationOnlyOnActiveUse() throws Throwable {
        compile(Lazy.class.getName() + ".run");
        try (var arena = Arena.ofConfined()) {
            var kernel = link(arena);
            var result = arena.allocate(JAVA_INT);
            assertEquals(0, (int) kernel.invokeExact(5, 0, result));
            assertEquals(5, result.get(JAVA_INT, 0));
            assertEquals(2, (int) kernel.invokeExact(5, 1, result));
            assertEquals(5, result.get(JAVA_INT, 0));
        }
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void checksNullBeforeReadingLength() throws Throwable {
        compile(Lazy.class.getName() + ".missing");
        try (var arena = Arena.ofConfined()) {
            var kernel = link(arena);
            var result = arena.allocate(JAVA_INT);
            result.set(JAVA_INT, 0, 123);
            assertEquals(6, (int) kernel.invokeExact(0, -1, result));
            assertEquals(123, result.get(JAVA_INT, 0));
        }
    }
}
