package dev.goldberry.compiler.llvm.calls;

import java.lang.foreign.MemorySegment;

import com.ibm.wala.ssa.SSAInvokeInstruction;

import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.method.ExceptionFlow;
import dev.goldberry.compiler.llvm.method.MethodFrame;

/// Copies between bounded arrays of the same primitive kind.
final class PrimitiveCopy {
    private PrimitiveCopy() {}

    static void emit(MethodFrame method, ExceptionFlow failures, SSAInvokeInstruction call) {
        var llvm = method.llvm;
        var source = method.values.get(call.getUse(0));
        var target = method.values.get(call.getUse(2));
        failures.requireNonNull(call, source);
        failures.requireNonNull(call, target);

        // Unsigned widening rejects negative inputs and prevents overflow in offset + length.
        var from = llvm.cast("zext", method.values.get(call.getUse(1)), llvm.i64);
        var to = llvm.cast("zext", method.values.get(call.getUse(3)), llvm.i64);
        var length = llvm.cast("zext", method.values.get(call.getUse(4)), llvm.i64);
        var valid = llvm.binary("and", fits(llvm, source, from, length), fits(llvm, target, to, length));
        llvm.require(method.function, valid, () -> failures.fail(call, 3));

        var backward = llvm.compare("ugt", to, from);
        var start = llvm.insertionBlock();
        var loop = llvm.block(method.function, "copy");
        var done = llvm.block(method.function, "copied");
        var zero = llvm.zero(llvm.i64);
        llvm.branch(llvm.compare("eq", length, zero), done, loop);
        llvm.position(loop);
        var i = llvm.phi(llvm.i64);
        llvm.incoming(i, zero, start);
        var next = llvm.binary("add", i, llvm.constant(llvm.i64, 1));
        // Slot zero holds the length. Backward traversal also works for disjoint arrays.
        var slot = llvm.select(backward, llvm.binary("sub", length, i), next);
        var read = llvm.address(llvm.i32, source, llvm.binary("add", from, slot));
        var write = llvm.address(llvm.i32, target, llvm.binary("add", to, slot));
        // Prevent LLVM from introducing a libc copy in a standalone kernel.
        llvm.storeVolatile(llvm.load(llvm.i32, read), write);
        llvm.incoming(i, next, loop);
        llvm.branch(llvm.compare("eq", next, length), done, loop);
        llvm.position(done);
    }

    private static MemorySegment fits(Llvm llvm, MemorySegment array, MemorySegment offset, MemorySegment length) {
        var capacity = llvm.cast("zext", llvm.load(llvm.i32, array), llvm.i64);
        return llvm.compare("ule", llvm.binary("add", offset, length), capacity);
    }
}
