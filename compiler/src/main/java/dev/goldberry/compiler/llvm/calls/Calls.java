package dev.goldberry.compiler.llvm.calls;

import java.lang.foreign.MemorySegment;
import java.util.LinkedHashMap;

import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.SSAInvokeInstruction;

import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.memory.ClassInitialization;
import dev.goldberry.compiler.llvm.method.ExceptionFlow;
import dev.goldberry.compiler.llvm.method.MethodFrame;
import dev.goldberry.compiler.wala.Program;
import dev.goldberry.compiler.wala.analysis.HeapAnalysis;
import dev.goldberry.compiler.wala.exceptions.ThrowableTypes;
import dev.goldberry.compiler.wala.input.ProtectedFields;

/// Resolves static calls and throwable overrides and rejoins their results.
///
/// @hidden
public final class Calls {
    private final MethodFrame method;
    private final ExceptionFlow failures;
    private final LibraryCalls library;
    private final Llvm llvm;
    private final Program program;
    private final ThrowableTypes types;
    private final ClassInitialization classes;

    public Calls(MethodFrame method, ExceptionFlow failures, ClassInitialization classes) {
        this.method = method;
        this.failures = failures;
        this.classes = classes;
        library = new LibraryCalls(method, failures);
        llvm = method.llvm;
        program = method.module.program;
        types = method.module.storage.types;
    }

    public void emit(SSAInvokeInstruction call) {
        method.publish(call);
        if (!call.isStatic()) {
            var receiver = method.values.get(call.getReceiver());
            if (!call.getDeclaredTarget().isInit()) failures.requireNonNull(call, receiver);
            var resolved = program.graph().getClassHierarchy().resolveMethod(call.getDeclaredTarget());
            if (call.isDispatch() && types.isThrowable(call.getDeclaredTarget().getDeclaringClass())
                    && !program.graph().getPossibleTargets(method.node, call.getCallSite()).isEmpty()) {
                virtualCall(call, receiver);
                return;
            }
            if (resolved != null && !Program.application(resolved.getDeclaringClass())) {
                var result = resolved.isNative() ? library.nativeCall(call, resolved) : library.emit(call, receiver);
                if (call.getNumberOfReturnValues() != 0) method.values.bind(call.getReturnValue(0), result);
                return;
            }
        }
        javaCall(call, program.target(method.node, call));
        loadResult(call);
    }

    private void loadResult(SSAInvokeInstruction call) {
        if (call.getNumberOfReturnValues() == 0) return;
        var result = llvm.load(method.module.type(call.getDeclaredResultType()), method.callResult);
        method.values.bind(call.getReturnValue(0), result);
    }

    private void javaCall(SSAInvokeInstruction call, CGNode target) {
        var caller = method.node.getMethod().getDeclaringClass();
        var callee = target.getMethod();
        var owner = callee.getDeclaringClass();
        if (!Program.accessible(owner, caller, callee.isPublic(), callee.isPrivate()))
            throw new IllegalArgumentException("Inaccessible call " + callee.getSignature());
        if (Program.floatingIntrinsic(callee)) {
            classes.onUse(owner, call);
            var values = method.values;
            var first = values.get(call.getUse(0));
            var result = callee.isNative()
                    ? llvm.cast("bitcast", first, method.module.type(callee.getReturnType()))
                    : method.module.numbers.fma(first, values.get(call.getUse(1)), values.get(call.getUse(2)));
            llvm.store(result, method.callResult);
            return;
        }
        if (callee.isNative()) {
            if (HeapAnalysis.arrayCopy(call)) library.arrayCopy(call);
            else llvm.store(library.nativeCall(call, callee), method.callResult);
            return;
        }
        method.invoke(target, call, status -> {
            if (ProtectedFields.isAccessor(callee)) failures.initializationFailed(call, status);
            else failures.dispatch(call, status);
        });
    }

    private void virtualCall(SSAInvokeInstruction call, MemorySegment receiver) {
        var declared = call.getDeclaredTarget();
        var hierarchy = program.graph().getClassHierarchy();
        var targets = program.graph().getPossibleTargets(method.node, call.getCallSite());
        var branches = new LinkedHashMap<CGNode, MemorySegment>();
        var fallback = llvm.block(method.function, "inherited");
        var done = llvm.block(method.function, "dispatched");
        var codes = types.matching(declared.getDeclaringClass());
        var table = llvm.switchOn(llvm.call(method.module.exceptions.kind, receiver), fallback, codes.length);
        boolean inherited = false;
        for (int code : codes) {
            var resolved = hierarchy.resolveMethod(types.type(code), declared.getSelector());
            if (!Program.application(resolved.getDeclaringClass())) {
                inherited = true;
                continue;
            }
            var target = targets.stream().filter(t -> t.getMethod().equals(resolved)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Unresolved override " + resolved));
            var branch = branches.computeIfAbsent(target, _ -> llvm.block(method.function, "override"));
            llvm.addCase(table, llvm.constant(llvm.i32, code), branch);
        }
        for (var branch : branches.entrySet()) {
            llvm.position(branch.getValue());
            javaCall(call, branch.getKey());
            llvm.branch(done);
        }
        llvm.position(fallback);
        if (inherited) {
            var result = library.emit(call, receiver);
            if (call.getNumberOfReturnValues() != 0) llvm.store(result, method.callResult);
            llvm.branch(done);
        } else {
            failures.fail(call, 11);
        }
        llvm.position(done);
        loadResult(call);
    }
}
