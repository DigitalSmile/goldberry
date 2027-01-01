package dev.goldberry.compiler.llvm;

import static com.ibm.wala.util.collections.Iterator2Collection.toList;
import static com.ibm.wala.util.collections.Iterator2Iterable.make;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.ISSABasicBlock;
import com.ibm.wala.ssa.SSAArrayLengthInstruction;
import com.ibm.wala.ssa.SSAArrayLoadInstruction;
import com.ibm.wala.ssa.SSAArrayReferenceInstruction;
import com.ibm.wala.ssa.SSAArrayStoreInstruction;
import com.ibm.wala.ssa.SSABinaryOpInstruction;
import com.ibm.wala.ssa.SSACFG;
import com.ibm.wala.ssa.SSAComparisonInstruction;
import com.ibm.wala.ssa.SSAConditionalBranchInstruction;
import com.ibm.wala.ssa.SSAConversionInstruction;
import com.ibm.wala.ssa.SSAGetInstruction;
import com.ibm.wala.ssa.SSAGotoInstruction;
import com.ibm.wala.ssa.SSAInvokeDynamicInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAPhiInstruction;
import com.ibm.wala.ssa.SSAPutInstruction;
import com.ibm.wala.ssa.SSAReturnInstruction;
import com.ibm.wala.ssa.SSASwitchInstruction;
import com.ibm.wala.ssa.SSAUnaryOpInstruction;
import com.ibm.wala.ssa.SymbolTable;
import com.ibm.wala.types.TypeReference;
import com.ibm.wala.util.graph.traverse.DFS;

import dev.goldberry.compiler.wala.Program;

/// Emits WALA's application call graph directly into one LLVM module.
public final class WalaLlvm {
    private final Llvm llvm;
    private final JavaIntegers integers;
    private final Program program;
    private final KernelStorage storage;
    private final ManagedHeap managed;
    private final int prefix;
    private final Map<CGNode, MemorySegment> functions = new LinkedHashMap<>();

    private WalaLlvm(Llvm llvm, Program program) {
        this.llvm = llvm;
        this.integers = new JavaIntegers(llvm);
        this.program = program;
        this.storage = new KernelStorage(llvm, program);
        this.managed = storage.heap;
        // Internal parameters precede Java arguments: state, output, and optionally heap and caller frame.
        this.prefix = managed == null ? 2 : 4;
    }

    /// Writes a native object to a new directory. Every object supplies the worker entry.
    /// Self-contained code also exports `kernel` for direct callers.
    ///
    /// @param program WALA application graph with a selected static `(II)I` entry
    /// @param library path to the LLVM 21 shared library
    /// @param target destination architecture and platform
    /// @param output new directory for `kernel.o`
    /// @throws IOException if the output cannot be written
    public static void emit(Program program, Path library, String target, Path output) throws IOException {
        try (var llvm = new Llvm(library, target)) {
            new WalaLlvm(llvm, program).compile();
            llvm.emit(Files.createDirectory(output).resolve("kernel.o"));
        }
    }

    private void compile() {
        for (var node : program.nodes()) {
            var method = node.getMethod();
            var parameters = new MemorySegment[method.getNumberOfParameters() + prefix];
            Arrays.fill(parameters, 0, prefix, llvm.ptr);
            for (int i = 0; i < method.getNumberOfParameters(); i++)
                parameters[i + prefix] = type(method.getParameterType(i));
            var function = llvm.function("helper." + node.getGraphNodeId(), llvm.i32, parameters);
            llvm.internal(function);
            functions.put(node, function);
        }
        var body = functions.get(program.entry());
        var entry = llvm.function("gb_managed_v1", llvm.i32, llvm.ptr, llvm.ptr, llvm.i32, llvm.i32, llvm.ptr);
        llvm.position(llvm.block(entry, "entry"));
        var state = storage.prepare();
        var x = llvm.param(entry, 2);
        var y = llvm.param(entry, 3);
        var result = llvm.param(entry, 4);
        if (managed == null) {
            llvm.ret(llvm.call(body, state, result, x, y));
            var direct = llvm.function("kernel", llvm.i32, llvm.i32, llvm.i32, llvm.ptr);
            llvm.position(llvm.block(direct, "entry"));
            llvm.ret(llvm.call(body, storage.prepare(), llvm.param(direct, 2), llvm.param(direct, 0), llvm.param(direct, 1)));
        } else {
            llvm.ret(llvm.call(body, state, result, llvm.param(entry, 0), llvm.param(entry, 1), x, y));
        }
        functions.forEach((node, function) -> new Method(node, function).emit());
    }

