package dev.goldberry.compiler.llvm.runtime;

import java.lang.foreign.MemorySegment;

import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.wala.analysis.ArrayTypes;
import dev.goldberry.compiler.wala.exceptions.ThrowableTypes;

/// Binds array services and supplies the worker with the compiled program's
/// assignability check. No reference or type information crosses applications.
///
/// @hidden
public final class ManagedArrays {
    private final Llvm llvm;
    private final MemorySegment accepts;
    private final MemorySegment copy;
    private final MemorySegment store;
    private final MemorySegment allocate, allocateNarrow;
    public final MemorySegment component, cloneArray;

    public ManagedArrays(Llvm llvm, ArrayTypes arrays, ThrowableTypes types) {
        this.llvm = llvm;
        var ptr = llvm.ptr;
        var i32 = llvm.i32;
        allocate = llvm.function("gb_rt_alloc_array", ptr, ptr, ptr, i32, i32);
        allocateNarrow = llvm.function("gb_rt_alloc_narrow_array", ptr, ptr, ptr, i32, i32);
        component = llvm.function("gb_rt_array_type", i32, ptr);
        cloneArray = llvm.function("gb_rt_array_clone", ptr, ptr, ptr, ptr);
        copy = llvm.function("gb_rt_arraycopy", i32, ptr, i32, ptr, i32, i32, ptr);
        store = llvm.function("gb_rt_array_store", i32, ptr, i32, ptr, ptr);
        var checked = arrays.checkedComponents();
        if (checked.isEmpty()) {
            accepts = llvm.zero(ptr);
            return;
        }
        accepts = llvm.function("array.accepts", i32, i32, i32);
        llvm.internal(accepts);
        llvm.position(llvm.block(accepts, "entry"));
        var rejected = llvm.block(accepts, "reject");
        var table = llvm.switchOn(llvm.param(accepts, 0), rejected, checked.size());
        for (var target : checked) {
            var check = llvm.block(accepts, "component");
            llvm.addCase(table, llvm.constant(i32, arrays.component(target.getArrayTypeForElementType())), check);
            llvm.position(check);
            var matches = llvm.oneOf(llvm.param(accepts, 1), types.matching(target));
            llvm.ret(llvm.cast("zext", matches, i32));
        }
        llvm.position(rejected);
        llvm.ret(llvm.zero(i32));
    }

    public MemorySegment allocate(MemorySegment heap, MemorySegment frame, MemorySegment length, int code) {
        // The original ABI 1 allocator rejects codes below byte (-2).
        return llvm.call(code < -2 ? allocateNarrow : allocate, heap, frame, length, llvm.constant(llvm.i32, code));
    }

    public MemorySegment copy(MemorySegment source, MemorySegment from, MemorySegment target,
                              MemorySegment to, MemorySegment count) {
        return llvm.call(copy, source, from, target, to, count, accepts);
    }

    public MemorySegment store(MemorySegment target, MemorySegment index, MemorySegment value) {
        return llvm.call(store, target, index, value, accepts);
    }
}
