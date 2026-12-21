package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodModel;
import java.lang.constant.ClassDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipFile;

/// Builds private ELF and Linux runtime patches for a macOS ARM64 Native Image host.
/// The target modules are data only. HotSpot must retain Darwin's file and poller behavior.
final class MacLinuxBuilder {
    private static final ClassFile CF = ClassFile.of();
    private static final ClassDesc OS = ClassDesc.of("jdk.internal.util.OperatingSystem");
    private static final String POLLERS = "sun/nio/ch/DefaultPollerProvider";

    public static void main(String[] args) throws IOException {
        if (args.length != 3) {
            throw new IllegalArgumentException("Expected patch directory, Linux jmods directory and target");
        }
        var out = Path.of(args[0]);
        var jmods = Path.of(args[1]);
        boolean arm = switch (args[2]) {
            case "linux-aarch64" -> true;
            case "linux-x64" -> false;
            default -> throw new IllegalArgumentException("Unsupported Linux target " + args[2]);
        };
        var platform = arm ? "linux-aarch64" : "linux-amd64";
        checkModule(host("module-info"), "java.base", "macos-aarch64");
        patchModule(out, jmods, platform, "java.base", "sun/nio/fs/Linux", "sun/nio/ch/EPoll", "sun/nio/ch/EventFD",
                "sun/nio/ch/LinuxAsynchronous", "jdk/internal/platform/Cgroup", "jdk/internal/platform/cgroup");
        patchModule(out, jmods, platform, "jdk.net", "jdk/net/LinuxSocketOptions");
        // The Darwin SCTP stubs lack the native methods registered by the Linux JNI feature.
        patchModule(out, jmods, platform, "jdk.sctp", "sun/nio/ch/sctp/");
        UnixBuilder.objectFormat(out.resolve("objectfile"), "ELF");
        UnixBuilder.foreignAbi(out.resolve("foreign"), arm ? "LinuxAArch64" : "SysV");
    }

    private static void checkModule(byte[] descriptor, String name, String platform) throws IOException {
        var model = CF.parse(descriptor);
        var module = model.findAttribute(Attributes.module());
        var target = model.findAttribute(Attributes.moduleTarget());
        if (module.filter(m -> m.moduleName().name().equalsString(name)).isEmpty()
                || target.filter(t -> t.targetPlatform().equalsString(platform)).isEmpty()) {
            throw new IOException("Expected " + platform + " " + name);
        }
    }

    private static void patchModule(Path out, Path jmods, String platform, String module, String... prefixes)
            throws IOException {
        var dest = out.resolve(module);
        try (var linux = new ZipFile(jmods.resolve(module + ".jmod").toFile());
             var mac = new ZipFile(Path.of(System.getProperty("java.home"), "jmods", module + ".jmod").toFile())) {
            checkModule(read(linux, "module-info"), module, platform);
            for (var entry : linux.stream().toList()) {
                var path = entry.getName();
                if (!path.startsWith("classes/") || !path.endsWith(".class")) continue;
                var name = path.substring("classes/".length(), path.length() - ".class".length());
                if (Arrays.stream(prefixes).noneMatch(name::startsWith)) continue;
                if (!module.equals("jdk.sctp") && mac.getEntry(path) != null) continue;
                write(dest, name, read(linux, name));
            }
            if (module.equals("java.base")) {
                constants(dest, linux);
                pollerDefaults(dest, linux);
                UnixBuilder.generalizeProvider(dest, "sun/nio/fs/MacOSXFileSystemProvider");
                var metrics = "jdk/internal/platform/SystemMetrics";
                var target = method(CF.parse(read(linux, metrics)), "instance");
                write(dest, metrics, CF.transformClass(CF.parse(host(metrics)), ClassTransform.transformingMethods(
                        m -> m.methodName().equalsString("instance"),
                        UnixBuilder.selectBody(target.code().orElseThrow(), OS, "isLinux"))));
            }
        }
    }

    // javac folds the platform's file flags and socket options into their callers.
    private static void constants(Path dest, ZipFile linux) throws IOException {
        var changed = new ArrayList<String>();
        for (var entry : linux.stream().toList()) {
            var path = entry.getName();
            if (!path.endsWith(".class") || !(path.startsWith("classes/sun/nio/fs/Unix")
                    || path.equals("classes/sun/nio/ch/SocketOptionRegistry$LazyInitialization.class"))) continue;
            var name = path.substring("classes/".length(), path.length() - ".class".length());
            var mac = host(name);
            var target = read(linux, name);
            if (Arrays.equals(mac, target)) continue;
            int previous = changed.size();
            var bytes = UnixBuilder.withTargetConstants(mac, target, changed, OS, "isLinux");
            if (changed.size() != previous) write(dest, name, bytes);
        }
        if (!changed.contains("sun/nio/fs/UnixChannelFactory.open")) throw new IOException("Missing Linux file flags");
    }

    // The Mac inherits these methods. Give each added override its original superclass body
    // as the host branch, and Linux's processor-count and continuation policy in the image.
    private static void pollerDefaults(Path dest, ZipFile linux) throws IOException {
        var parent = CF.parse(host("sun/nio/ch/PollerProvider"));
        var target = CF.parse(read(linux, POLLERS));
        write(dest, POLLERS, CF.transformClass(CF.parse(host(POLLERS)), ClassTransform.endHandler(builder -> {
            for (var name : List.of("defaultPollerMode", "defaultReadPollers")) {
                var inherited = method(parent, name);
                var override = method(target, name);
                if (!inherited.methodTypeSymbol().equals(override.methodTypeSymbol())) {
                    throw new IllegalStateException("Unexpected Linux poller signature " + name);
                }
                builder.transformMethod(inherited,
                        UnixBuilder.selectBody(override.code().orElseThrow(), OS, "isLinux"));
            }
        })));
    }

    private static MethodModel method(ClassModel owner, String name) {
        return owner.methods().stream().filter(m -> m.methodName().equalsString(name)).findFirst().orElseThrow();
    }

    private static byte[] host(String name) throws IOException {
        try (var input = Object.class.getResourceAsStream("/" + name + ".class")) {
            if (input == null) throw new IOException("Missing host class " + name);
            return input.readAllBytes();
        }
    }

    private static byte[] read(ZipFile jmod, String name) throws IOException {
        var entry = jmod.getEntry("classes/" + name + ".class");
        if (entry == null) throw new IOException("Missing target class " + name);
        try (var input = jmod.getInputStream(entry)) {
            return input.readAllBytes();
        }
    }

    private static void write(Path root, String name, byte[] bytes) throws IOException {
        if (!name.matches("[a-zA-Z0-9_$/]+")) throw new IOException("Invalid class name " + name);
        var file = root.resolve(name + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes, StandardOpenOption.CREATE_NEW);
    }
}
