package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.foreign.Linker;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.jar.JarFile;

/// Patches the private Native Image builder shared by the Unix cross-builds.
final class UnixBuilder {
    private static final Path BUILDER = Path.of(System.getProperty("java.home"), "lib/svm/builder");

    static void objectFormat(Path out, String name) throws IOException {
        var format = ClassDesc.of("com.oracle.objectfile.ObjectFile$Format");
        replace(out, "objectfile", "com.oracle.objectfile.ObjectFile", "getNativeFormat", format,
                code -> code.getstatic(format, name, format).areturn());
    }

    // javac uses the host's concrete file system provider in three callers. Both implementations
    // must fit the same descriptors so the image can substitute its own factory.
    static void generalizeProvider(Path out, String hostProvider) throws IOException {
        var cf = ClassFile.of();
        var provider = ClassDesc.of("sun.nio.fs.UnixFileSystemProvider");
        var rewrite = ClassTransform.transformingMethodBodies((code, element) -> {
            if (element instanceof InvokeInstruction call && call.name().equalsString("instance")
                    && call.owner().asInternalName().equals("sun/nio/fs/DefaultFileSystemProvider")) {
                code.invokestatic(call.owner().asSymbol(), "instance", MethodTypeDesc.of(provider));
            } else if (element instanceof InvokeInstruction call && call.name().equalsString("getFileTypeDetector")
                    && call.owner().asInternalName().equals(hostProvider)) {
                code.invokevirtual(provider, "getFileTypeDetector", call.typeSymbol());
            } else {
                code.with(element);
            }
        });
        for (var name : List.of("java/nio/file/FileSystems$DefaultFileSystemHolder",
                "sun/nio/ch/UnixDomainSockets", "sun/nio/fs/DefaultFileTypeDetector")) {
            var entry = name + ".class";
            try (var input = Object.class.getResourceAsStream("/" + entry)) {
                if (input == null) throw new IOException("Missing host class " + name);
                var file = out.resolve(entry);
                Files.createDirectories(file.getParent());
                Files.write(file, cf.transformClass(cf.parse(input.readAllBytes()), rewrite));
            }
        }
    }

    static void foreignAbi(Path out, String abiName) throws IOException {
        var linker = switch (abiName) {
            case "LinuxAArch64" -> "aarch64.linux.LinuxAArch64Linker";
            case "MacOsAArch64" -> "aarch64.macos.MacOsAArch64Linker";
            case "SysV" -> "x64.sysv.SysVx64Linker";
            case "Win64" -> "x64.windows.Windowsx64Linker";
            default -> throw new IOException("Unsupported foreign ABI " + abiName);
        };
        upcallLinker(out, ClassDesc.of("jdk.internal.foreign.abi." + linker));
        var abi = ClassDesc.of("com.oracle.svm.core.foreign.ABIs").nested(abiName);
        replace(out, "svm-foreign", "com.oracle.svm.core.foreign.AbiUtils",
                "create", ClassDesc.of("com.oracle.svm.core.foreign.AbiUtils"), code ->
                        code.new_(abi).dup().invokespecial(abi, "<init>", MethodTypeDesc.ofDescriptor("()V")).areturn());
    }