    private MemorySegment type(TypeReference type) {
        return type == TypeReference.IntArray ? llvm.ptr : integers.type(type);
    }

    private final class Method {
        private final CGNode node;
        private final MemorySegment function;
        private final SSACFG cfg;
        private final SymbolTable symbols;
        private final MemorySegment[] values;
        private final MemorySegment[] blocks;
        private final MemorySegment resultType;
        private final MemorySegment output;
        private final MemorySegment state;
        private final Map<Integer, Integer> roots = new HashMap<>();
        private MemorySegment frame;
        private MemorySegment callResult;

        Method(CGNode node, MemorySegment function) {
            this.node = node;
            this.function = function;
            var result = node.getMethod().getReturnType();
            resultType = result == TypeReference.Void ? null : integers.type(result);
            var ir = node.getIR();
            cfg = ir.getControlFlowGraph();
            symbols = ir.getSymbolTable();
            values = new MemorySegment[symbols.getMaxValueNumber() + 1];
            for (int i = 0; i < ir.getNumberOfParameters(); i++)
                values[ir.getParameter(i)] = llvm.param(function, i + prefix);
            state = llvm.param(function, 0);
            output = llvm.param(function, 1);
            blocks = new MemorySegment[cfg.getMaxNumber() + 1];
        }

        void emit() {
            var order = toList(DFS.iterateDiscoverTime(cfg, cfg.entry()));
            order.remove(cfg.exit());
            for (var block : order) blocks[block.getNumber()] = llvm.block(function, "b" + block.getNumber());
            // Each call loads its result before the next call. Allocate once, outside all loops.
            llvm.position(blocks[cfg.entry().getNumber()]);
            callResult = llvm.stackSlot(llvm.i64);
            if (managed != null) enterFrame();
            if (!node.getMethod().isClinit()) initialize(node.getMethod().getDeclaringClass());
            for (var block : order) {
                if (!block.isEntryBlock()) llvm.position(blocks[block.getNumber()]);
                if (managed != null) {
                    for (var phi : make(block.iteratePhis())) {
                        int number = phi.getDef();
                        if (llvm.typeOf(value(number)).equals(llvm.ptr)) managed.publish(frame, roots.get(number), value(number));
                    }
                }
                emit(block);
            }
        }

        private void enterFrame() {
            var ir = node.getIR();
            for (int i = 0; i < ir.getNumberOfParameters(); i++)
                if (ir.getParameterType(i) == TypeReference.IntArray) roots.put(ir.getParameter(i), roots.size());
            for (var op : make(ir.iterateAllInstructions()))
                if (op instanceof SSANewInstruction || op instanceof SSAPhiInstruction) roots.put(op.getDef(), roots.size());
            frame = managed.frame(llvm.param(function, 3), roots.size());
            for (int number : ir.getParameterValueNumbers())
                if (roots.containsKey(number)) managed.publish(frame, roots.get(number), value(number));
        }

