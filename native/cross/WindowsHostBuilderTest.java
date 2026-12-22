package dev.goldberry.prototype;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.Instruction;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.foreign.Linker;
import java.nio.channels.Selector;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.security.Security;
import java.util.List;
import java.util.Properties;
import java.util.zip.ZipFile;

/// Checks the target branches without executing foreign code, then exercises the
/// Windows side of the same methods on a patched host VM with verification enabled.
final class WindowsHostBuilderTest {
    public static void main(String[] args) throws Exception {
        if (args.length == 5 && args[0].equals("--inspect")) {
            inspect(Path.of(args[1]), Path.of(args[2]), args[3], Path.of(args[4]));
            return;
        }
        if (args.length != 2) throw new IllegalArgumentException("Expected patch directory and target");
        var patch = Path.of(args[0]);
        var target = args[1];
        audit(patch, target);
        checkProviders(patch.resolve("providers.properties"));
        var mac = target.equals("macos-aarch64");
        for (var name : List.of("java.io.UnixFileSystem", "sun.nio.fs.UnixFileSystemProvider",
                "sun.nio.ch.UnixFileDispatcherImpl", "java.util.prefs.FileSystemPreferencesFactory",
                mac ? "jdk.net.MacOSXSocketOptions" : "jdk.net.LinuxSocketOptions",
                mac ? "sun.nio.ch.KQueuePoller" : "sun.nio.ch.EPollPoller")) {
            Class.forName(name, false, ClassLoader.getPlatformClassLoader());
        }
        if (File.separatorChar != '\\' || File.pathSeparatorChar != ';' || System.getenv("PATH") == null
                || !FileSystems.getDefault().provider().getClass().getSimpleName().equals("WindowsFileSystemProvider")
                || !Linker.nativeLinker().getClass().getSimpleName().equals("Windowsx64Linker")) {
            throw new AssertionError("Expected a Windows x64 builder JVM");
        }
        Linker.Option.captureCallState("errno");
        if (Linker.Option.captureStateLayout().byteSize() != 4) throw new AssertionError("Expected errno alone");
        try (var selector = Selector.open()) {
            if (!selector.provider().getClass().getSimpleName().equals("WEPollSelectorProvider")) {
                throw new AssertionError("Windows selector was replaced in the builder");
            }
            selector.wakeup().selectNow();
        }
        var file = Files.createTempFile("Win host ", ".txt");
        try {
            var contents = Long.toString(SecureRandom.getInstanceStrong().nextLong());
            Files.writeString(file, contents);
            Files.writeString(file, "!", StandardOpenOption.APPEND);
            if (!Files.readString(file).equals(contents + "!")) throw new AssertionError("Windows file I/O failed");
        } finally {
            Files.delete(file);
        }
    }

    // The JVM can continue after an unreadable java.security.properties file.
    // Check the effective list using the same process options as Native Image.
    static void checkProviders(Path overlay) throws IOException {
        var expected = new Properties();
        try (var stream = Files.newInputStream(overlay)) {
            expected.load(stream);
        }
        for (var key : expected.stringPropertyNames()) {
            if (!expected.getProperty(key).equals(Security.getProperty(key))) {
                throw new AssertionError("Builder ignored target property " + key);
            }
        }
        if (Security.getProvider("SunMSCAPI") != null || Security.getProvider("SUN") == null) {
            throw new AssertionError("Expected Unix security providers during image analysis");
        }
    }

