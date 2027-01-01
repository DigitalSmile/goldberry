package dev.goldberry.compiler.wala;

import static java.lang.classfile.ClassFile.ACC_FINAL;
import static java.lang.classfile.ClassFile.ACC_STATIC;
import static java.lang.classfile.Opcode.IF_ICMPEQ;
import static java.lang.constant.ConstantDescs.CD_Double;
import static java.lang.constant.ConstantDescs.CD_Float;
import static java.lang.constant.ConstantDescs.CD_double;
import static java.lang.constant.ConstantDescs.CD_float;
import static java.lang.constant.ConstantDescs.CD_int;
import static java.lang.constant.ConstantDescs.CD_long;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.ConstantValueAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.foreign.Arena;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class FloatingLiteralsTest {
    private static final String NAME = "dev.goldberry.compiler.wala.RawLiterals";

    private static byte[] bytecode() {
        var owner = ClassDesc.of(NAME);
        var floatBits = MethodTypeDesc.of(CD_int, CD_float);
        var doubleBits = MethodTypeDesc.of(CD_long, CD_double);
        var bytes = ClassFile.of().build(owner, file -> file
                .withField("f", CD_float, f -> f.withFlags(ACC_STATIC | ACC_FINAL)
                        .with(ConstantValueAttribute.of(Float.MAX_VALUE)))
                .withField("d", CD_double, f -> f.withFlags(ACC_STATIC | ACC_FINAL)
                        .with(ConstantValueAttribute.of(-Double.MAX_VALUE)))
                .withMethodBody("run", MethodTypeDesc.of(CD_int, CD_int, CD_int), ACC_STATIC, b -> {
                    int op = 0;
                    for (float value : new float[]{Float.MAX_VALUE, -Float.MAX_VALUE, -0.0f})
                        b.iload(0).loadConstant(op++).ifThen(IF_ICMPEQ, c -> c.ldc(value)
                                .invokestatic(CD_Float, "floatToRawIntBits", floatBits).ireturn());
                    b.iload(0).loadConstant(op++).ifThen(IF_ICMPEQ, c -> c.getstatic(owner, "f", CD_float)
                            .invokestatic(CD_Float, "floatToRawIntBits", floatBits).ireturn());
                    for (double value : new double[]{Double.MAX_VALUE, -Double.MAX_VALUE, -0.0})
                        b.iload(0).loadConstant(op++).ifThen(IF_ICMPEQ, c -> c.ldc(value)
                                .invokestatic(CD_Double, "doubleToRawLongBits", doubleBits).iload(1).lushr().l2i().ireturn());
                    b.getstatic(owner, "d", CD_double)
                            .invokestatic(CD_Double, "doubleToRawLongBits", doubleBits).iload(1).lushr().l2i().ireturn();
                }));
        // The class-file writer canonicalizes NaNs. Replace the high word of each unique finite marker.
        var data = ByteBuffer.wrap(bytes);
        replace(data, 0x7f7fffff, 0x7fc01001);
        replace(data, 0xff7fffff, 0xffc02002);
        replace(data, 0x7fefffff, 0x7ff83003);
        replace(data, 0xffefffff, 0xfff84004);
        return bytes;
    }

    private static void replace(ByteBuffer data, int marker, int bits) {
        int matches = 0;
        for (int i = 0; i <= data.limit() - Integer.BYTES; i++) {
            if (data.getInt(i) != marker) continue;
            data.putInt(i, bits);
            matches++;
        }
        assertEquals(1, matches);
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void preservesDistinctNaNsAndNegativeZeroInOneMethod(@TempDir Path work) throws Throwable {
        var bytes = bytecode();
        var lookup = MethodHandles.lookup().defineHiddenClass(bytes, true);
        var reference = lookup.findStatic(lookup.lookupClass(), "run",
                MethodType.methodType(int.class, int.class, int.class));
        var input = Files.write(work.resolve("RawLiterals.class"), bytes);
        WalaMain.main(new String[]{"x86_64-linux-gnu", NAME + ".run(II)I",
                input.toString(), work.resolve("out").toString()});
        try (var arena = Arena.ofConfined()) {
            var kernel = WalaMainTest.link(arena, work);
            var result = arena.allocate(JAVA_INT);
            for (int op = 0; op < 8; op++) {
                for (int shift = 0; shift < (op < 4 ? 32 : 64); shift += 32) {
                    int expected = (int) reference.invokeExact(op, shift);
                    result.set(JAVA_INT, 0, ~expected);
                    assertEquals(0, (int) kernel.invokeExact(op, shift, result));
                    assertEquals(expected, result.get(JAVA_INT, 0), "operation " + op + ", shift " + shift);
                }
            }
        }
    }
}
