package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipFile;

/// Run on Apple Silicon with an empty patch directory, the pinned Linux JMODs and the target ID.
/// Examine the generated classes as data, without loading Linux native code into the host.
final class MacLinuxBuilderTest {
    public static void main(String[] args) throws IOException {
        var out = Path.of(args[0]);
        var jmods = Path.of(args[1]);
        boolean arm = args[2].equals("linux-aarch64");
        reject(args[0], Path.of(System.getProperty("java.home"), "jmods").toString(), args[2]);
        reject(args[0], args[1], arm ? "linux-x64" : "linux-aarch64");
        MacLinuxBuilder.main(args);
        var base = out.resolve("java.base");
        var format = body(out, "objectfile/com/oracle/objectfile/ObjectFile", "getNativeFormat");
        if (format.elementStream().noneMatch(e -> e instanceof FieldInstruction field
                && field.name().equalsString("ELF"))) {
            throw new AssertionError("Expected ELF writer");
        }
        requireCall(body(out, "foreign/com/oracle/svm/core/foreign/AbiUtils", "create"),
                "com/oracle/svm/core/foreign/ABIs$" + (arm ? "LinuxAArch64" : "SysV"), "<init>");

        // Linux's truncate, append, no-follow and direct flags precede Darwin's original flags.
        var open = dispatched(base, "sun/nio/fs/UnixChannelFactory", "open");
        var flags = open.elementStream().filter(ConstantInstruction.class::isInstance)
                .map(e -> ((ConstantInstruction) e).constantValue())
                .filter(v -> v instanceof Integer n && List.of(512, 1024, 32768, 65536, 131072, 16384, 8, 256).contains(n))
                .toList();
        var expected = List.of(512, 1024, arm ? 32768 : 131072, arm ? 65536 : 16384, 1024, 8, 512, 256);
        if (!flags.equals(expected)) throw new AssertionError(flags);
        dispatched(base, "sun/nio/ch/SocketOptionRegistry$LazyInitialization", "options");
        var pollers = "sun/nio/ch/DefaultPollerProvider";
        requireCall(dispatched(base, pollers, "defaultPollerMode"),
                "jdk/internal/vm/ContinuationSupport", "isSupported");
        requireCall(dispatched(base, pollers, "defaultReadPollers"), "java/lang/Runtime", "availableProcessors");
        requireCall(body(base, pollers, "readPoller"), "sun/nio/ch/KQueuePoller", "<init>");
        requireCall(dispatched(base, "jdk/internal/platform/SystemMetrics", "instance"),
                "jdk/internal/platform/CgroupMetrics", "getInstance");

        for (var caller : List.of("java/nio/file/FileSystems$DefaultFileSystemHolder", "sun/nio/ch/UnixDomainSockets",
                "sun/nio/fs/DefaultFileTypeDetector")) {
            var type = ClassFile.of().parse(base.resolve(caller + ".class"));
            if (type.methods().stream().flatMap(m -> m.code().stream()).flatMap(CodeModel::elementStream)
                    .noneMatch(e -> e instanceof InvokeInstruction call && call.name().equalsString("instance")
                            && call.type().equalsString("()Lsun/nio/fs/UnixFileSystemProvider;"))) {
                throw new AssertionError("Missing common Unix provider in " + caller);
            }
        }
        requireCall(body(base, "sun/nio/fs/DefaultFileTypeDetector", "create"),
                "sun/nio/fs/UnixFileSystemProvider", "getFileTypeDetector");

        for (var entry : List.of("java.base/sun/nio/fs/LinuxFileSystemProvider", "java.base/sun/nio/ch/EPollPoller",
                "java.base/sun/nio/ch/EventFD", "java.base/sun/nio/ch/LinuxAsynchronousChannelProvider",
                "jdk.net/jdk/net/LinuxSocketOptions", "jdk.sctp/sun/nio/ch/sctp/SctpChannelImpl")) {
            var module = entry.substring(0, entry.indexOf('/'));
            var path = "classes" + entry.substring(module.length()) + ".class";
            try (var file = new ZipFile(jmods.resolve(module + ".jmod").toFile());
                 var input = file.getInputStream(file.getEntry(path))) {
                if (!Arrays.equals(input.readAllBytes(), Files.readAllBytes(out.resolve(entry + ".class")))) {
                    throw new AssertionError("Wrong target class " + entry);
                }
            }
        }
        for (var name : List.of("module-info", "sun/nio/fs/UnixConstants", "sun/nio/cs/Big5",
                "jdk/internal/util/OperatingSystem", "sun/nio/fs/DefaultFileSystemProvider")) {
            if (Files.exists(base.resolve(name + ".class"))) throw new AssertionError("Unexpected host patch " + name);
        }
    }

    private static void reject(String out, String jmods, String target) throws IOException {
        try {
            MacLinuxBuilder.main(new String[]{out, jmods, target});
            throw new AssertionError("Accepted mismatched JMODs for " + target);
        } catch (IOException failure) {
            var platform = target.equals("linux-aarch64") ? "linux-aarch64" : "linux-amd64";
            if (!failure.getMessage().equals("Expected " + platform + " java.base")) throw failure;
        }
    }

    private static CodeModel body(Path root, String name, String method) throws IOException {
        return ClassFile.of().parse(root.resolve(name + ".class")).methods().stream()
                .filter(m -> m.methodName().equalsString(method)).findFirst().orElseThrow().code().orElseThrow();
    }

    private static CodeModel dispatched(Path root, String name, String method) throws IOException {
        var body = body(root, name, method);
        var ops = body.elementStream().filter(Instruction.class::isInstance).limit(2).toList();
        if (!(ops.getFirst() instanceof InvokeInstruction call
                && call.owner().asInternalName().equals("jdk/internal/util/OperatingSystem")
                && call.name().equalsString("isLinux") && ops.getLast() instanceof BranchInstruction jump
                && jump.opcode() == Opcode.IFEQ)) {
            throw new AssertionError("Missing Linux dispatch " + name + "." + method);
        }
        return body;
    }

    private static void requireCall(CodeModel body, String owner, String name) {
        if (body.elementStream().noneMatch(e -> e instanceof InvokeInstruction call
                && call.owner().asInternalName().equals(owner) && call.name().equalsString(name))) {
            throw new AssertionError("Missing call " + owner + "." + name);
        }
    }
}
