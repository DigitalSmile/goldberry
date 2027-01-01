package dev.goldberry.compiler.llvm;

import java.lang.foreign.MemorySegment;

/// Emits worker-local root frames and primitive array allocations for one LLVM module.
/// Only object headers belong in roots. The runtime owns the zeroed scalar payload.
final class ManagedHeap {
    private final Llvm llvm;
    private final MemorySegment frameType;
    private final MemorySegment alloc;
    private final MemorySegment data;

    ManagedHeap(Llvm llvm) {
        this.llvm = llvm;
        frameType = llvm.structType(llvm.ptr, llvm.ptr, llvm.i64);
        if (llvm.size(llvm.ptr) != 8 || llvm.alignment(llvm.ptr) != 8
                || llvm.size(llvm.i32) != 4 || llvm.alignment(llvm.i32) != 4
                || llvm.size(llvm.i64) != 8 || llvm.alignment(llvm.i64) != 8
                || llvm.size(frameType) != 24 || llvm.alignment(frameType) != 8
                || llvm.offset(frameType, 0) != 0 || llvm.offset(frameType, 1) != 8 || llvm.offset(frameType, 2) != 16)
            throw new IllegalArgumentException("Target layout is incompatible with gb_frame v1");
        alloc = llvm.function("gb_rt_v1_alloc", llvm.ptr, llvm.ptr, llvm.ptr, llvm.i64, llvm.i64);
        data = llvm.function("gb_rt_v1_data", llvm.ptr, llvm.ptr);
    }

    /// Creates one frame in the activation's entry block, with every root initially null.
    MemorySegment frame(MemorySegment parent, int slotCount) {
        var frame = llvm.stackSlot(frameType);
        var slots = llvm.zero(llvm.ptr);
        if (slotCount != 0) {
            var type = llvm.arrayType(llvm.ptr, slotCount);
            slots = llvm.stackSlot(type);
            llvm.store(llvm.zero(type), slots);
        }
        llvm.store(parent, llvm.field(frameType, frame, 0));
        llvm.store(slots, llvm.field(frameType, frame, 1));
        llvm.store(llvm.constant(llvm.i64, slotCount), llvm.field(frameType, frame, 2));
        return frame;
    }

    /// Publishes a reference before the next call that can collect.
    void publish(MemorySegment frame, int slot, MemorySegment object) {
        var slots = llvm.load(llvm.ptr, llvm.field(frameType, frame, 1));
        llvm.store(object, llvm.address(llvm.ptr, slots, llvm.constant(llvm.i32, slot)));
    }

    /// Returns the object header, propagating a negative length or allocation failure to the caller.
    MemorySegment allocate(MemorySegment function, MemorySegment heap, MemorySegment frame, MemorySegment length) {
        llvm.require(function, llvm.compare("sge", length, llvm.zero(llvm.i32)), 4);
        // Widen first so the length word and all Integer.MAX_VALUE elements fit in size_t.
        var words = llvm.binary("add", llvm.cast("zext", length, llvm.i64), llvm.constant(llvm.i64, 1));
        var bytes = llvm.binary("mul", words, llvm.constant(llvm.i64, Integer.BYTES));
        var object = llvm.call(alloc, heap, frame, llvm.zero(llvm.i64), bytes);
        llvm.require(function, llvm.compare("ne", object, llvm.zero(llvm.ptr)), 5);
        llvm.store(length, data(object));
        return object;
    }

    /// Returns the address of the length word followed by the array elements.
    MemorySegment data(MemorySegment object) {
        return llvm.call(data, object);
    }
}
