package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

/// Checks the compiler factory in a real CE 25i6 builder without loading the Windows JDK.
final class WindowsLinuxCompilerTest {
    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected the Windows svm.jar path");
        var jar = Path.of(args[0]);
        var patched = WindowsLinuxCompiler.patch(jar);
        var model = ClassFile.of().parse(patched);
        var factory = model.methods().stream().filter(method -> method.methodName().equalsString("create"))
                .findFirst().orElseThrow().code().orElseThrow();
        var target = factory.elementStream().filter(element -> element instanceof FieldInstruction field
                && field.owner().asInternalName().equals("com/oracle/svm/core/OS") && field.name().equalsString("LINUX")).count();
        if (target != 1 || factory.elementStream().anyMatch(element -> element instanceof InvokeInstruction call
                && call.name().equalsString("getCurrent"))) {
            throw new AssertionError("Compiler selection still depends on the host OS");
        }
        var fixture = Files.createTempFile("changed-builder-", ".jar");
        try {
            var name = model.thisClass().asInternalName();
            var linux = name + "$LinuxCCompilerInvoker.class";
            try (var output = new JarOutputStream(Files.newOutputStream(fixture)); var input = new JarFile(jar.toFile())) {
                output.putNextEntry(new JarEntry(name + ".class"));
                output.write(patched);
                output.putNextEntry(new JarEntry(linux));
                input.getInputStream(input.getJarEntry(linux)).transferTo(output);
            }
            try {
                WindowsLinuxCompiler.patch(fixture);
                throw new AssertionError("Accepted a changed CE compiler factory");
            } catch (IOException expected) {
                if (!expected.getMessage().contains("Unexpected compiler selection")) throw expected;
            }
        } finally {
            Files.delete(fixture);
        }
    }
}
