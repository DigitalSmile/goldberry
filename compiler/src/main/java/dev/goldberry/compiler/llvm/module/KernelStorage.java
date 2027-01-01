package dev.goldberry.compiler.llvm.module;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.classLoader.IField;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.SSAFieldAccessInstruction;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAPutInstruction;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.llvm.ir.JavaNumbers;
import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.runtime.ManagedHeap;
import dev.goldberry.compiler.wala.Program;
import dev.goldberry.compiler.wala.analysis.ArrayTypes;
import dev.goldberry.compiler.wala.analysis.HeapAnalysis;
import dev.goldberry.compiler.wala.analysis.LiveReferences;
import dev.goldberry.compiler.wala.exceptions.ThrowableTypes;

/// Layout of a kernel's class state. The worker traces reference fields
/// separately from the scalar payload. Independent kernels use stack storage.
///
/// @hidden
public final class KernelStorage {
    private final Llvm llvm;
    private final Program program;
    private final Map<IClass, Integer> started = new LinkedHashMap<>();
    private final Map<IField, Integer> fields = new LinkedHashMap<>();
    private final Map<Site, Integer> arrays = new LinkedHashMap<>();
    private final ArrayList<MemorySegment> members = new ArrayList<>();
    private final MemorySegment layout;
    private int references;
    private final int prepared;
    public final ManagedHeap heap;
    public final ThrowableTypes types;
    public final ArrayTypes arrayTypes;

    private record Site(CGNode method, int value) {}

    KernelStorage(Llvm llvm, Program program, boolean runtimeLookup) {
        this.llvm = llvm;
        this.program = program;
        types = new ThrowableTypes(program);
        arrayTypes = new ArrayTypes(program, types);
        heap = runtimeLookup || HeapAnalysis.requiresHeap(program) ? new ManagedHeap(llvm) : null;
        for (var node : program.nodes()) {
            var method = node.getMethod();
            if ((!method.isStatic() && !types.isThrowable(method.getDeclaringClass().getReference()))
                    || method.isNative() || method.isSynchronized())
                throw new IllegalArgumentException("Unsupported method " + method.getSignature());
            if (method.isStatic() || method.isInit()) register(method.getDeclaringClass());
            for (var op : node.getIR().getInstructions()) {
                try {
                    if (program.foreign().site(node, op) != null) continue;
                    switch (op) {
                        case SSAFieldAccessInstruction access -> field(node, access);
                        case SSANewInstruction allocation -> {
                            if (!arrayTypes.supports(allocation.getConcreteType())
                                    && types.status(allocation.getConcreteType()) == 0)
                                throw new IllegalArgumentException("Unsupported allocation " + allocation.getConcreteType());
                            if (heap == null && method.isClinit()) {
                                int length = node.getIR().getSymbolTable().getIntValue(allocation.getUse(0));
                                arrays.put(new Site(node, allocation.getDef()), add(llvm.arrayType(llvm.i32, length + 1)));
                            }
                        }
                        case null, default -> {}
                    }
                } catch (IllegalArgumentException error) {
                    throw unsupported(node, op, error);
                }
            }
        }
        prepared = heap != null && (!members.isEmpty() || references != 0) ? add(llvm.i8) : -1;
        layout = llvm.structType(members.toArray(MemorySegment[]::new));
    }

    public static IllegalArgumentException unsupported(CGNode node, SSAInstruction op, IllegalArgumentException error) {
        var cfg = node.getIR().getControlFlowGraph();
        return new IllegalArgumentException(node.getMethod().getSignature() + " at bytecode "
                + cfg.getProgramCounter(op.iIndex()) + ": " + error.getMessage(), error);
    }

    private int add(MemorySegment type) {
        members.add(type);
        return members.size() - 1;
    }

    private boolean register(IClass owner) {
        if (started.containsKey(owner)) return true;
        boolean needed = program.initializer(owner) != null;
        for (var parent : Program.parents(owner)) needed |= register(parent);
        if (needed) started.put(owner, add(llvm.i8));
        return needed;
    }