    // CE 25i6 builds direct callback handles with a linker cached outside AbiUtils.
    // A by-value struct can use entirely different carriers on the two platforms.
    // Select the target only in this hosted feature. HotSpot still uses its own linker.
    private static void upcallLinker(Path out, ClassDesc linker) throws IOException {
        var entry = "com/oracle/svm/hosted/foreign/ForeignFunctionsFeature.class";
        var cf = ClassFile.of();
        var factory = Linker.class.describeConstable().orElseThrow();
        var signature = MethodTypeDesc.of(factory);
        try (var jar = new JarFile(BUILDER.resolve("svm-foreign.jar").toFile())) {
            var feature = jar.getJarEntry(entry);
            if (feature == null) throw new IOException("Missing " + entry);
            var model = cf.parse(jar.getInputStream(feature).readAllBytes());
            var replacements = new int[1];
            var bytes = cf.transformClass(model, ClassTransform.transformingMethodBodies(
                    method -> method.methodName().equalsString("<clinit>"), (code, part) -> {
                if (part instanceof InvokeInstruction call && call.opcode() == Opcode.INVOKESTATIC
                        && call.owner().asSymbol().equals(factory) && call.name().equalsString("nativeLinker")
                        && call.typeSymbol().equals(signature)) {
                    code.invokestatic(linker, "getInstance", MethodTypeDesc.of(linker));
                    replacements[0]++;
                } else {
                    code.with(part);
                }
            }));
            if (replacements[0] != 1) throw new IOException("Unexpected direct upcall linker in " + entry);
            Files.createDirectories(out.resolve(entry).getParent());
            Files.write(out.resolve(entry), bytes);
        }
    }

    // Keep complete bodies, including exception handlers, when javac inlines target-specific integers.
    static byte[] withTargetConstants(byte[] host, byte[] target, List<String> changed,
                                      ClassDesc predicateOwner, String predicate) {
        var cf = ClassFile.of();
        var hostClass = cf.parse(host);
        var targetClass = cf.parse(target);
        String name = hostClass.thisClass().asInternalName();
        if (!name.equals(targetClass.thisClass().asInternalName())) {
            throw new IllegalArgumentException("Mismatched class for " + name);
        }
        return cf.transformClass(hostClass, (builder, element) -> {
            if (!(element instanceof MethodModel method) || method.code().isEmpty()) {
                builder.with(element);
                return;
            }
            var original = method.code().orElseThrow();
            var replacement = targetClass.methods().stream()
                    .filter(m -> m.methodName().equalsString(method.methodName().stringValue())
                            && m.methodTypeSymbol().equals(method.methodTypeSymbol()))
                    .findFirst().flatMap(MethodModel::code).orElseThrow();
            if (integers(original).equals(integers(replacement))) {
                builder.with(method);
                return;
            }
            changed.add(name + "." + method.methodName().stringValue());
            builder.transformMethod(method, selectBody(replacement, predicateOwner, predicate));
        });
    }

    static MethodTransform selectBody(CodeModel replacement, ClassDesc predicateOwner, String predicate) {
        return (mb, part) -> {
            if (part instanceof CodeModel original) {
                mb.withCode(code -> {
                    var hostBody = code.newLabel();
                    code.invokestatic(predicateOwner, predicate, MethodTypeDesc.ofDescriptor("()Z")).ifeq(hostBody);
                    replacement.forEach(code);
                    code.labelBinding(hostBody);
                    original.forEach(code);
                });
            } else {
                mb.with(part);
            }
        };
    }

    private static List<Integer> integers(CodeModel body) {
        return body.elementStream().filter(ConstantInstruction.class::isInstance)
                .map(e -> ((ConstantInstruction) e).constantValue())
                .filter(Integer.class::isInstance).map(Integer.class::cast).toList();
    }

    static void replace(Path out, String jar, String type, String method, ClassDesc result,
                        Consumer<CodeBuilder> body) throws IOException {
        String entry = type.replace('.', '/') + ".class";
        var cf = ClassFile.of();
        try (var file = new JarFile(BUILDER.resolve(jar + ".jar").toFile())) {
            var model = cf.parse(file.getInputStream(file.getJarEntry(entry)).readAllBytes());
            var target = model.methods().stream().filter(m -> m.methodName().equalsString(method)
                    && m.methodTypeSymbol().equals(MethodTypeDesc.of(result))).findFirst().orElseThrow();
            var rewrite = MethodTransform.dropping(CodeModel.class::isInstance)
                    .andThen(MethodTransform.endHandler(builder -> builder.withCode(body)));
            byte[] bytes = cf.transformClass(model, ClassTransform.transformingMethods(target::equals, rewrite));
            Path dest = out.resolve(entry);
            Files.createDirectories(dest.getParent());
            Files.write(dest, bytes);
        }
    }
}
