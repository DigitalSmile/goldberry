package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.Instruction;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

/// Exercises both branches with a synthetic target, including a handler
/// and an overload whose body must stay unchanged.
final class DarwinBuilderTest {
    static int flag(int mode) {
        try {
            return 1024 / mode;
        } catch (ArithmeticException e) {
            return -1;
        }
    }

    static int flag() {
        return 7;
    }

    public static void main(String[] args) throws Throwable {
        var cf = ClassFile.of();
        byte[] host = DarwinBuilderTest.class.getResourceAsStream("DarwinBuilderTest.class").readAllBytes();
        byte[] target = cf.transformClass(cf.parse(host), ClassTransform.transformingMethodBodies(
                m -> m.methodName().equalsString("flag"), (code, e) -> {
                    if (e instanceof ConstantInstruction c && Integer.valueOf(1024).equals(c.constantValue())) {
                        code.bipush(8);
                    } else {
                        code.with(e);
                    }
                }));
        var changed = new ArrayList<String>();
        byte[] merged = DarwinBuilder.withTargetConstants(host, target, changed);
        if (!changed.equals(List.of("dev/goldberry/prototype/DarwinBuilderTest.flag"))) {
            throw new AssertionError(changed);
        }
        var audited = new ArrayList<String>();
        DarwinRuntimeAudit.verify(cf.parse(host), cf.parse(target), null, cf.parse(merged), audited);
        if (!audited.equals(List.of("dev/goldberry/prototype/DarwinBuilderTest.flag(I)I"))) {
            throw new AssertionError(audited);
        }
        expectDrift(host, target, host, "Missing target dispatch");
        // Same integer sequence and dispatch, different behavior. A comparison
        // of just the replacement list or the constants would miss this.
        byte[] wrong = cf.transformClass(cf.parse(merged), ClassTransform.transformingMethodBodies(
                m -> m.methodName().equalsString("flag"), (code, e) -> {
                    if (e instanceof Instruction op && op.opcode() == Opcode.IDIV) {
                        code.irem();
                    } else {
                        code.with(e);
                    }
                }));
        expectDrift(host, target, wrong, "Darwin branch");
        byte[] swapped = DarwinBuilder.withTargetConstants(target, host, new ArrayList<>());
        expectDrift(host, target, swapped, "Darwin branch");
        expectDrift(wrongHost(cf, host), target, merged, "Compiler branch");
        checkBranches(merged, "jdk/internal/util/OperatingSystem", "isMacOS");
        var arm = UnixBuilder.withTargetConstants(host, target, new ArrayList<>(),
                ClassDesc.of("jdk.internal.util.Architecture"), "isAARCH64");
        checkBranches(arm, "jdk/internal/util/Architecture", "isAARCH64");
        checkWindowsCopies();
        if (args.length > 0) {
            var linkers = Map.of("LinuxAArch64", "aarch64/linux/LinuxAArch64Linker",
                    "MacOsAArch64", "aarch64/macos/MacOsAArch64Linker",
                    "Win64", "x64/windows/Windowsx64Linker", "SysV", "x64/sysv/SysVx64Linker");
            for (var abi : linkers.keySet()) {
                var out = Path.of(args[0]);
                UnixBuilder.foreignAbi(out, abi);
                var patched = cf.parse(out.resolve("com/oracle/svm/core/foreign/AbiUtils.class"));
                var create = patched.methods().stream().filter(m -> m.methodName().equalsString("create"))
                        .findFirst().orElseThrow().code().orElseThrow();
                if (create.elementStream().noneMatch(e -> e instanceof InvokeInstruction call
                        && call.name().equalsString("<init>")
                        && call.owner().asInternalName().equals("com/oracle/svm/core/foreign/ABIs$" + abi))) {
                    throw new AssertionError("Missing ABI constructor for " + abi);
                }
                var feature = cf.parse(out.resolve("com/oracle/svm/hosted/foreign/ForeignFunctionsFeature.class"));
                var init = feature.methods().stream().filter(m -> m.methodName().equalsString("<clinit>"))
                        .findFirst().orElseThrow().code().orElseThrow();
                var owner = "jdk/internal/foreign/abi/" + linkers.get(abi);
                var factories = init.elementStream().filter(InvokeInstruction.class::isInstance)
                        .map(InvokeInstruction.class::cast)
                        .filter(call -> call.name().equalsString("nativeLinker") || call.name().equalsString("getInstance"))
                        .toList();
                if (factories.size() != 1 || !factories.getFirst().owner().asInternalName().equals(owner)
                        || !factories.getFirst().type().equalsString("()L" + owner + ";")) {
                    throw new AssertionError("Wrong direct upcall linker for " + abi);
                }
            }
        }
    }