        private void initialize(IClass owner) {
            var flag = storage.flag(state, owner);
            if (flag == null) return;
            var done = llvm.block(function, "started");
            var start = llvm.block(function, "initialize");
            llvm.branch(llvm.compare("ne", llvm.load(llvm.i8, flag), llvm.zero(llvm.i8)), done, start);
            llvm.position(start);
            // Reentry must skip the parents too, even when this class has no initializer of its own.
            llvm.store(llvm.constant(llvm.i8, 1), flag);
            for (var parent : Program.parents(owner)) initialize(parent);
            var initializer = program.initializer(owner);
            if (initializer != null) invoke(initializer, new MemorySegment[prefix]);
            llvm.branch(done);
            llvm.position(done);
        }

        private MemorySegment value(int number) {
            if (number <= 0) throw new IllegalArgumentException("Missing SSA operand");
            if (values[number] != null) return values[number];
            if (symbols.isNullConstant(number)) return llvm.zero(llvm.ptr);
            if (symbols.isIntegerConstant(number)) return llvm.constant(llvm.i32, symbols.getIntValue(number));
            if (symbols.isLongConstant(number)) return llvm.constant(llvm.i64, symbols.getLongValue(number));
            throw new IllegalArgumentException("Unsupported SSA value " + symbols.getValueString(number));
        }

        private void emit(ISSABasicBlock block) {
            for (var op : block) {
                try {
                    switch (op) {
                        case SSAPhiInstruction _, SSAGotoInstruction _ -> {}
                        case SSABinaryOpInstruction binary -> values[op.getDef()] = integers.binary(function,
                                binary.getOperator(), value(op.getUse(0)), value(op.getUse(1)));
                        case SSAUnaryOpInstruction _ -> {
                            var x = value(op.getUse(0));
                            values[op.getDef()] = llvm.binary("sub", llvm.constant(llvm.typeOf(x), 0), x);
                        }
                        case SSAComparisonInstruction cmp -> values[op.getDef()] =
                                integers.compare(cmp.getOperator(), value(op.getUse(0)), value(op.getUse(1)));
                        case SSAConversionInstruction cast -> values[op.getDef()] =
                                integers.convert(cast.getToType(), value(op.getUse(0)));
                        case SSAInvokeInstruction call when call.isStatic() && !(call instanceof SSAInvokeDynamicInstruction) ->
                                call(call);
                        case SSAGetInstruction get -> {
                            var field = program.field(get);
                            if (field.getDeclaringClass() != node.getMethod().getDeclaringClass())
                                initialize(field.getDeclaringClass());
                            values[get.getDef()] = llvm.load(type(field.getFieldTypeReference()), storage.address(state, field));
                        }
                        case SSAPutInstruction put -> llvm.store(value(put.getVal()), storage.address(state, program.field(put)));
                        case SSANewInstruction allocation -> {
                            int number = allocation.getDef();
                            values[number] = managed == null ? storage.allocate(state, node, allocation)
                                    : managed.allocate(function, llvm.param(function, 2), frame, value(allocation.getUse(0)));
                            if (managed != null) managed.publish(frame, roots.get(number), values[number]);
                        }
                        case SSAArrayLengthInstruction length ->
                                values[length.getDef()] = llvm.load(llvm.i32, data(length.getArrayRef()));
                        case SSAArrayLoadInstruction load -> values[load.getDef()] = llvm.load(llvm.i32, element(load));
                        case SSAArrayStoreInstruction store -> llvm.store(value(store.getValue()), element(store));
                        case SSAConditionalBranchInstruction branch -> {
                            var test = integers.condition(branch.getOperator(), value(op.getUse(0)), value(op.getUse(1)));
                            llvm.branch(test, edge(block, cfg.getBlockForInstruction(branch.getTarget())),
                                    edge(block, cfg.getBlockForInstruction(op.iIndex() + 1)));
                            return;
                        }
                        case SSASwitchInstruction select -> {
                            var pairs = select.getCasesAndLabels();
                            var table = llvm.switchOn(value(op.getUse(0)),
                                    edge(block, cfg.getBlockForInstruction(select.getDefault())), pairs.length / 2);
                            for (int i = 0; i < pairs.length; i += 2)
                                llvm.addCase(table, llvm.constant(llvm.i32, pairs[i]),
                                        edge(block, cfg.getBlockForInstruction(pairs[i + 1])));
                            return;
                        }
                        case SSAReturnInstruction result -> {
                            if (!result.returnsVoid()) {
                                var value = value(result.getResult());
                                if (!llvm.typeOf(value).equals(resultType)) throw new IllegalArgumentException("Wrong result width");
                                llvm.store(value, output);
                            }
                            llvm.ret(llvm.constant(llvm.i32, 0));
                            return;
                        }
                        default -> throw new IllegalArgumentException("Unsupported WALA operation " + op.toString(symbols));
                    }
                } catch (IllegalArgumentException error) {
                    throw KernelStorage.unsupported(node, op, error);
                }
            }
            llvm.branch(edge(block, cfg.getNormalSuccessors(block).iterator().next()));
        }

