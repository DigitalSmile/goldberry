package dev.goldberry.compiler.llvm.runtime;

import java.lang.foreign.MemorySegment;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

import dev.goldberry.compiler.llvm.ir.Llvm;

/// Emits worker-local root frames and managed runtime calls for one LLVM module.
/// Only object headers belong in roots. The runtime owns the zeroed scalar payload.
///
/// @hidden
public final class ManagedHeap {
    private final Llvm llvm;
    private final MemorySegment frameType;
    private final MemorySegment alloc;
    private final MemorySegment state;
    private final MemorySegment slot;
    private final MemorySegment data;

    public ManagedHeap(Llvm llvm) {
        this.llvm = llvm;
        frameType = llvm.structType(llvm.ptr, llvm.ptr, llvm.i64);
        if (llvm.size(llvm.ptr) != 8 || llvm.alignment(llvm.ptr) != 8
                || llvm.size(llvm.i32) != 4 || llvm.alignment(llvm.i32) != 4
                || llvm.size(llvm.i64) != 8 || llvm.alignment(llvm.i64) != 8
                || llvm.size(frameType) != 24 || llvm.alignment(frameType) != 8
                || llvm.offset(frameType, 0) != 0 || llvm.offset(frameType, 1) != 8 || llvm.offset(frameType, 2) != 16)
            throw new IllegalArgumentException("Target layout is incompatible with gb_frame v1");
        alloc = llvm.function("gb_rt_v1_alloc", llvm.ptr, llvm.ptr, llvm.ptr, llvm.i64, llvm.i64);
        state = llvm.function("gb_rt_v1_state", llvm.ptr, llvm.ptr, llvm.ptr, llvm.i64, llvm.i64);
        slot = llvm.function("gb_rt_v1_slot", llvm.ptr, llvm.ptr, llvm.i64);
        data = llvm.function("gb_rt_v1_data", llvm.ptr, llvm.ptr);
    }

    /// Reserves space for the largest live set in this activation.
    ///
    /// @param parent caller's frame
    /// @param capacity maximum number of simultaneously live references
    /// @return an initially empty root frame
    public MemorySegment frame(MemorySegment parent, int capacity) {
        var slots = capacity == 0 ? llvm.zero(llvm.ptr) : llvm.stackSlot(llvm.arrayType(llvm.ptr, capacity));
        return frame(parent, slots, 0);
    }

    public MemorySegment frame(MemorySegment parent, MemorySegment slots, int count) {
        var frame = llvm.stackSlot(frameType);
        llvm.store(parent, llvm.field(frameType, frame, 0));
        llvm.store(slots, llvm.field(frameType, frame, 1));
        llvm.store(llvm.constant(llvm.i64, count), llvm.field(frameType, frame, 2));
        return frame;
    }

    /// The non-moving collector scans exactly this prefix while the worker is inside the call.
    ///
    /// @param frame current activation's frame
    /// @param live SSA numbers of references to retain
    /// @param value resolves a number to its object header
    public void publish(MemorySegment frame, int[] live, IntFunction<MemorySegment> value) {
        if (live.length != 0) {
            var slots = llvm.load(llvm.ptr, llvm.field(frameType, frame, 1));
            for (int i = 0; i < live.length; i++)
                llvm.store(value.apply(live[i]), llvm.address(llvm.ptr, slots, llvm.constant(llvm.i32, i)));
        }
        llvm.store(llvm.constant(llvm.i64, live.length), llvm.field(frameType, frame, 2));
    }

    /// Requests the application's state object with traced references and untraced scalar storage.
    ///
    /// @param heap current application heap
    /// @param parent caller roots to preserve during allocation
    /// @param references number of traced fields
    /// @param bytes size of the scalar payload
    /// @return the state pointer, null on allocation or layout failure
    public MemorySegment state(MemorySegment heap, MemorySegment parent, int references, long bytes) {
        return llvm.call(state, heap, parent, llvm.constant(llvm.i64, references), llvm.constant(llvm.i64, bytes));
    }

    /// {@return the address of a traced reference slot}
    ///
    /// @param object owning object header
    /// @param index zero-based field index
    public MemorySegment slot(MemorySegment object, int index) {
        return slot(object, llvm.constant(llvm.i64, index));
    }

    public MemorySegment slot(MemorySegment object, MemorySegment index) {
        return llvm.call(slot, object, index);
    }

    /// Emits a checked allocation for a Java int array.
    ///
    /// @param function enclosing LLVM function
    /// @param heap current application heap
    /// @param frame roots live across the allocation
    /// @param length signed Java element count
    /// @param failure emits the negative length or exhaustion path
    /// @return the array header on success
    public MemorySegment allocate(MemorySegment function, MemorySegment heap, MemorySegment frame, MemorySegment length,
                           IntConsumer failure) {
        llvm.require(function, llvm.compare("sge", length, llvm.zero(llvm.i32)), () -> failure.accept(4));
        // Widen first so the length word and all Integer.MAX_VALUE elements fit in size_t.
        var words = llvm.binary("add", llvm.cast("zext", length, llvm.i64), llvm.constant(llvm.i64, 1));
        var bytes = llvm.binary("mul", words, llvm.constant(llvm.i64, Integer.BYTES));
        var object = llvm.call(alloc, heap, frame, llvm.zero(llvm.i64), bytes);
        llvm.require(function, llvm.compare("ne", object, llvm.zero(llvm.ptr)), () -> failure.accept(5));
        llvm.store(length, data(object));
        return object;
    }

    /// {@return the scalar payload, starting with the length word for an int array}
    ///
    /// @param object live object header
    public MemorySegment data(MemorySegment object) {
        return llvm.call(data, object);
    }
}
