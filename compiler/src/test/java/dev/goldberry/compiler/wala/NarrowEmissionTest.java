package dev.goldberry.compiler.wala;

import static java.lang.classfile.ClassFile.ACC_FINAL;
import static java.lang.classfile.ClassFile.ACC_STATIC;
import static java.lang.classfile.Opcode.IF_ICMPEQ;
import static java.lang.constant.ConstantDescs.CD_boolean;
import static java.lang.constant.ConstantDescs.CD_byte;
import static java.lang.constant.ConstantDescs.CD_char;
import static java.lang.constant.ConstantDescs.CD_int;
import static java.lang.constant.ConstantDescs.CD_short;
import static java.lang.constant.ConstantDescs.CD_void;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.classfile.ClassFile;
import java.lang.classfile.TypeKind;
import java.lang.classfile.attribute.ConstantValueAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.foreign.Arena;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class NarrowEmissionTest {
    private static final List<ClassDesc> TYPES = List.of(CD_boolean, CD_byte, CD_short, CD_char);
    private static final String NAME = "dev.goldberry.compiler.wala.RawNarrow";

    // Pass raw ints across each boundary without the explicit conversions javac would insert.
    static byte[] bytecode() {
        var owner = ClassDesc.of(NAME);
        return ClassFile.of().build(owner, file -> {
            for (var type : TYPES) {
                var suffix = type.descriptorString();
                file.withField("value" + suffix, type, ACC_STATIC)
                        .withField("constant" + suffix, type, field -> field.withFlags(ACC_STATIC | ACC_FINAL)
                                .with(ConstantValueAttribute.of(0x180fe)))
                        .withMethodBody("pass", MethodTypeDesc.of(CD_int, type), ACC_STATIC, b -> b.iload(0).ireturn())
                        .withMethodBody("result" + suffix, MethodTypeDesc.of(type, CD_int), ACC_STATIC,
                                b -> b.iload(0).ireturn());
            }
            file.withMethodBody("<clinit>", MethodTypeDesc.of(CD_void), ACC_STATIC, b -> {
                for (var type : TYPES)
                    b.loadConstant(0x180ff).putstatic(owner, "value" + type.descriptorString(), type);
                b.return_();
            });
            file.withMethodBody("run", MethodTypeDesc.of(CD_int, CD_int, CD_int), ACC_STATIC, b -> {
                int op = 0;
                for (var type : TYPES) {
                    var suffix = type.descriptorString();
                    var kind = TypeKind.from(type);
                    b.iload(1).loadConstant(op++).ifThen(IF_ICMPEQ, c -> c.iload(0)
                            .invokestatic(owner, "pass", MethodTypeDesc.of(CD_int, type)).ireturn());
                    b.iload(1).loadConstant(op++).ifThen(IF_ICMPEQ, c -> c.iload(0)
                            .invokestatic(owner, "result" + suffix, MethodTypeDesc.of(type, CD_int)).ireturn());
                    b.iload(1).loadConstant(op++).ifThen(IF_ICMPEQ, c -> c.iconst_1().newarray(kind).dup()
                            .iconst_0().iload(0).arrayStore(kind).iconst_0().arrayLoad(kind).ireturn());
                    b.iload(1).loadConstant(op++).ifThen(IF_ICMPEQ, c ->
                            c.getstatic(owner, "value" + suffix, type).ireturn());
                    b.iload(1).loadConstant(op++).ifThen(IF_ICMPEQ, c ->
                            c.getstatic(owner, "constant" + suffix, type).ireturn());
                }
                b.iconst_m1().ireturn();
            });
        });
    }

    @Test
    @EnabledOnOs(value = OS.LINUX, architectures = "amd64")
    @EnabledIfEnvironmentVariable(named = "LLVM_LIBRARY", matches = ".+")
    void matchesHotSpotForUnconvertedIntOperands(@TempDir Path work) throws Throwable {
        var bytes = bytecode();
        var lookup = MethodHandles.lookup().defineHiddenClass(bytes, true);
        var reference = lookup.findStatic(lookup.lookupClass(), "run",
                MethodType.methodType(int.class, int.class, int.class));
        var input = Files.write(work.resolve("RawNarrow.class"), bytes);
        WalaMain.main(new String[]{"x86_64-linux-gnu", NAME + ".run(II)I",
                input.toString(), work.resolve("out").toString()});
        try (var arena = Arena.ofConfined()) {
            var kernel = WalaMainTest.link(arena, work);
            var result = arena.allocate(JAVA_INT);
            for (int op = 0; op < TYPES.size() * 5; op++) {
                for (int x : new int[]{Integer.MIN_VALUE, -32769, -129, -1, 0, 1, 2, 3,
                        128, 255, 32768, 65535, 65536, Integer.MAX_VALUE}) {
                    int expected = (int) reference.invokeExact(x, op);
                    result.set(JAVA_INT, 0, ~expected);
                    assertEquals(0, (int) kernel.invokeExact(x, op, result));
                    assertEquals(expected, result.get(JAVA_INT, 0), "operation " + op + ", input " + x);
                }
            }
        }
    }
}