        // Create phis on the first incoming edge. Each later edge, including a back edge, adds its own value.
        private MemorySegment edge(ISSABasicBlock from, ISSABasicBlock to) {
            var target = blocks[to.getNumber()];
            var phis = to.iteratePhis();
            if (phis.hasNext()) {
                int index = toList(cfg.getPredNodes(to)).indexOf(from);
                var source = llvm.insertionBlock();
                llvm.position(target);
                for (var phi : make(phis)) {
                    var input = value(phi.getUse(index));
                    int result = phi.getDef();
                    if (values[result] == null) values[result] = llvm.phi(llvm.typeOf(input));
                    llvm.incoming(values[result], input, source);
                }
                llvm.position(source);
            }
            return target;
        }

        private MemorySegment data(int number) {
            var array = value(number);
            llvm.require(function, llvm.compare("ne", array, llvm.zero(llvm.ptr)), 6);
            return managed == null ? array : managed.data(array);
        }

        private MemorySegment element(SSAArrayReferenceInstruction access) {
            if (access.getElementType() != TypeReference.Int)
                throw new IllegalArgumentException("Unsupported array element " + access.getElementType());
            var data = data(access.getArrayRef());
            var index = value(access.getIndex());
            llvm.require(function, llvm.compare("ult", index, llvm.load(llvm.i32, data)), 3);
            var offset = llvm.binary("add", llvm.cast("zext", index, llvm.i64), llvm.constant(llvm.i64, 1));
            return llvm.address(llvm.i32, data, offset);
        }

        private void call(SSAInvokeInstruction call) {
            var target = program.target(node, call);
            var caller = node.getMethod().getDeclaringClass();
            var callee = target.getMethod();
            var owner = callee.getDeclaringClass();
            if (owner != caller && (callee.isPrivate() || (!callee.isPublic() || !owner.isPublic())
                    && !Objects.equals(owner.getName().getPackage(), caller.getName().getPackage())))
                throw new IllegalArgumentException("Inaccessible static call " + callee.getSignature());
            var args = new MemorySegment[call.getNumberOfUses() + prefix];
            for (int i = 0; i < call.getNumberOfUses(); i++) args[i + prefix] = value(call.getUse(i));
            invoke(target, args);
            if (callee.getReturnType() != TypeReference.Void)
                values[call.getReturnValue(0)] = llvm.load(integers.type(callee.getReturnType()), callResult);
        }

        private void invoke(CGNode target, MemorySegment[] args) {
            args[0] = state;
            args[1] = callResult;
            if (managed != null) {
                args[2] = llvm.param(function, 2);
                args[3] = frame;
            }
            var status = llvm.call(functions.get(target), args);
            var success = llvm.block(function, "returned");
            var failure = llvm.block(function, "failed");
            llvm.branch(llvm.compare("eq", status, llvm.constant(llvm.i32, 0)), success, failure);
            llvm.position(failure);
            llvm.ret(status);
            llvm.position(success);
        }
    }
}