    // A class absent on Windows must match the corresponding entry in the target JMOD.
    private static void checkWindowsCopies() throws IOException {
        var patch = Files.createTempDirectory("Darwin classes ");
        var name = "java/lang/Object";
        var path = patch.resolve(name + ".class");
        try (var jmod = new ZipFile(Path.of(System.getProperty("java.home"), "jmods/java.base.jmod").toFile())) {
            Files.createDirectories(path.getParent());
            try (var source = jmod.getInputStream(jmod.getEntry("classes/" + name + ".class"))) {
                Files.copy(source, path);
            }
            var verified = DarwinRuntimeAudit.verifyCopies(jmod, patch, List.of(name));
            if (!verified.contains(name + ".<init>()V")) throw new AssertionError("Missing verified constructor");
            Files.writeString(path, "wrong bytecode");
            try {
                DarwinRuntimeAudit.verifyCopies(jmod, patch, List.of(name));
                throw new AssertionError("Accepted a changed target class");
            } catch (IOException failure) {
                if (!failure.getMessage().contains("differs from Darwin JMOD")) throw failure;
            }
        } finally {
            Files.deleteIfExists(path);
            Files.deleteIfExists(path.getParent());
            Files.deleteIfExists(path.getParent().getParent());
            Files.delete(patch);
        }
    }

    private static void checkBranches(byte[] merged, String owner, String predicate) throws Throwable {
        var cf = ClassFile.of();
        for (boolean target : new boolean[]{false, true}) {
            byte[] selected = cf.transformClass(cf.parse(merged), ClassTransform.transformingMethodBodies(
                    (code, e) -> {
                        if (e instanceof InvokeInstruction call && call.name().equalsString(predicate)
                                && call.owner().asInternalName().equals(owner)) {
                            code.loadConstant(target ? 1 : 0);
                        } else {
                            code.with(e);
                        }
                    }));
            var lookup = MethodHandles.lookup().defineHiddenClass(selected, true);
            var flag = lookup.findStatic(lookup.lookupClass(), "flag", MethodType.methodType(int.class, int.class));
            if ((int) flag.invokeExact(1) != (target ? 8 : 1024) || (int) flag.invokeExact(0) != -1) {
                throw new AssertionError("Incorrect file flag or exception handler");
            }
        }
    }

    private static byte[] wrongHost(ClassFile cf, byte[] host) {
        return cf.transformClass(cf.parse(host), ClassTransform.transformingMethodBodies(
                m -> m.methodName().equalsString("flag"), (code, e) -> {
                    if (e instanceof ConstantInstruction c && Integer.valueOf(1024).equals(c.constantValue())) {
                        code.sipush(512);
                    } else {
                        code.with(e);
                    }
                }));
    }

    private static void expectDrift(byte[] host, byte[] mac, byte[] merged, String expected) {
        var cf = ClassFile.of();
        try {
            DarwinRuntimeAudit.verify(cf.parse(host), cf.parse(mac), null, cf.parse(merged), new ArrayList<>());
            throw new AssertionError("Accepted " + expected);
        } catch (IllegalStateException e) {
            if (!e.getMessage().contains(expected)) {
                throw e;
            }
        }
    }
}
