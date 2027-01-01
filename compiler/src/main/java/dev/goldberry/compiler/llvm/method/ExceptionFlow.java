package dev.goldberry.compiler.llvm.method;

import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.function.Consumer;

import com.ibm.wala.ssa.SSACheckCastInstruction;
import com.ibm.wala.ssa.SSAGetCaughtExceptionInstruction;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSAThrowInstruction;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.module.KernelStorage;
import dev.goldberry.compiler.llvm.runtime.ManagedHeap;
import dev.goldberry.compiler.llvm.runtime.Throwables;
import dev.goldberry.compiler.wala.exceptions.ExceptionHandlers;

/// Lowers Java type tests, pending throwables and transfers to handlers or the caller.
///
/// @hidden
public final class ExceptionFlow {
    private final MethodFrame method;
    private final ControlFlow flow;
    private final Llvm llvm;
    private final KernelStorage storage;
    private final ManagedHeap managed;
    private final Throwables exceptions;
    private final ExceptionHandlers handlers;

    public ExceptionFlow(MethodFrame method, ControlFlow flow) {
        this.method = method;
        this.flow = flow;
        llvm = method.llvm;
        storage = method.module.storage;
        managed = storage.heap;
        exceptions = method.module.exceptions;
        handlers = method.node.getMethod().hasExceptionHandler()
                ? new ExceptionHandlers(method.node, storage.types, method.module.program.graph()) : null;
    }

    public void caught(SSAGetCaughtExceptionInstruction caught) {
        method.values.bind(caught.getDef(), llvm.load(llvm.ptr, method.pending));
        llvm.store(llvm.zero(llvm.ptr), method.pending);
    }

    public void rethrow(SSAThrowInstruction thrown) {
        var object = method.values.get(thrown.getUse(0));
        requireNonNull(thrown, object);
        dispatch(thrown, raise(object));
    }

    public void requireNonNull(SSAInstruction op, MemorySegment object) {
        llvm.require(method.function, llvm.compare("ne", object, llvm.zero(llvm.ptr)), () -> fail(op, 6));
    }

    public void cast(SSACheckCastInstruction cast) {
        var object = method.values.get(cast.getVal());
        for (var type : cast.getDeclaredResultTypes())
            llvm.require(method.function, instance(cast.getVal(), type, true), () -> fail(cast, 11));
        method.values.bind(cast.getDef(), object);
    }

    public void check(SSAInstruction op, MemorySegment status, int... failures) {
        for (int code : failures)
            llvm.require(method.function, llvm.compare("ne", status, llvm.constant(llvm.i32, code)),
                    () -> fail(op, code));
    }

    public MemorySegment instance(int number, TypeReference type, boolean nullMatches) {
        var object = method.values.get(number);
        boolean array = storage.arrayTypes.supports(type);
        if (!array && !storage.types.isThrowable(type)) throw new IllegalArgumentException("Unsupported type test " + type);
        var kind = array ? method.module.arrays.component : exceptions.kind;
        var status = method.permanent(number) ? llvm.zero(llvm.i32) : llvm.call(kind, object);
        var matched = llvm.oneOf(status, array ? storage.arrayTypes.matching(type) : storage.types.matching(type));
        return nullMatches ? llvm.binary("or", matched, llvm.compare("eq", object, llvm.zero(llvm.ptr))) : matched;
    }

    private MemorySegment raise(MemorySegment object) {
        llvm.store(object, method.pending);
        return llvm.load(llvm.i32, managed.data(object));
    }

    public MemorySegment implicit(int status) {
        if (managed == null) {
            exceptions.report(method.function, method.heap, method.frame, status, method.trace());
            return llvm.constant(llvm.i32, status);
        }
        return raise(exceptions.implicit(method.heap, method.frame, status, method.trace()));
    }

    public void propagateInitializerFailure(MemorySegment status, Consumer<MemorySegment> failure) {
        if (managed != null) {
            // Errors propagate unchanged. A non-Error becomes ExceptionInInitializerError.
            llvm.require(method.function, llvm.oneOf(status, storage.types.matching(TypeReference.JavaLangError)), () -> {
                var cause = llvm.load(llvm.ptr, method.pending);
                var wrapped = implicit(7);
                llvm.call(exceptions.setCause, llvm.load(llvm.ptr, method.pending), cause);
                failure.accept(wrapped);
            });
        }
        failure.accept(status);
    }

    public void fail(SSAInstruction op, int status) {
        fail(op, status, null);
    }

    public void fail(SSAInstruction op, int status, String message) {
        method.publish(op);
        var raised = implicit(status);
        if (message != null && managed != null)
            llvm.call(exceptions.setMessage, llvm.load(llvm.ptr, method.pending), llvm.literal(message));
        dispatch(op, raised, status, 5);
    }

    public void initializationFailed(SSAInstruction op, MemorySegment status) {
        dispatch(op, status, storage.types.matching(TypeReference.JavaLangError));
    }

    public void dispatch(SSAInstruction op, MemorySegment status, int... possible) {
        if (handlers != null) {
            var unhandled = llvm.block(method.function, "unhandled");
            var codes = possible.length == 0 ? storage.types.matching(TypeReference.JavaLangThrowable)
                    : Arrays.stream(possible).distinct().toArray();
            var table = llvm.switchOn(status, unhandled, codes.length);
            for (int code : codes) {
                var handler = handlers.handler(op, code);
                if (handler != null) {
                    var target = flow.edge(handlers.predecessor(op, handler), handler);
                    llvm.addCase(table, llvm.constant(llvm.i32, code), target);
                }
            }
            llvm.position(unhandled);
        }
        llvm.ret(status);
    }
}
