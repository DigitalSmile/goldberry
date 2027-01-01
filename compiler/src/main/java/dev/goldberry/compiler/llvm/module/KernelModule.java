package dev.goldberry.compiler.llvm.module;

import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.llvm.ir.JavaIntegers;
import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.runtime.ManagedArrays;
import dev.goldberry.compiler.llvm.runtime.Throwables;
import dev.goldberry.compiler.wala.Program;

/// Owns the declarations and Java type mappings shared by all methods in one LLVM module.
///
/// @hidden
public final class KernelModule {
    // State, output, heap, parent frame, pending throwable and caller trace precede the Java arguments.
    public static final int PREFIX = 6;

    public final Llvm llvm;
    public final Program program;
    public final JavaIntegers integers;
    public final KernelStorage storage;
    public final Throwables exceptions;
    public final ManagedArrays arrays;
    public final ClassMirrors mirrors;
    private final Map<CGNode, MemorySegment> functions = new LinkedHashMap<>();

    public KernelModule(Llvm llvm, Program program) {
        this.llvm = llvm;
        this.program = program;
        integers = new JavaIntegers(llvm);
        storage = new KernelStorage(llvm, program);
        arrays = storage.heap == null ? null : new ManagedArrays(llvm, storage.arrayTypes, storage.types);
        exceptions = new Throwables(llvm, storage.heap, storage.types);
        mirrors = new ClassMirrors(this);
        for (var node : program.nodes()) declare(node);
    }

    private void declare(CGNode node) {
        var method = node.getMethod();
        var parameters = new MemorySegment[method.getNumberOfParameters() + PREFIX];
        Arrays.fill(parameters, 0, PREFIX, llvm.ptr);
        for (int i = 0; i < method.getNumberOfParameters(); i++)
            parameters[i + PREFIX] = type(method.getParameterType(i));
        var function = llvm.function("helper." + node.getGraphNodeId(), llvm.i32, parameters);
        llvm.internal(function);
        functions.put(node, function);
    }

    public MemorySegment function(CGNode node) {
        return functions.get(node);
    }

    public MemorySegment type(TypeReference type) {
        return storage.reference(type) ? llvm.ptr : integers.type(type);
    }
}
