package dev.goldberry.compiler.llvm.memory;

import java.lang.foreign.MemorySegment;
import java.util.function.Consumer;

import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.ssa.SSAInstruction;

import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.method.ExceptionFlow;
import dev.goldberry.compiler.llvm.method.MethodFrame;
import dev.goldberry.compiler.llvm.module.KernelStorage;
import dev.goldberry.compiler.wala.Program;

/// Emits first-use guards and preserves initialization order, reentry and failure.
///
/// @hidden
public final class ClassInitialization {
    private final MethodFrame method;
    private final ExceptionFlow failures;
    private final Llvm llvm;
    private final KernelStorage storage;

    public ClassInitialization(MethodFrame method, ExceptionFlow failures) {
        this.method = method;
        this.failures = failures;
        llvm = method.llvm;
        storage = method.module.storage;
    }

    public void onEntry() {
        var declaration = method.node.getMethod();
        if (declaration.isStatic() && !declaration.isClinit() && !method.accessor)
            initialize(declaration.getDeclaringClass(), llvm::ret);
    }

    public void onUse(IClass owner, SSAInstruction op) {
        initialize(owner, status -> failures.initializationFailed(op, status));
    }

    private void initialize(IClass owner, Consumer<MemorySegment> failure) {
        var flag = storage.flag(method.state, owner);
        if (flag == null) return;
        var done = llvm.block(method.function, "started");
        var start = llvm.block(method.function, "initialize");
        var phase = llvm.load(llvm.i8, flag);
        if (storage.heap != null)
            llvm.require(method.function, llvm.compare("ne", phase, llvm.constant(llvm.i8, 2)),
                    () -> failure.accept(failures.implicit(8)));
        llvm.branch(llvm.compare("ne", phase, llvm.zero(llvm.i8)), done, start);
        llvm.position(start);
        // Reentry must skip the parents too, even when this class has no initializer of its own.
        llvm.store(llvm.constant(llvm.i8, 1), flag);
        Consumer<MemorySegment> failed = status -> {
            llvm.store(llvm.constant(llvm.i8, 2), flag);
            failure.accept(status);
        };
        for (var parent : Program.parents(owner)) initialize(parent, failed);
        var initializer = method.module.program.initializer(owner);
        if (initializer != null)
            method.invokeInitializer(initializer, status -> failures.propagateInitializerFailure(status, failed));
        llvm.branch(done);
        llvm.position(done);
    }
}
