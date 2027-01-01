package dev.goldberry.compiler.wala;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;

import com.ibm.wala.classLoader.BinaryDirectoryTreeModule;
import com.ibm.wala.ipa.callgraph.AnalysisScope;
import com.ibm.wala.ipa.callgraph.CallGraph;
import com.ibm.wala.ipa.callgraph.cha.CHACallGraph;
import com.ibm.wala.ipa.callgraph.impl.DefaultEntrypoint;
import com.ibm.wala.ipa.cha.ClassHierarchyException;
import com.ibm.wala.ipa.cha.ClassHierarchyFactory;
import com.ibm.wala.shrike.shrikeCT.InvalidClassFileException;
import com.ibm.wala.types.MethodReference;
import com.ibm.wala.util.CancelException;
import com.ibm.wala.util.graph.Acyclic;

import dev.goldberry.compiler.llvm.WalaLlvm;

/// Compiles a trusted static integer kernel from its original classes using WALA and LLVM.
public final class WalaMain {
    private WalaMain() {}

    /// Compiles one application entry to a native object.
    ///
    /// @param args target, qualified `Owner.method(II)I`, input and a fresh output directory
    /// @throws IOException if the input cannot be read or the output cannot be written
    public static void main(String[] args) throws IOException {
        if (args.length != 4)
            throw new IllegalArgumentException("Expected TARGET OWNER.METHOD(II)I INPUT NEW_DIRECTORY");
        var input = Path.of(args[2]);
        try (var jar = Files.isRegularFile(input) && args[2].endsWith(".jar") ? new JarFile(input.toFile()) : null) {
            var graph = graph(input, jar, args[1]);
            var library = System.getenv("LLVM_LIBRARY");
            if (library == null || library.isBlank()) throw new IllegalArgumentException("Set LLVM_LIBRARY to LLVM 21");
            WalaLlvm.emit(graph, Path.of(library), args[0], Path.of(args[3]));
        }
    }

    static CallGraph graph(Path input, JarFile jar, String entry) throws IOException {
        int split = entry.lastIndexOf('.');
        int descriptor = entry.indexOf('(');
        if (split <= 0 || descriptor <= split + 1 || !entry.substring(descriptor).equals("(II)I"))
            throw new IllegalArgumentException("Expected OWNER.METHOD(II)I, got " + entry);
        var scope = AnalysisScope.createJavaAnalysisScope();
        scope.addJDKModuleToScope("java.base");
        var loader = scope.getApplicationLoader();
        try {
            if (jar != null) scope.addToScope(loader, jar);
            else if (Files.isDirectory(input)) scope.addToScope(loader, new BinaryDirectoryTreeModule(input.toFile()));
            else scope.addClassFileToScope(loader, input.toFile());
            var hierarchy = ClassHierarchyFactory.make(scope);
            var owner = "L" + entry.substring(0, split).replace('.', '/');
            var reference = MethodReference.findOrCreate(loader, owner, entry.substring(split + 1, descriptor), "(II)I");
            var method = hierarchy.resolveMethod(reference);
            if (method == null || !method.isStatic() || !scope.isApplicationLoader(method.getDeclaringClass().getClassLoader()))
                throw new IllegalArgumentException("Missing static application entry " + entry);
            var graph = new CHACallGraph(hierarchy, true);
            graph.init(List.of(new DefaultEntrypoint(method, hierarchy)));
            var root = graph.getEntrypointNodes().iterator().next();
            if (!Acyclic.isAcyclic(graph, root)) throw new IllegalArgumentException("Recursive calls in " + entry);
            return graph;
        } catch (InvalidClassFileException | ClassHierarchyException | CancelException ex) {
            throw new IllegalArgumentException("Cannot build WALA graph for " + entry, ex);
        }
    }
}
