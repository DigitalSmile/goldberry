package dev.goldberry.compiler.llvm.method;

import java.lang.foreign.MemorySegment;
import java.util.function.Consumer;

import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSAReturnInstruction;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.module.KernelModule;
import dev.goldberry.compiler.wala.analysis.LiveReferences;
import dev.goldberry.compiler.wala.input.ProtectedFields;

/// The argument, result, root and trace slots of one activation. Construct in the LLVM entry block.
///
/// @hidden
public final class MethodFrame {
    public final KernelModule module;
    public final Llvm llvm;
    public final CGNode node;
    public final MemorySegment function;
    public final MemorySegment state;
    public final MemorySegment heap;
    final MemorySegment pending;
    public final boolean accessor;
    public final SsaValues values;
    public final MemorySegment frame;
    public final MemorySegment callResult;
    private final MemorySegment resultType;
    private final MemorySegment output;
    private final LiveReferences roots;
    private MemorySegment trace;

    public MethodFrame(KernelModule module, CGNode node, MemorySegment function, SsaValues values) {
        this.module = module;
        this.llvm = module.llvm;
        this.node = node;
        this.function = function;
        var ir = node.getIR();
        this.values = values;
        for (int i = 0; i < ir.getNumberOfParameters(); i++)
            values.bind(ir.getParameter(i), llvm.param(function, i + KernelModule.PREFIX));
        var result = node.getMethod().getReturnType();
        resultType = result == TypeReference.Void ? null : module.type(result);
        state = llvm.param(function, 0);
        output = llvm.param(function, 1);
        heap = llvm.param(function, 2);
        var parent = llvm.param(function, 3);
        pending = llvm.param(function, 4);
        trace = llvm.param(function, 5);
        accessor = ProtectedFields.isAccessor(node.getMethod());

        // Each call loads its result before the next call. Allocate once, outside all loops.
        callResult = llvm.stackSlot(llvm.i64);
        var managed = module.storage.heap;
        roots = managed == null ? null : new LiveReferences(node, module.program.foreign());
        frame = managed == null ? parent : managed.frame(parent, roots.capacity());
        if (managed != null) managed.publish(frame, roots.atEntry(), values::get);
    }

    public void enter() {
        if (!accessor) trace = module.exceptions.enter(node.getMethod(), trace);
    }

    public MemorySegment trace() {
        return trace;
    }

    public void line(int pc) {
        if (!accessor) module.exceptions.line(trace, node.getMethod().getLineNumber(pc));
    }

    public void publish(SSAInstruction op) {
        if (roots != null) module.storage.heap.publish(frame, roots.across(op), values::get);
    }

    public boolean permanent(int number) {
        return roots.permanent(number);
    }

    public TypeReference permanentType(int number) {
        return roots.permanentType(number);
    }

    public boolean text(int number) {
        return roots.text(number);
    }

    public void invoke(CGNode target, SSAInvokeInstruction call, Consumer<MemorySegment> failure) {
        var args = new MemorySegment[KernelModule.PREFIX + call.getNumberOfUses()];
        for (int i = 0; i < call.getNumberOfUses(); i++) args[KernelModule.PREFIX + i] = values.get(call.getUse(i));
        invoke(target, args, failure);
    }

    public void invokeInitializer(CGNode target, Consumer<MemorySegment> failure) {
        invoke(target, new MemorySegment[KernelModule.PREFIX], failure);
    }

    private void invoke(CGNode target, MemorySegment[] args, Consumer<MemorySegment> failure) {
        args[0] = state;
        args[1] = callResult;
        args[2] = heap;
        args[3] = frame;
        args[4] = pending;
        args[5] = trace;
        var status = llvm.call(module.function(target), args);
        llvm.require(function, llvm.compare("eq", status, llvm.zero(llvm.i32)), () -> failure.accept(status));
    }

    public void finish(SSAReturnInstruction result) {
        if (!result.returnsVoid()) {
            var value = values.get(result.getResult());
            if (!llvm.typeOf(value).equals(resultType)) throw new IllegalArgumentException("Wrong result width");
            llvm.store(module.numbers.normalize(node.getMethod().getReturnType(), value), output);
        }
        llvm.ret(llvm.constant(llvm.i32, 0));
    }
}
