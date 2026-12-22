package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.jar.JarFile;

/// Selects the GNU-style Clang driver in a private Windows Native Image builder.
/// HotSpot keeps its Windows paths and process implementation throughout the link.
final class WindowsLinuxCompiler {
    private static final String INVOKER = "com/oracle/svm/hosted/c/codegen/CCompilerInvoker";
    private static final ClassDesc OS = ClassDesc.of("com.oracle.svm.core.OS");

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected compiler patch directory");
        var jar = Path.of(System.getProperty("java.home"), "lib/svm/builder/svm.jar");
        var path = Path.of(args[0]).resolve(INVOKER + ".class");
        Files.createDirectories(path.getParent());
        Files.write(path, patch(jar), StandardOpenOption.CREATE_NEW);
    }

    // CE 25i6 chooses the compiler from the host OS before constructing the linker command.
    // A Windows invoker would query cl.exe with /EP and pass /Fe to the Linux Clang driver.
    static byte[] patch(Path jar) throws IOException {
        try (var file = new JarFile(jar.toFile())) {
            var entry = file.getJarEntry(INVOKER + ".class");
            if (entry == null || file.getJarEntry(INVOKER + "$LinuxCCompilerInvoker.class") == null) {
                throw new IOException("Missing Linux compiler invoker in " + jar);
            }
            var cf = ClassFile.of();
            var invoker = cf.parse(file.getInputStream(entry).readAllBytes());
            var create = invoker.methods().stream().filter(method -> method.methodName().equalsString("create")
                    && method.methodType().equalsString("(Ljava/nio/file/Path;)L" + INVOKER + ";"))
                    .findFirst().orElseThrow(() -> new IOException("Missing compiler factory in " + jar));
            var lookup = create.code().orElseThrow().elementStream().filter(InvokeInstruction.class::isInstance)
                    .map(InvokeInstruction.class::cast).filter(WindowsLinuxCompiler::hostLookup).count();
            if (lookup != 1) throw new IOException("Unexpected compiler selection in " + jar);
            return cf.transformClass(invoker, ClassTransform.transformingMethodBodies(create::equals, (code, element) -> {
                if (element instanceof InvokeInstruction call && hostLookup(call)) {
                    code.getstatic(OS, "LINUX", OS);
                } else {
                    code.with(element);
                }
            }));
        }
    }

    private static boolean hostLookup(InvokeInstruction call) {
        return call.opcode() == Opcode.INVOKESTATIC && call.owner().asSymbol().equals(OS)
                && call.name().equalsString("getCurrent") && call.typeSymbol().equals(MethodTypeDesc.of(OS));
    }
}
