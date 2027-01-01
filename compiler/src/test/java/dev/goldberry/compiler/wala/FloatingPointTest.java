package dev.goldberry.compiler.wala;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.foreign.Arena;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.compiler.wala.analysis.HeapAnalysis;

class FloatingPointTest {
    static final int OPERATIONS = 40;

    // Two calls expose both words of a 64-bit value over the integer kernel ABI.
    static int run(int x, int selector) {
        float f = Float.intBitsToFloat(x);
        double d = Double.longBitsToDouble((long) x << 32);
        long value = switch (selector >> 1) {
            case 0 -> Float.floatToRawIntBits(f);
            case 1 -> Double.doubleToRawLongBits(d);
            case 2 -> Float.floatToIntBits(f);
            case 3 -> Double.doubleToLongBits(d);
            case 4 -> Float.floatToRawIntBits(-f);
            case 5 -> Double.doubleToRawLongBits(-d);
            case 6 -> Float.floatToIntBits(1f / f);
            case 7 -> Double.doubleToLongBits(1.0 / d);
            case 8 -> Float.floatToIntBits(f % -2.5f);
            case 9 -> Double.doubleToLongBits(-2.5 % d);
            case 10 -> (int) f;
            case 11 -> (int) d;
            case 12 -> (long) f;
            case 13 -> (long) d;
            case 14 -> (byte) f;
            case 15 -> (char) d;
            case 16 -> (short) d;
            case 17 -> Float.floatToIntBits(x);
            case 18 -> Double.doubleToLongBits(x);
            case 19 -> Float.floatToIntBits(((long) x << 32) + 1);
            case 20 -> Double.doubleToLongBits(((long) x << 32) + 1);
            case 21 -> Double.doubleToLongBits(f);
            case 22 -> Float.floatToIntBits((float) d);
            case 23 -> Float.compare(f, 0f);
            case 24 -> Double.compare(-0.0, d);
            case 25 -> (f < 0f ? 1 : 0) | (0f < f ? 2 : 0) | (f > 0f ? 4 : 0) | (0f > f ? 8 : 0);
            case 26 -> (d <= 0 ? 1 : 0) | (0 <= d ? 2 : 0) | (d >= 0 ? 4 : 0) | (0 >= d ? 8 : 0);
            case 27 -> Float.floatToRawIntBits(Math.min(f, 0f));
            case 28 -> Double.doubleToRawLongBits(Math.max(-0.0, d));
            case 29 -> Float.floatToRawIntBits(Math.copySign(f, -1f));
            case 30 -> Double.doubleToRawLongBits(Math.abs(d));
            case 31 -> Float.floatToIntBits(Math.signum(f));
            case 32 -> Double.doubleToLongBits(StrictMath.copySign(1.0, d));
            case 33 -> Float.floatToIntBits(f * (1f - 0x1p-13f) - 1f);
            case 34 -> Float.floatToIntBits(Math.fma(f, 1f - 0x1p-13f, -1f));
            case 35 -> Double.doubleToLongBits(d + Double.MIN_VALUE);
            case 36 -> Float.floatToIntBits(f + Float.MIN_VALUE);
            case 37 -> Double.doubleToLongBits(d * 0.5);
            case 38 -> Float.floatToIntBits(f * 0.5f);
            case 39 -> Double.doubleToLongBits(StrictMath.fma(d, d, -1.0));
            default -> -1L;
        };
        return (selector & 1) == 0 ? (int) value : (int) (value >>> 32);
    }

    static int[] inputs() {
        return new int[]{0, Integer.MIN_VALUE, 1, -1, 0x80000001, 0x007fffff, 0x00800000, 0x00100000,
                0x3f800000, 0x3f800400, 0x3ff00000, 0xbff00000, 0x7f7fffff, 0x7f800000, 0xff800000,
                0x7ff00000, 0xfff00000, 0x7fc01234, 0xffc05678, 0x7ff81234, 0xfff85678, 0x7fefffff,
                0x4effffff, 0x4f000000, 0xcf000000, 0x5f000000, 0xdf000000, 0x41e00000, 0xc1e00000,
                0x43e00000, 0xc3e00000, 16_777_217, -16_777_219, Integer.MAX_VALUE};
    }

    private static Path input() throws Exception {
        var owner = FloatingPointTest.class;
        return Path.of(owner.getProtectionDomain().getCodeSource().getLocation().toURI())
                .resolve(owner.getName().replace('.', '/') + ".class");
    }

    @Test
    void mathCallsStayIndependentOfTheManagedHeap() throws Exception {
        var program = WalaMain.graph(input(), null, FloatingPointTest.class.getName() + ".run(II)I");
        assertFalse(HeapAnalysis.requiresHeap(program));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void importsWindowsFusedOperationsFromTheUniversalCrt(@TempDir Path work) throws Exception {
        var output = work.resolve("out");
        WalaMain.main(new String[]{"x86_64-windows-gnu", FloatingPointTest.class.getName() + ".run(II)I",
                input().toString(), output.toString()});
        var object = Files.readString(output.resolve("kernel.o"), StandardCharsets.ISO_8859_1);
        assertTrue(object.contains("__imp_fma\0"));
        assertTrue(object.contains("__imp_fmaf\0"));
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void matchesHotSpotAtBothPrecisions(@TempDir Path work) throws Throwable {
        WalaMain.main(new String[]{"x86_64-linux-gnu", FloatingPointTest.class.getName() + ".run(II)I",
                input().toString(), work.resolve("out").toString()});
        try (var arena = Arena.ofConfined()) {
            var kernel = WalaMainTest.link(arena, work, "-lm");
            var result = arena.allocate(JAVA_INT);
            for (int x : inputs()) {
                for (int op = 0; op < OPERATIONS * 2; op++) {
                    int expected = run(x, op);
                    result.set(JAVA_INT, 0, ~expected);
                    assertEquals(0, (int) kernel.invokeExact(x, op, result));
                    assertEquals(expected, result.get(JAVA_INT, 0), "selector " + op + ", input " + Integer.toHexString(x));
                }
            }
        }
    }
}
