package dev.goldberry.compiler.llvm.memory;

import java.lang.foreign.MemorySegment;

import com.ibm.wala.analysis.typeInference.TypeInference;
import com.ibm.wala.classLoader.IField;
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

import dev.goldberry.compiler.llvm.ir.JavaIntegers;
import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.method.ExceptionFlow;
import dev.goldberry.compiler.llvm.method.MethodFrame;
import dev.goldberry.compiler.llvm.module.KernelStorage;
import dev.goldberry.compiler.llvm.runtime.ManagedHeap;
import dev.goldberry.compiler.wala.Program;
import dev.goldberry.compiler.wala.analysis.HeapAnalysis;
import dev.goldberry.compiler.wala.analysis.LiveReferences;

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
    private TypeInference types;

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
        var value = method.values.get(store.getValue());
        if (!store.typeIsPrimitive()) {
            if (method.permanent(store.getValue()))
                throw new IllegalArgumentException("Cannot store text or metadata in managed arrays");
            var status = method.module.arrays.store(method.values.get(store.getArrayRef()),
                    method.values.get(store.getIndex()), value);
            failures.check(store, status, 6, 3, 12);
            return;
        }
        var type = store.getElementType();
        // WALA represents both boolean and byte stores as bastore.
        if (type == TypeReference.Byte) {
            if (types == null) types = TypeInference.make(method.node.getIR(), false);
            if (types.getType(store.getArrayRef()).getTypeReference() == TypeReference.BooleanArray)
                type = TypeReference.Boolean;
        }
        llvm.store(method.module.integers.normalize(type, value), element(store));
    }

    public MemorySegment load(SSAGetInstruction get) {
        var field = method.module.program.field(get);
        var primitive = Program.primitiveMirror(get, field);
        if (primitive != null) return method.module.mirrors.primitive(primitive);
        var type = get.getDeclaredFieldType();
        var layout = type.isReferenceType() ? method.module.type(type) : JavaIntegers.storageType(llvm, type);
        return method.module.integers.loaded(type, llvm.load(layout, fieldAddress(get, field)));
    }

    public void store(SSAPutInstruction put) {
        if (managed != null && LiveReferences.managed(put.getDeclaredFieldType()) && method.permanent(put.getVal()))
            throw new IllegalArgumentException("Cannot store text or metadata in traced fields");
        var value = method.module.integers.stored(put.getDeclaredFieldType(), method.values.get(put.getVal()));
        llvm.store(value, fieldAddress(put, method.module.program.field(put)));
    }

    private MemorySegment fieldAddress(SSAFieldAccessInstruction access, IField field) {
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
        var type = allocation.getConcreteType();
        MemorySegment object;
        if (type.isArrayType()) {
            var length = method.values.get(allocation.getUse(0));
            llvm.require(method.function, llvm.compare("sge", length, llvm.zero(llvm.i32)),
                    () -> failures.fail(allocation, 4));
            object = method.module.arrays.allocate(method.heap, method.frame, length, storage.arrayTypes.component(type));
        } else {
            int kind = storage.types.status(type);
            classes.onUse(storage.types.type(kind), allocation);
            object = method.module.exceptions.create(method.heap, method.frame, kind, method.trace());
        }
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
        if (access.typeIsPrimitive() && !HeapAnalysis.scalarArray(access.getElementType().getArrayTypeForElementType()))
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
