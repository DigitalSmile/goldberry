package dev.goldberry.compiler.llvm.memory;

import java.lang.foreign.MemorySegment;

import com.ibm.wala.ssa.SSAArrayLengthInstruction;
import com.ibm.wala.ssa.SSAArrayLoadInstruction;
import com.ibm.wala.ssa.SSAArrayReferenceInstruction;
import com.ibm.wala.ssa.SSAArrayStoreInstruction;
import com.ibm.wala.ssa.SSAFieldAccessInstruction;
import com.ibm.wala.ssa.SSAGetInstruction;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAPutInstruction;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.method.ExceptionFlow;
import dev.goldberry.compiler.llvm.method.MethodFrame;
import dev.goldberry.compiler.llvm.module.KernelStorage;
import dev.goldberry.compiler.llvm.runtime.ManagedHeap;

/// Resolves field storage and emits object allocation and checked array operations.
///
/// @hidden
public final class MemoryAccess {
    private final MethodFrame method;
    private final ExceptionFlow failures;
    private final ClassInitialization classes;
    private final Llvm llvm;
    private final KernelStorage storage;
    private final ManagedHeap managed;

    public MemoryAccess(MethodFrame method, ExceptionFlow failures, ClassInitialization classes) {
        this.method = method;
        this.failures = failures;
        this.classes = classes;
        llvm = method.llvm;
        storage = method.module.storage;
        managed = storage.heap;
    }

    public MemorySegment length(SSAArrayLengthInstruction length) {
        return llvm.load(llvm.i32, data(length, length.getArrayRef()));
    }

    public MemorySegment load(SSAArrayLoadInstruction load) {
        return llvm.load(load.typeIsPrimitive() ? llvm.i32 : llvm.ptr, element(load));
    }

    public void store(SSAArrayStoreInstruction store) {
        if (!store.typeIsPrimitive()) throw new IllegalArgumentException("Unsupported reference array store");
        var value = method.values.get(store.getValue());
        if (store.getElementType() == TypeReference.Byte)
            value = method.module.integers.convert(TypeReference.Byte, value);
        llvm.store(value, element(store));
    }

    public MemorySegment load(SSAGetInstruction get) {
        var address = fieldAddress(get);
        return llvm.load(method.module.type(get.getDeclaredFieldType()), address);
    }

    public void store(SSAPutInstruction put) {
        llvm.store(method.values.get(put.getVal()), fieldAddress(put));
    }

    private MemorySegment fieldAddress(SSAFieldAccessInstruction access) {
        var field = method.module.program.field(access);
        if (!access.isStatic()) {
            var object = method.values.get(access.getRef());
            failures.requireNonNull(access, object);
            return method.module.exceptions.address(object, field);
        }
        if (field.getDeclaringClass() != method.node.getMethod().getDeclaringClass()) {
            method.publish(access);
            classes.onUse(field.getDeclaringClass(), access);
        }
        return storage.address(method.state, field);
    }

    public MemorySegment allocate(SSANewInstruction allocation) {
        method.publish(allocation);
        if (managed == null) return storage.allocate(method.state, method.node, allocation);
        int kind = storage.types.status(allocation.getConcreteType());
        if (kind == 0)
            return managed.allocate(method.function, method.heap, method.frame, method.values.get(allocation.getUse(0)),
                    status -> failures.fail(allocation, status));
        classes.onUse(storage.types.type(kind), allocation);
        var object = method.module.exceptions.create(method.heap, method.frame, kind, method.trace());
        llvm.require(method.function, llvm.compare("ne", object, llvm.zero(llvm.ptr)),
                () -> failures.fail(allocation, 5));
        return object;
    }

    private MemorySegment data(SSAInstruction op, int number) {
        var array = method.values.get(number);
        if (!(method.node.getDU().getDef(number) instanceof SSANewInstruction)) failures.requireNonNull(op, array);
        return managed == null ? array : managed.data(array);
    }

    private MemorySegment element(SSAArrayReferenceInstruction access) {
        if (access.typeIsPrimitive() && access.getElementType() != TypeReference.Int
                && access.getElementType() != TypeReference.Byte)
            throw new IllegalArgumentException("Unsupported array element " + access.getElementType());
        var data = data(access, access.getArrayRef());
        var index = method.values.get(access.getIndex());
        llvm.require(method.function, llvm.compare("ult", index, llvm.load(llvm.i32, data)),
                () -> failures.fail(access, 3));
        if (!access.typeIsPrimitive())
            return managed.slot(method.values.get(access.getArrayRef()), llvm.cast("zext", index, llvm.i64));
        var offset = llvm.binary("add", llvm.cast("zext", index, llvm.i64), llvm.constant(llvm.i64, 1));
        return llvm.address(llvm.i32, data, offset);
    }
}