    private void field(CGNode node, SSAFieldAccessInstruction access) {
        var field = program.field(access);
        var owner = field.getDeclaringClass();
        var method = node.getMethod();
        var caller = method.getDeclaringClass();
        if (field.isVolatile() || !Program.accessible(owner, caller, field.isPublic(), field.isPrivate()))
            throw new IllegalArgumentException("Unsupported field " + field);
        if (Program.primitiveMirror(access, field) != null) return;
        if (access instanceof SSAPutInstruction && field.isFinal()
                && (caller != owner || !(field.isStatic() ? method.isClinit() : method.isInit())))
            throw new IllegalArgumentException("Write to final field outside declaring initializer " + field);
        if (!access.isStatic()) {
            if (!types.isThrowable(owner.getReference())) throw new IllegalArgumentException("Unsupported instance field " + field);
            return;
        }
        fields.computeIfAbsent(field, key -> {
            var type = key.getFieldTypeReference();
            if (type.isReferenceType() && !reference(type))
                throw new IllegalArgumentException("Unsupported static field " + key);
            register(owner);
            if (type.isPrimitiveType()) return add(JavaNumbers.storageType(llvm, type));
            return heap == null || !LiveReferences.managed(type) ? add(llvm.ptr) : references++;
        });
    }

    boolean reference(TypeReference type) {
        return arrayTypes.supports(type) || types.isThrowable(type)
                || type.isReferenceType() && !LiveReferences.managed(type)
                || type.getName().equals(TypeReference.JavaLangStackTraceElement.getName());
    }

    public MemorySegment prepare() {
        if (members.isEmpty()) return llvm.zero(llvm.ptr);
        var state = llvm.stackSlot(layout);
        started.forEach((_, index) -> llvm.store(llvm.zero(llvm.i8), llvm.field(layout, state, index)));
        fields.forEach((field, index) -> {
            var type = members.get(index);
            var value = Program.constantValue(field);
            llvm.store(value.isPresent() ? llvm.constant(type, value.getAsLong()) : llvm.zero(type),
                    llvm.field(layout, state, index));
        });
        return state;
    }

    public MemorySegment attach(MemorySegment function, MemorySegment worker, MemorySegment parent) {
        if (prepared < 0) return llvm.zero(llvm.ptr);
        var state = heap.state(worker, parent, references, llvm.size(layout));
        llvm.require(function, llvm.compare("ne", state, llvm.zero(llvm.ptr)), 5);
        var data = heap.data(state);
        var marker = llvm.field(layout, data, prepared);
        var first = llvm.block(function, "prepare");
        var ready = llvm.block(function, "ready");
        llvm.branch(llvm.compare("eq", llvm.load(llvm.i8, marker), llvm.zero(llvm.i8)), first, ready);
        llvm.position(first);
        fields.forEach((field, index) -> Program.constantValue(field).ifPresent(value ->
                llvm.store(llvm.constant(members.get(index), value), llvm.field(layout, data, index))));
        llvm.store(llvm.constant(llvm.i8, 1), marker);
        llvm.branch(ready);
        llvm.position(ready);
        return state;
    }

    public MemorySegment flag(MemorySegment state, IClass owner) {
        var index = started.get(owner);
        return index == null ? null : llvm.field(layout, heap == null ? state : heap.data(state), index);
    }

    public MemorySegment address(MemorySegment state, IField field) {
        int index = fields.get(field);
        if (heap == null) return llvm.field(layout, state, index);
        if (LiveReferences.managed(field.getFieldTypeReference())) return heap.slot(state, index);
        return llvm.field(layout, heap.data(state), index);
    }

    public MemorySegment allocate(MemorySegment state, CGNode node, SSANewInstruction allocation) {
        int length = node.getIR().getSymbolTable().getIntValue(allocation.getUse(0));
        var array = node.getMethod().isClinit()
                ? llvm.field(layout, state, arrays.get(new Site(node, allocation.getDef())))
                : llvm.stackSlot(llvm.arrayType(llvm.i32, length + 1));
        llvm.clear(array, (length + 1L) * Integer.BYTES);
        llvm.store(llvm.constant(llvm.i32, length), array);
        return array;
    }
}
