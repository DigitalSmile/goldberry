package dev.goldberry.prototype;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Set;
import java.util.zip.ZipFile;

/// Selects the target Linux ABI and file flag encodings while the builder keeps its own.
final class LinuxBuilder {
    private static final Set<String> METHODS = Set.of(
            "sun/nio/fs/UnixChannelFactory.open",
            "sun/nio/fs/UnixFileAttributeViews$Posix.setMode",
            "sun/nio/fs/UnixPath.openForAttributeAccess",
            "sun/nio/fs/UnixSecureDirectoryStream.newDirectoryStream",
            "sun/nio/fs/UnixSecureDirectoryStream$BasicFileAttributeViewImpl.open");

    public static void main(String[] args) throws IOException {
        if (args.length != 3) throw new IllegalArgumentException("Expected patch directory, java.base.jmod and target");
        boolean arm = switch (args[2]) {
            case "linux-aarch64" -> true;
            case "linux-x64" -> false;
            default -> throw new IllegalArgumentException("Unsupported Linux target " + args[2]);
        };
        var out = Path.of(args[0]);
        checkPlatform(Object.class.getResourceAsStream("/module-info.class"), arm ? "linux-amd64" : "linux-aarch64");
        var changed = new ArrayList<String>();
        try (var jmod = new ZipFile(args[1])) {
            var descriptor = jmod.getEntry("classes/module-info.class");
            if (descriptor == null) throw new IOException("Missing java.base module descriptor");
            checkPlatform(jmod.getInputStream(descriptor), arm ? "linux-aarch64" : "linux-amd64");
            for (var method : METHODS) {
                var entry = method.substring(0, method.indexOf('.')) + ".class";
                var target = jmod.getEntry("classes/" + entry);
                try (var host = Object.class.getResourceAsStream("/" + entry)) {
                    if (host == null || target == null) throw new IOException("Missing Unix class " + entry);
                    var bytes = UnixBuilder.withTargetConstants(host.readAllBytes(),
                            jmod.getInputStream(target).readAllBytes(), changed,
                            ClassDesc.of("jdk.internal.util.Architecture"), arm ? "isAARCH64" : "isX64");
                    var file = out.resolve("java.base").resolve(entry);
                    Files.createDirectories(file.getParent());
                    Files.write(file, bytes);
                }
            }
        }
        if (changed.size() != METHODS.size() || !METHODS.equals(Set.copyOf(changed))) {
            throw new IOException("Unexpected Linux file flag substitutions " + changed);
        }
        UnixBuilder.foreignAbi(out.resolve("foreign"), arm ? "LinuxAArch64" : "SysV");
    }

    // Read the actual java.base platforms even if a build overrides os.arch.
    private static void checkPlatform(InputStream descriptor, String expected) throws IOException {
        try (descriptor) {
            var module = ClassFile.of().parse(descriptor.readAllBytes());
            var target = module.findAttribute(Attributes.moduleTarget())
                    .orElseThrow(() -> new IOException("Missing java.base platform")).targetPlatform();
            if (!target.equalsString(expected)) throw new IOException("Expected " + expected + " java.base, got " + target);
        }
    }
}
