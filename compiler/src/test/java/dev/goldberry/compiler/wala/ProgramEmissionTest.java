package dev.goldberry.compiler.wala;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.classfile.ClassFile;
import java.lang.classfile.TypeKind;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.foreign.Arena;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.compiler.llvm.WalaLlvm;

class ProgramEmissionTest {
    static class Rates {
        static final long BASE = scale(7);

        static long scale(int n) { return (1L << 32) + n; }
        static long divide(long value, int divisor) { return (value + BASE) / divisor; }
    }

    static int run(int count, int step) {
        long total = 1;
        for (int i = 0; i < count; i++)
            total += (i & 1) == 0 ? Rates.divide(total, step - i) : Rates.BASE;
        return (int) (total ^ (total >>> 32));
    }

    static int copy(int shift, int length) {
        int[] values = {1, 2, 3, 4};
        byte[] bytes = {-1, -2, -3, -4};
        byte[] result = new byte[4];
        int from = shift < 0 ? -shift : 0;
        int to = shift < 0 ? 0 : shift;
        System.arraycopy(shift == 5 ? null : values, from, shift == 6 ? null : values, to, length);
        System.arraycopy(bytes, to, bytes, from, length);
        System.arraycopy(bytes, 0, result, 0, length);
        int hash = 0;
        for (int i = 0; i < 4; i++) hash = hash * 31 + values[i] * 10 + result[i];
        return hash;
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void copiesPrimitiveRangesWithoutRuntimeImports(@TempDir Path work) throws Throwable {
        var owner = ProgramEmissionTest.class;
        var classes = Path.of(owner.getProtectionDomain().getCodeSource().getLocation().toURI());
        WalaMain.main(new String[]{"x86_64-linux-gnu", owner.getName() + ".copy(II)I",
                classes.toString(), work.resolve("out").toString()});
        try (var arena = Arena.ofConfined()) {
            var kernel = WalaMainTest.link(arena, work);
            var result = arena.allocate(JAVA_INT);
            for (int shift : List.of(Integer.MIN_VALUE, -4, -1, 0, 1, 4, 5, 6, Integer.MAX_VALUE)) {
                for (int length : List.of(-1, 0, 1, 3, 4, Integer.MAX_VALUE)) {
                    result.set(JAVA_INT, 0, 123);
                    int status = (int) kernel.invokeExact(shift, length, result);
                    try {
                        int expected = copy(shift, length);
                        assertEquals(0, status);
                        assertEquals(expected, result.get(JAVA_INT, 0));
                    } catch (NullPointerException | IndexOutOfBoundsException failure) {
                        assertEquals(failure instanceof NullPointerException ? 6 : 3, status);
                        assertEquals(123, result.get(JAVA_INT, 0));
                    }
                }
            }
        }
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void narrowsByteStoresAndChecksTheIndex(@TempDir Path work) throws Throwable {
        var input = work.resolve("ByteStores.class");
        // Exercise bastore directly without javac first narrowing the int with i2b.
        ClassFile.of().buildTo(input, ClassDesc.of("ByteStores"), type ->
                type.withMethodBody("run", MethodTypeDesc.ofDescriptor("(II)I"), ClassFile.ACC_STATIC, code ->
                        code.iconst_1().newarray(TypeKind.BYTE).dup().iload(1).iload(0).bastore()
                                .iconst_0().baload().ireturn()));
        WalaMain.main(new String[]{"x86_64-linux-gnu", "ByteStores.run(II)I",
                input.toString(), work.resolve("out").toString()});
        try (var arena = Arena.ofConfined()) {
            var kernel = WalaMainTest.link(arena, work);
            var result = arena.allocate(JAVA_INT);
            for (int value : List.of(-129, -128, 127, 128, 255, 256)) {
                assertEquals(0, (int) kernel.invokeExact(value, 0, result));
                assertEquals((byte) value, result.get(JAVA_INT, 0));
            }
            result.set(JAVA_INT, 0, 123);
            assertEquals(3, (int) kernel.invokeExact(5, 1, result));
            assertEquals(123, result.get(JAVA_INT, 0));
        }
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void emitsIndependentKernelsFromOneGraphAndPropagatesLateHelperFailures(@TempDir Path work) throws Throwable {
        var owner = ProgramEmissionTest.class;
        var classes = Path.of(owner.getProtectionDomain().getCodeSource().getLocation().toURI());
        var program = WalaMain.graph(classes, null, owner.getName() + ".run(II)I");
        var llvm = Path.of(System.getenv("LLVM_LIBRARY"));
        for (var target : List.of("x86_64-linux-gnu", "x86_64-linux-musl")) {
            var directory = Files.createDirectory(work.resolve(target));
            WalaLlvm.emit(program, llvm, target, directory.resolve("out"));
            try (var arena = Arena.ofConfined()) {
                var kernel = WalaMainTest.link(arena, directory);
                var result = arena.allocate(JAVA_INT);
                for (int count : List.of(0, 1, 2, 5)) {
                    assertEquals(0, (int) kernel.invokeExact(count, 1, result));
                    assertEquals(run(count, 1), result.get(JAVA_INT, 0));
                }
                // The first division succeeds. The third iteration must leave the caller's result intact.
                result.set(JAVA_INT, 0, 123);
                assertEquals(2, (int) kernel.invokeExact(3, 2, result));
                assertEquals(123, result.get(JAVA_INT, 0));
            }
        }
    }
}