    // A CE installation on any host can check both sets of JMODs as data.
    // Production generation also checks the executing VM's own descriptor.
    private static void inspect(Path windows, Path unix, String target, Path output) throws IOException {
        var builder = WindowsHostBuilder.forTarget(target);
        var patch = Files.createDirectory(output);
        try {
            builder.patch(patch, unix, windows);
            throw new AssertionError("Accepted a non-Windows host");
        } catch (IOException mismatch) {
            if (!mismatch.getMessage().contains("Expected windows-amd64 java.base")) throw mismatch;
        }
        try {
            builder.patch(patch, windows, windows);
            throw new AssertionError("Accepted Windows in place of " + target);
        } catch (IOException mismatch) {
            if (!mismatch.getMessage().contains("Expected " + builder.platform() + " java.base")) throw mismatch;
        }
        builder.patch(patch, windows, unix);
        audit(patch, target);
        var base = patch.resolve("java.base");
        try (var original = new ZipFile(windows.resolve("java.base.jmod").toFile());
             var files = Files.walk(base)) {
            var patched = ClassHierarchyResolver.ofResourceParsing(type -> {
                var desc = type.descriptorString();
                var file = base.resolve(desc.substring(1, desc.length() - 1) + ".class");
                try {
                    return Files.isRegularFile(file) ? Files.newInputStream(file) : null;
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            });
            var cf = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                    patched.orElse(WindowsHostBuilder.hierarchy(original)).cached()));
            var classes = files.filter(Files::isRegularFile).toList();
            for (var file : classes) {
                var errors = cf.verify(file);
                if (!errors.isEmpty()) throw new AssertionError(file.toString(), errors.getFirst());
            }
            System.out.println("Verified " + classes.size() + " java.base classes for Windows x64 to " + target);
        }
    }

    static void audit(Path patch, String target) throws IOException {
        var unix = WindowsHostBuilder.forTarget(target);
        var base = patch.resolve("java.base");
        var mac = target.equals("macos-aarch64");
        checkValue(patch.resolve("objectfile/com/oracle/objectfile/ObjectFile.class"), "getNativeFormat",
                mac ? "MACH_O" : "ELF");
        if (!mac) {
            checkValue(patch.resolve("objectfile/com/oracle/objectfile/elf/ELFMachine.class"), "getSystemNativeValue",
                    target.equals("linux-x64") ? "X86_64" : "AArch64");
        }
        var abi = code(patch.resolve("foreign/com/oracle/svm/core/foreign/AbiUtils.class"), "create", false);
        if (!(abi.getFirst() instanceof NewObjectInstruction allocation)
                || !allocation.className().asInternalName().equals("com/oracle/svm/core/foreign/ABIs$" + unix.abi())) {
            throw new AssertionError("Incorrect calling convention for " + target);
        }
        var foreign = patch.resolve("foreign/com/oracle/svm/core/foreign/ForeignFunctionsRuntime.class");
        if (code(foreign, "isWindows", false).getFirst().opcode() != Opcode.ICONST_0) {
            throw new AssertionError("Windows foreign call state");
        }
        var poller = mac ? "KQueue" : "EPoll";
        checkNew(base, "sun/nio/fs/DefaultFileSystemProvider", "<clinit>",
                "sun/nio/fs/" + (mac ? "MacOSX" : "Linux") + "FileSystemProvider");
        checkNew(base, "java/io/DefaultFileSystem", "getFileSystem", "java/io/UnixFileSystem");
        checkNew(base, "sun/net/NetHooks", "<clinit>", "sun/net/sdp/SdpProvider");
        checkNew(base, "sun/nio/ch/DefaultSelectorProvider", "<clinit>", "sun/nio/ch/" + poller + "SelectorProvider");
        checkNew(base, "sun/nio/ch/DefaultPollerProvider", "readPoller", "sun/nio/ch/" + poller + "Poller");
        checkNew(base, "sun/nio/ch/DefaultPollerProvider", "writePoller", "sun/nio/ch/" + poller + "Poller");
        var options = code(base.resolve("sun/nio/ch/SocketOptionRegistry$LazyInitialization.class"), "options", true);
        var reusePort = options.stream().dropWhile(op -> !(op instanceof FieldInstruction field
                        && field.name().equalsString("SO_REUSEPORT")))
                .filter(ConstantInstruction.class::isInstance).map(op -> ((ConstantInstruction) op).constantValue())
                .limit(2).toList();
        if (!reusePort.equals(mac ? List.of(65535, 512) : List.of(1, 15))) {
            throw new AssertionError("Wrong socket options for " + target + " " + reusePort);
        }
        var read = code(base.resolve("sun/nio/ch/FileDispatcherImpl.class"), "read", true);
        if (read.stream().noneMatch(i -> i instanceof InvokeInstruction call && call.opcode() == Opcode.INVOKESPECIAL
                && call.owner().asInternalName().equals("sun/nio/ch/UnixFileDispatcherImpl") && call.name().equalsString("read"))) {
            throw new AssertionError("Windows file dispatcher leaked into the Unix image");
        }
        var flags = code(base.resolve("sun/nio/fs/UnixChannelFactory.class"), "open", false).stream()
                .filter(ConstantInstruction.class::isInstance).map(i -> ((ConstantInstruction) i).constantValue())
                .filter(Integer.class::isInstance).toList();
        var truncate = flags.indexOf(mac ? 1024 : 512);
        if (truncate < 0 || truncate + 1 >= flags.size() || !flags.get(truncate + 1).equals(mac ? 8 : 1024)
                || !flags.containsAll(mac ? List.of(2560, 512) : List.of(192, 64))) {
            throw new AssertionError("Unexpected open flags for " + target + " " + flags);
        }
    }

    private static void checkValue(Path file, String name, String expected) throws IOException {
        var ops = code(file, name, false);
        if (ops.size() != 2 || !(ops.getFirst() instanceof FieldInstruction field) || field.opcode() != Opcode.GETSTATIC
                || !field.name().equalsString(expected) || ops.getLast().opcode() != Opcode.ARETURN) {
            throw new AssertionError("Expected " + expected + " in " + name);
        }
    }

    private static void checkNew(Path root, String owner, String method, String expected) throws IOException {
        if (code(root.resolve(owner + ".class"), method, true).stream().noneMatch(i -> i instanceof NewObjectInstruction n
                && n.className().asInternalName().equals(expected))) {
            throw new AssertionError("Missing " + expected + " in " + owner + "." + method);
        }
    }

    private static List<Instruction> code(Path file, String method, boolean targetBranch) throws IOException {
        var body = ClassFile.of().parse(file).methods().stream().filter(m -> m.methodName().equalsString(method))
                .findFirst().orElseThrow().code().orElseThrow();
        var elements = body.elementStream();
        if (targetBranch) {
            var start = body.elementStream().filter(Instruction.class::isInstance).limit(2).toList();
            if (!(start.getFirst() instanceof InvokeInstruction call && call.name().equalsString("isWindows")
                    && call.owner().asInternalName().equals("jdk/internal/util/OperatingSystem")
                    && start.getLast() instanceof BranchInstruction branch && branch.opcode() == Opcode.IFEQ)) {
                throw new AssertionError("Missing Windows dispatch in " + file + "." + method);
            }
            elements = elements.dropWhile(e -> !(e instanceof LabelTarget label && label.label() == branch.target()));
        }
        return elements.filter(Instruction.class::isInstance).map(Instruction.class::cast).toList();
    }
}
