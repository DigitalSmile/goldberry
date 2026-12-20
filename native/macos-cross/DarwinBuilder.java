package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/// Selects the Darwin writer and ABI in a private, object-only builder.
final class DarwinBuilder {
    private static final ClassDesc OS = ClassDesc.of("jdk.internal.util.OperatingSystem");

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args[0]);
        generalizeProvider(out.resolve("java.base"));
        if (args.length > 1) {
            selectTargetMethods(out.resolve("java.base"), Path.of(args[1]));
        }
        var format = ClassDesc.of("com.oracle.objectfile.ObjectFile$Format");
        UnixBuilder.replace(out.resolve("objectfile"), "objectfile", "com.oracle.objectfile.ObjectFile",
                "getNativeFormat", format, code -> code.getstatic(format, "MACH_O", format).areturn());
        UnixBuilder.foreignAbi(out.resolve("foreign"), "MacOsAArch64");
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
                builder.transformMethod(method, UnixBuilder.selectBody(replacement, OS, "isMacOS"));
            } else {
                builder.with(element);
            }
        });
        Files.createDirectories(out.resolve(entry).getParent());
        Files.write(out.resolve(entry), patched);
    }

    static byte[] withTargetConstants(byte[] host, byte[] mac, List<String> changed) {
        return UnixBuilder.withTargetConstants(host, mac, changed, OS, "isMacOS");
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
}
