package dev.goldberry.compiler.wala;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarFile;

import com.ibm.wala.classLoader.BinaryDirectoryTreeModule;
import com.ibm.wala.classLoader.ClassFileModule;
import com.ibm.wala.classLoader.JarFileModule;
import com.ibm.wala.classLoader.Module;
import com.ibm.wala.ipa.callgraph.AnalysisScope;
import com.ibm.wala.ipa.cha.ClassHierarchyException;
import com.ibm.wala.ipa.cha.ClassHierarchyFactory;
import com.ibm.wala.shrike.shrikeCT.InvalidClassFileException;
import com.ibm.wala.types.MethodReference;
import com.ibm.wala.util.CancelException;

import dev.goldberry.compiler.llvm.WalaLlvm;
import dev.goldberry.compiler.wala.input.ProtectedFields;

/// Compiles a trusted static `(II)I` entry from its original classes using WALA and LLVM.
public final class WalaMain {
    private WalaMain() {}

    /// Compiles one application entry to a native object.
    ///
    /// @param args target, qualified `Owner.method(II)I`, input, a fresh output directory and optional `--runtime-lookup`
    /// @throws IOException if the input cannot be read or the output cannot be written
    public static void main(String[] args) throws IOException {
        boolean runtimeLookup = args.length == 5 && args[4].equals("--runtime-lookup");
        if (args.length != 4 && !runtimeLookup)
            throw new IllegalArgumentException("Expected TARGET OWNER.METHOD(II)I INPUT NEW_DIRECTORY [--runtime-lookup]");
        var input = Path.of(args[2]);
        try (var jar = Files.isRegularFile(input) && args[2].endsWith(".jar") ? new JarFile(input.toFile()) : null) {
            var program = graph(input, jar, args[1]);
            var library = System.getenv("LLVM_LIBRARY");
            if (library == null || library.isBlank()) throw new IllegalArgumentException("Set LLVM_LIBRARY to LLVM 21");
            WalaLlvm.emit(program, Path.of(library), args[0], Path.of(args[3]), runtimeLookup);
        }
    }

    static Program graph(Path input, JarFile jar, String entry) throws IOException {
        int split = entry.lastIndexOf('.');
        int descriptor = entry.indexOf('(');
        if (split <= 0 || descriptor <= split + 1 || !entry.substring(descriptor).equals("(II)I"))
            throw new IllegalArgumentException("Expected OWNER.METHOD(II)I, got " + entry);
        var scope = AnalysisScope.createJavaAnalysisScope();
        scope.addJDKModuleToScope("java.base");
        var loader = scope.getApplicationLoader();
        try {
            Module module = jar != null ? new JarFileModule(jar) : Files.isDirectory(input)
                    ? new BinaryDirectoryTreeModule(input.toFile()) : new ClassFileModule(input.toFile(), null);
            scope.addToScope(loader, ProtectedFields.analyze(module));
            var hierarchy = ClassHierarchyFactory.make(scope);
            var owner = "L" + entry.substring(0, split).replace('.', '/');
            var reference = MethodReference.findOrCreate(loader, owner, entry.substring(split + 1, descriptor), "(II)I");
            var method = hierarchy.resolveMethod(reference);
            if (method == null || !method.isStatic() || !scope.isApplicationLoader(method.getDeclaringClass().getClassLoader()))
                throw new IllegalArgumentException("Missing static application entry " + entry);
            return new ProgramGraph(hierarchy).discover(method);
        } catch (InvalidClassFileException | ClassHierarchyException | CancelException ex) {
            throw new IllegalArgumentException("Cannot build WALA graph for " + entry, ex);
        }
    }
}
