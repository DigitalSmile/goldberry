package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/// Selects the Darwin writer and ABI in a private, object-only builder.
final class DarwinBuilder {
    private static final Path BUILDER = Path.of(System.getProperty("java.home"), "lib/svm/builder");

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args[0]);
        generalizeProvider(out.resolve("java.base"));
        if (args.length > 1) {
            selectTargetMethods(out.resolve("java.base"), Path.of(args[1]));
        }
        var format = ClassDesc.of("com.oracle.objectfile.ObjectFile$Format");
        replace(out.resolve("objectfile"), "objectfile", "com.oracle.objectfile.ObjectFile",
                "getNativeFormat", format, code -> code.getstatic(format, "MACH_O", format).areturn());
        var abi = ClassDesc.of("com.oracle.svm.core.foreign.ABIs$MacOsAArch64");
        replace(out.resolve("foreign"), "svm-foreign", "com.oracle.svm.core.foreign.AbiUtils",
                "create", ClassDesc.of("com.oracle.svm.core.foreign.AbiUtils"), code ->
                        code.new_(abi).dup().invokespecial(abi, "<init>", MethodTypeDesc.ofDescriptor("()V")).areturn());
    }

    // javac embeds UnixConstants in their users. Replacing the constants class
    // alone leaves O_APPEND equal to Darwin's O_TRUNC. Keep each JDK's complete
    // method body, including exception handlers and combined flag expressions.
    private static void selectTargetMethods(Path out, Path jmod) throws IOException {
        var changed = new ArrayList<String>();
        try (var target = new ZipFile(jmod.toFile())) {
            selectPollerDefaults(out, target, changed);
            for (var file : target.stream().toList()) {
                if (!file.getName().startsWith("classes/sun/nio/")) {
                    continue;
                }
                String entry = file.getName().substring("classes/".length());
                if (!entry.endsWith(".class")
                        || !(entry.startsWith("sun/nio/fs/Unix")
                        || entry.equals("sun/nio/ch/SocketOptionRegistry$LazyInitialization.class"))) {
                    continue;
                }
                byte[] host = Object.class.getResourceAsStream("/" + entry).readAllBytes();
                byte[] mac = target.getInputStream(file).readAllBytes();
                if (Arrays.equals(host, mac)) {
                    continue;
                }
                int before = changed.size();
                byte[] patched = withTargetConstants(host, mac, changed);
                if (changed.size() == before) {
                    continue;
                }
                Path path = out.resolve(entry);
                Files.createDirectories(path.getParent());
                Files.write(path, patched);
            }
        }
        if (!changed.contains("sun/nio/fs/UnixChannelFactory.open")) {
            throw new IllegalStateException("Missing target UnixChannelFactory.open");
        }
        Files.write(out.getParent().resolve("target-methods.txt"), changed);
    }

    // The Mac provider inherits its defaults. Linux overrides them with a
    // continuation and processor-count policy. Replacing the poller constructors
    // alone leaves that policy active in the image.
    private static void selectPollerDefaults(Path out, ZipFile target, List<String> changed) throws IOException {
        var cf = ClassFile.of();
        String entry = "sun/nio/ch/DefaultPollerProvider.class";
        var host = cf.parse(Object.class.getResourceAsStream("/" + entry).readAllBytes());
        var mac = cf.parse(target.getInputStream(target.getEntry("classes/" + entry)).readAllBytes());
        var parent = cf.parse(target.getInputStream(
                target.getEntry("classes/sun/nio/ch/PollerProvider.class")).readAllBytes());
        byte[] patched = cf.transformClass(host, (builder, element) -> {
            if (element instanceof MethodModel method && (method.methodName().equalsString("defaultReadPollers")
                    || method.methodName().equalsString("defaultPollerMode"))) {
                var replacement = Stream.concat(mac.methods().stream(), parent.methods().stream())
                        .filter(m -> m.methodName().equalsString(method.methodName().stringValue())
                                && m.methodTypeSymbol().equals(method.methodTypeSymbol()))
                        .findFirst().flatMap(MethodModel::code).orElseThrow();
                changed.add(host.thisClass().asInternalName() + "." + method.methodName().stringValue());
                builder.transformMethod(method, selectBody(replacement));
            } else {
                builder.with(element);
            }
        });
        Files.createDirectories(out.resolve(entry).getParent());
        Files.write(out.resolve(entry), patched);
    }

    static byte[] withTargetConstants(byte[] host, byte[] mac, List<String> changed) {
        var cf = ClassFile.of();
        var linux = cf.parse(host);
        var darwin = cf.parse(mac);
        String name = linux.thisClass().asInternalName();
        if (!name.equals(darwin.thisClass().asInternalName())) {
            throw new IllegalArgumentException("Mismatched class for " + name);
        }
        return cf.transformClass(linux, (builder, element) -> {
            if (!(element instanceof MethodModel method) || method.code().isEmpty()) {
                builder.with(element);
                return;
            }
            var original = method.code().orElseThrow();
            var replacement = darwin.methods().stream()
                    .filter(m -> m.methodName().equalsString(method.methodName().stringValue())
                            && m.methodTypeSymbol().equals(method.methodTypeSymbol()))
                    .findFirst().flatMap(MethodModel::code).orElseThrow();
            if (integers(original).equals(integers(replacement))) {
                builder.with(method);
                return;
            }
            changed.add(name + "." + method.methodName().stringValue());
            builder.transformMethod(method, selectBody(replacement));
        });
    }

    private static MethodTransform selectBody(CodeModel replacement) {
        return (mb, part) -> {
            if (part instanceof CodeModel original) {
                mb.withCode(code -> {
                    var linuxBody = code.newLabel();
                    code.invokestatic(ClassDesc.of("jdk.internal.util.OperatingSystem"), "isMacOS",
                            MethodTypeDesc.ofDescriptor("()Z")).ifeq(linuxBody);
                    replacement.forEach(code);
                    code.labelBinding(linuxBody);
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

    // The Linux JDK inlines its concrete provider into three method descriptors.
    // Use the common Unix superclass so the image can return a Mac provider.
    private static void generalizeProvider(Path out) throws IOException {
        var cf = ClassFile.of();
        var provider = ClassDesc.of("sun.nio.fs.UnixFileSystemProvider");
        for (String name : new String[]{"java/nio/file/FileSystems$DefaultFileSystemHolder",
                "sun/nio/ch/UnixDomainSockets", "sun/nio/fs/DefaultFileTypeDetector"}) {
            String entry = name + ".class";
            var model = cf.parse(Object.class.getResourceAsStream("/" + entry).readAllBytes());
            var bytes = cf.transformClass(model, ClassTransform.transformingMethodBodies((code, e) -> {
                if (e instanceof InvokeInstruction call && call.owner().asInternalName().equals("sun/nio/fs/DefaultFileSystemProvider")
                        && call.name().equalsString("instance")) {
                    code.invokestatic(call.owner().asSymbol(), "instance", MethodTypeDesc.of(provider));
                } else if (e instanceof InvokeInstruction call && call.owner().asInternalName().equals("sun/nio/fs/LinuxFileSystemProvider")
                        && call.name().equalsString("getFileTypeDetector")) {
                    code.invokevirtual(provider, "getFileTypeDetector", call.typeSymbol());
                } else {
                    code.with(e);
                }
            }));
            Files.createDirectories(out.resolve(entry).getParent());
            Files.write(out.resolve(entry), bytes);
        }
    }

    private static void replace(Path out, String jar, String type, String method, ClassDesc result,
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
