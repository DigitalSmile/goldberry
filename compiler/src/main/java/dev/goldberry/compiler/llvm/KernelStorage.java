package dev.goldberry.compiler.llvm;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.classLoader.IField;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.SSAArrayStoreInstruction;
import com.ibm.wala.ssa.SSAFieldAccessInstruction;
import com.ibm.wala.ssa.SSAGetInstruction;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAPhiInstruction;
import com.ibm.wala.ssa.SSAPutInstruction;
import com.ibm.wala.types.TypeReference;
import com.ibm.wala.util.graph.traverse.DFS;

import dev.goldberry.compiler.wala.Program;

/// Storage shared by the helpers of one kernel invocation. Arrays that can
/// outlive an ordinary method activation require the worker heap.
final class KernelStorage {
    private static final int MAX_ARRAY_BYTES = 16 * 1024;

    private final Llvm llvm;
    private final Program program;
    private final Map<IClass, Integer> started = new LinkedHashMap<>();
    private final Map<IField, Integer> fields = new LinkedHashMap<>();
    private final Map<Site, Integer> arrays = new LinkedHashMap<>();
    private final ArrayList<MemorySegment> members = new ArrayList<>();
    private final MemorySegment layout;
    final ManagedHeap heap;

    private record Site(CGNode method, int value) {}

    KernelStorage(Llvm llvm, Program program) {
        this.llvm = llvm;
        this.program = program;
        heap = needsHeap() ? new ManagedHeap(llvm) : null;
        for (var node : program.nodes()) {
            var method = node.getMethod();
            if (!method.isStatic() || method.isNative() || method.isSynchronized() || method.hasExceptionHandler())
                throw new IllegalArgumentException("Unsupported method " + method.getSignature());
            register(method.getDeclaringClass());
            for (var op : node.getIR().getInstructions()) {
                try {
                    switch (op) {
                        case SSAFieldAccessInstruction access -> field(node, access);
                        case SSANewInstruction allocation -> {
                            if (allocation.getConcreteType() != TypeReference.IntArray)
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
        if (fields.keySet().stream().anyMatch(f -> f.getFieldTypeReference() == TypeReference.IntArray))
            checkTableStores();
        program.checkInitializationOrder();
        layout = llvm.structType(members.toArray(MemorySegment[]::new));
    }

    static IllegalArgumentException unsupported(CGNode node, SSAInstruction op, IllegalArgumentException error) {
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
        if (field.isVolatile() || owner != caller && (field.isPrivate() || (!field.isPublic() || !owner.isPublic())
                && !Objects.equals(owner.getName().getPackage(), caller.getName().getPackage())))
            throw new IllegalArgumentException("Unsupported static field " + field);
        if (access instanceof SSAPutInstruction put) {
            if (!method.isClinit() || caller != owner)
                throw new IllegalArgumentException("Mutation outside declaring initializer " + field);
            if (field.getFieldTypeReference() == TypeReference.IntArray && !writable(node, put.getVal(), new HashSet<>()))
                throw new IllegalArgumentException("Cannot publish a shared array " + field);
        }
        fields.computeIfAbsent(field, key -> {
            var type = key.getFieldTypeReference();
            if (type != TypeReference.Int && type != TypeReference.Long && type != TypeReference.IntArray)
                throw new IllegalArgumentException("Unsupported static field " + key);
            register(owner);
            if (type == TypeReference.Int) return add(llvm.i32);
            if (type == TypeReference.Long) return add(llvm.i64);
            return add(llvm.ptr);
        });
    }

    private void checkTableStores() {
        for (var node : program.nodes()) {
            for (var op : node.getIR().getInstructions()) {
                if (op instanceof SSAArrayStoreInstruction store && !writable(node, store.getArrayRef(), new HashSet<>()))
                    throw unsupported(node, op, new IllegalArgumentException("Mutation of a shared array"));
            }
        }
    }

    // A phi is writable only when every path leads to fresh storage or this initializer's own table.
    private boolean writable(CGNode node, int value, Set<Integer> seen) {
        if (!seen.add(value) || node.getIR().getSymbolTable().isNullConstant(value)) return true;
        return switch (node.getDU().getDef(value)) {
            case SSANewInstruction _ -> true;
            case SSAGetInstruction get -> node.getMethod().isClinit()
                    && program.field(get).getDeclaringClass() == node.getMethod().getDeclaringClass();
            case SSAPhiInstruction phi -> {
                for (int i = 0; i < phi.getNumberOfUses(); i++)
                    if (!writable(node, phi.getUse(i), seen)) yield false;
                yield true;
            }
            case null, default -> false;
        };
    }

    // Select one representation across helpers and phi edges before laying out any fields.
    private boolean needsHeap() {
        long bytes = 0;
        for (var node : program.nodes()) {
            if (node.getMethod().getReturnType() == TypeReference.IntArray) return true;
            var ir = node.getIR();
            if (ir == null) continue;
            var symbols = ir.getSymbolTable();
            var cfg = ir.getControlFlowGraph();
            for (var op : ir.getInstructions()) {
                if (!(op instanceof SSANewInstruction allocation) || allocation.getConcreteType() != TypeReference.IntArray)
                    continue;
                int size = allocation.getUse(0);
                if (!symbols.isIntegerConstant(size)) return true;
                int length = symbols.getIntValue(size);
                bytes += (length + 1L) * Integer.BYTES;
                if (length < 0 || bytes > MAX_ARRAY_BYTES) return true;
                var block = cfg.getBlockForInstruction(allocation.iIndex());
                if (DFS.getReachableNodes(cfg, cfg.getNormalSuccessors(block)).contains(block)) return true;
            }
        }
        return false;
    }

    MemorySegment prepare() {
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

    MemorySegment flag(MemorySegment state, IClass owner) {
        var index = started.get(owner);
        return index == null ? null : llvm.field(layout, state, index);
    }

    /// Each managed static is itself a root slot. A store immediately replaces its previous root.
    MemorySegment rootStatics(MemorySegment state, MemorySegment parent) {
        for (var field : fields.keySet()) {
            if (field.getFieldTypeReference() == TypeReference.IntArray)
                parent = heap.frame(parent, address(state, field), 1);
        }
        return parent;
    }

    MemorySegment address(MemorySegment state, IField field) {
        return llvm.field(layout, state, fields.get(field));
    }

    MemorySegment allocate(MemorySegment state, CGNode node, SSANewInstruction allocation) {
        int length = node.getIR().getSymbolTable().getIntValue(allocation.getUse(0));
        var array = node.getMethod().isClinit()
                ? llvm.field(layout, state, arrays.get(new Site(node, allocation.getDef())))
                : llvm.stackSlot(llvm.arrayType(llvm.i32, length + 1));
        llvm.clear(array, (length + 1L) * Integer.BYTES);
        llvm.store(llvm.constant(llvm.i32, length), array);
        return array;
    }
}
