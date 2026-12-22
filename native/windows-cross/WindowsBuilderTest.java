package dev.goldberry.prototype;

import java.io.File;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.Instruction;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.foreign.Linker;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.Security;
import java.util.List;

/// Check Windows metadata and Unix host operations without loading a Windows DLL.
final class WindowsBuilderTest {
    public static void main(String[] args) throws ReflectiveOperationException, IOException, NoSuchAlgorithmException {
        if (args.length != 1) throw new IllegalArgumentException("Expected the object writer patch directory");
        var objectfile = Path.of(args[0]);
        checkCoffMachine(objectfile);
        checkForeignAbi(objectfile.resolveSibling("foreign"));
        for (var name : new String[]{"java.io.WinNTFileSystem", "sun.nio.fs.WindowsFileSystemProvider",
                "sun.nio.ch.WEPollSelectorProvider", "sun.nio.ch.WindowsAsynchronousChannelProvider",
                "java.util.prefs.WindowsPreferencesFactory", "jdk.net.WindowsSocketOptions"}) {
            Class.forName(name, false, ClassLoader.getPlatformClassLoader());
        }
        var mac = System.getProperty("os.name").equals("Mac OS X");
        var fileSystem = mac ? "MacOSXFileSystemProvider" : "LinuxFileSystemProvider";
        var linker = mac ? "MacOsAArch64Linker" : switch (System.getProperty("os.arch")) {
            case "amd64" -> "SysVx64Linker";
            case "aarch64" -> "LinuxAArch64Linker";
            default -> throw new AssertionError("Unexpected Linux CPU");
        };
        if (File.separatorChar != '/' || File.pathSeparatorChar != ':' || System.getenv("PATH") == null
                || !FileSystems.getDefault().provider().getClass().getSimpleName().equals(fileSystem)
                || !Linker.nativeLinker().getClass().getSimpleName().equals(linker)) {
            throw new AssertionError("Wrong builder platform");
        }
        var predicate = mac ? "isMacOS" : "isLinux";
        checkAllocation("sun/nio/fs/DefaultFileSystemProvider", predicate, "sun/nio/fs/WindowsFileSystemProvider");
        checkAllocation("sun/nio/ch/FileChannelImpl", predicate, "sun/nio/ch/FileDispatcherImpl");
        checkAllocation("sun/security/provider/SeedGenerator", predicate, "sun/security/provider/NativeSeedGenerator");
        if (mac) {
            checkMacPolicy("java/net/DefaultInterface", "getDefault");
            checkMacPolicy("jdk/internal/loader/ClassLoaderHelper", "mapAlternativeName");
        }
        var provider = Security.getProvider("SunMSCAPI");
        if (provider == null || provider.getService("SecureRandom", "Windows-PRNG") == null
                || !"jdk.crypto.mscapi".equals(provider.getClass().getModule().getName())
                || !"SunMSCAPI".equals(Security.getProperty("security.provider.12"))
                || !"SunPKCS11".equals(Security.getProperty("security.provider.13"))) {
            throw new AssertionError("Missing Windows provider metadata");
        }
        var random = SecureRandom.getInstanceStrong();
        if (random.getProvider() == provider) throw new AssertionError("Selected the Windows RNG on the host");
        Linker.Option.captureCallState("GetLastError", "WSAGetLastError", "errno");
        var path = Files.createTempFile("host file ", ".txt");
        try {
            var contents = Long.toString(random.nextLong());
            Files.writeString(path, contents);
            if (!Files.readString(path).equals(contents)) throw new AssertionError("Host file I/O failed");
        } finally {
            Files.delete(path);
        }
    }

    // The running JVM still uses the host linker. Check the target calling convention separately.
    private static void checkForeignAbi(Path patch) throws IOException {
        var owner = "com/oracle/svm/core/foreign/";
        var create = ClassFile.of().parse(patch.resolve(owner + "AbiUtils.class")).methods().stream()
                .filter(m -> m.methodName().equalsString("create") && m.methodType().equalsString("()L" + owner + "AbiUtils;"))
                .findFirst().orElseThrow().code().orElseThrow();
        if (create.elementStream().filter(Instruction.class::isInstance).findFirst().orElseThrow()
                instanceof NewObjectInstruction abi && abi.className().asInternalName().equals(owner + "ABIs$Win64")) {
            return;
        }
        throw new AssertionError("Expected Win64 foreign calling convention");
    }

    // Graal chooses the relocation writer independently of the code generator's target.
    private static void checkCoffMachine(Path patch) throws IOException {
        var owner = "com/oracle/objectfile/pecoff/PECoffMachine";
        var method = ClassFile.of().parse(patch.resolve(owner + ".class")).methods().stream()
                .filter(m -> m.methodName().equalsString("getSystemNativeValue")).findFirst().orElseThrow();
        var ops = method.code().orElseThrow().elementStream().filter(Instruction.class::isInstance)
                .map(Instruction.class::cast).toList();
        if (ops.size() != 2 || !(ops.getFirst() instanceof FieldInstruction value)
                || value.opcode() != Opcode.GETSTATIC || !value.owner().asInternalName().equals(owner)
                || !value.name().equalsString("X86_64") || ops.getLast().opcode() != Opcode.ARETURN) {
            throw new AssertionError("Expected the x86-64 COFF writer on every host");
        }
    }

    private static void checkAllocation(String owner, String predicate, String windowsType) throws IOException {
        if (windowsBranch(owner, "<clinit>", predicate).stream().noneMatch(i -> i instanceof InvokeInstruction call
                && call.name().equalsString("<init>") && call.owner().asInternalName().equals(windowsType))) {
            throw new AssertionError("Missing Windows constructor in " + owner);
        }
    }

    // Windows neither caches an interface at startup nor looks up alternate Darwin library names.
    private static void checkMacPolicy(String owner, String method) throws IOException {
        var init = windowsBranch(owner, "<clinit>", "isMacOS");
        var getter = windowsBranch(owner, method, "isMacOS");
        if (init.size() != 1 || init.getFirst().opcode() != Opcode.RETURN
                || getter.size() != 2 || getter.getFirst().opcode() != Opcode.ACONST_NULL
                || getter.getLast().opcode() != Opcode.ARETURN) {
            throw new AssertionError("Darwin policy in Windows method " + owner + "." + method);
        }
    }

    // Verify the branch HotSpot never takes by inspecting its bytecode.
    private static List<Instruction> windowsBranch(String owner, String method, String predicate) throws IOException {
        try (var input = Object.class.getResourceAsStream("/" + owner + ".class")) {
            var body = ClassFile.of().parse(input.readAllBytes()).methods().stream()
                    .filter(m -> m.methodName().equalsString(method)).findFirst().orElseThrow().code().orElseThrow();
            var ops = body.elementStream().filter(Instruction.class::isInstance).limit(2).toList();
            if (!(ops.getFirst() instanceof InvokeInstruction call && call.name().equalsString(predicate)
                    && call.owner().asInternalName().equals("jdk/internal/util/OperatingSystem")
                    && ops.getLast() instanceof BranchInstruction branch && branch.opcode() == Opcode.IFEQ)) {
                throw new AssertionError("Missing host dispatch in " + owner + "." + method);
            }
            return body.elementStream().dropWhile(e -> !(e instanceof LabelTarget label && label.label() == branch.target()))
                    .filter(Instruction.class::isInstance).map(Instruction.class::cast).toList();
        }
    }
}
