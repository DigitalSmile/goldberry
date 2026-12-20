package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeModel;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.nio.file.Path;
import java.util.List;

import com.oracle.svm.core.annotate.TargetClass;

/// Run on each host with the same arguments as LinuxBuilder and both provider sources compiled.
final class LinuxBuilderTest {
    public static void main(String[] args) throws Exception {
        var out = Path.of(args[0]);
        var arm = args[2].equals("linux-aarch64");
        reject(args[0], Path.of(System.getProperty("java.home"), "jmods/java.base.jmod").toString(), args[2]);
        reject(args[0], args[1], arm ? "linux-x64" : "linux-aarch64");
        LinuxBuilder.main(args);

        var cf = ClassFile.of();
        var open = body(cf.parse(out.resolve("java.base/sun/nio/fs/UnixChannelFactory.class")), "open");
        var predicate = arm ? "isAARCH64" : "isX64";
        var first = open.elementStream().filter(InvokeInstruction.class::isInstance).findFirst().orElseThrow();
        if (!(first instanceof InvokeInstruction call && call.name().equalsString(predicate)
                && call.owner().asInternalName().equals("jdk/internal/util/Architecture"))) {
            throw new AssertionError("Missing architecture dispatch to " + predicate);
        }
        // O_NOFOLLOW and O_DIRECT in the target body, followed by the original host body.
        var flags = open.elementStream().filter(ConstantInstruction.class::isInstance)
                .map(e -> ((ConstantInstruction) e).constantValue())
                .filter(value -> value instanceof Integer n && List.of(32768, 65536, 131072, 16384).contains(n))
                .toList();
        var expected = arm ? List.of(32768, 65536, 131072, 16384) : List.of(131072, 16384, 32768, 65536);
        if (!flags.equals(expected)) throw new AssertionError("Unexpected file flags " + flags);

        var create = body(cf.parse(out.resolve("foreign/com/oracle/svm/core/foreign/AbiUtils.class")), "create");
        var abi = arm ? "LinuxAArch64" : "SysV";
        if (create.elementStream().noneMatch(e -> e instanceof InvokeInstruction init
                && init.name().equalsString("<init>")
                && init.owner().asInternalName().equals("com/oracle/svm/core/foreign/ABIs$" + abi))) {
            throw new AssertionError("Missing ABI constructor for " + abi);
        }
        var prefix = "dev.goldberry.prototype.linux.";
        var architecture = Class.forName(prefix + (arm ? "ArmArchitecture" : "X64Architecture"));
        checkCurrent(architecture, arm ? "AARCH64" : "X64");
        for (var method : List.of("isX64", "isAARCH64")) {
            var test = architecture.getDeclaredMethod(method);
            test.setAccessible(true);
            if (!test.invoke(null).equals(method.equals(predicate))) {
                throw new AssertionError("Incorrect target predicate " + method);
            }
        }
        checkCurrent(Class.forName(prefix + (arm ? "LinuxABI" : "SysVABI")), arm ? "LINUX_AARCH_64" : "SYS_V");
        var linker = Class.forName(prefix + (arm ? "ArmLinker" : "X64Linker"));
        var actual = linker.getAnnotation(TargetClass.class).className();
        var expectedLinker = arm ? "aarch64.linux.LinuxAArch64Linker" : "x64.sysv.SysVx64Linker";
        if (!actual.equals("jdk.internal.foreign.abi." + expectedLinker)) throw new AssertionError(actual);
        var provider = Class.forName(prefix + (arm ? "TargetLinker" : "X64TargetLinker"));
        if (body(provider, "getSystemLinker").elementStream().noneMatch(e -> e instanceof InvokeInstruction getter
                && getter.owner().asSymbol().equals(linker.describeConstable().orElseThrow())
                && getter.name().equalsString("getInstance"))) {
            throw new AssertionError("Expected " + expectedLinker + ".getInstance()");
        }
    }

    private static void checkCurrent(Class<?> type, String value) throws IOException {
        if (body(type, "current").elementStream().noneMatch(e -> e instanceof FieldInstruction field
                && field.name().equalsString(value))) throw new AssertionError("Expected " + value);
    }

    private static CodeModel body(Class<?> type, String method) throws IOException {
        try (var input = type.getResourceAsStream(type.getSimpleName() + ".class")) {
            return body(ClassFile.of().parse(input.readAllBytes()), method);
        }
    }

    private static CodeModel body(ClassModel type, String method) {
        return type.methods().stream().filter(m -> m.methodName().equalsString(method))
                .findFirst().orElseThrow().code().orElseThrow();
    }

    private static void reject(String... args) throws IOException {
        try {
            LinuxBuilder.main(args);
            throw new AssertionError("Accepted mismatched Linux platforms");
        } catch (IOException problem) {
            if (!problem.getMessage().startsWith("Expected linux-")) throw problem;
        }
    }
}
