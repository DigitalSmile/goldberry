package dev.goldberry.compiler.llvm;

import static com.ibm.wala.util.collections.Iterator2Collection.toList;
import static com.ibm.wala.util.collections.Iterator2Iterable.make;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ipa.callgraph.CallGraph;
import com.ibm.wala.ssa.ISSABasicBlock;
import com.ibm.wala.ssa.SSABinaryOpInstruction;
import com.ibm.wala.ssa.SSACFG;
import com.ibm.wala.ssa.SSAComparisonInstruction;
import com.ibm.wala.ssa.SSAConditionalBranchInstruction;
import com.ibm.wala.ssa.SSAConversionInstruction;
import com.ibm.wala.ssa.SSAGotoInstruction;
import com.ibm.wala.ssa.SSAInvokeDynamicInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSAPhiInstruction;
import com.ibm.wala.ssa.SSAReturnInstruction;
import com.ibm.wala.ssa.SSASwitchInstruction;
import com.ibm.wala.ssa.SSAUnaryOpInstruction;
import com.ibm.wala.ssa.SymbolTable;
import com.ibm.wala.util.graph.traverse.DFS;

/// Emits WALA's application call graph directly into one LLVM module.
public final class WalaLlvm {
    private final Llvm llvm;
    private final JavaIntegers integers;
    private final CallGraph graph;
    private final Map<CGNode, MemorySegment> functions = new LinkedHashMap<>();

    private WalaLlvm(Llvm llvm, CallGraph graph) {
        this.llvm = llvm;
        this.integers = new JavaIntegers(llvm);
        this.graph = graph;
    }

    /// Writes a self-contained object to a new directory. The exported function
    /// `int kernel(int x, int y, int *result)` writes its result only on success.
    /// It returns zero on success or two for integer division by zero.
    ///
    /// @param graph WALA application graph with one static `(II)I` entry
    /// @param library path to the LLVM 21 shared library
    /// @param target destination architecture and platform
    /// @param output new directory for `kernel.o`
    /// @throws IOException if the output cannot be written
    public static void emit(CallGraph graph, Path library, String target, Path output) throws IOException {
        try (var llvm = new Llvm(library, target)) {
            new WalaLlvm(llvm, graph).compile();
            llvm.emit(Files.createDirectory(output).resolve("kernel.o"));
        }
    }

    private void compile() {
        var entry = graph.getEntrypointNodes().iterator().next();
        for (var node : make(DFS.iterateDiscoverTime(graph, entry))) {
            var method = node.getMethod();
            var owner = method.getDeclaringClass();
            if (!method.isStatic() || method.isNative() || method.isSynchronized() || method.hasExceptionHandler())
                throw new IllegalArgumentException("Unsupported method " + method.getSignature());
            for (var type = owner; type != null; type = type.getSuperclass()) {
                if (type.getClassInitializer() != null)
                    throw new IllegalArgumentException("Unsupported class initialization for " + type.getName());
            }
            if (owner.getAllImplementedInterfaces().stream().anyMatch(type -> type.getClassInitializer() != null))
                throw new IllegalArgumentException("Unsupported interface initialization for " + owner.getName());
            var parameters = new MemorySegment[method.getNumberOfParameters() + 1];
            for (int i = 0; i < method.getNumberOfParameters(); i++)
                parameters[i] = integers.type(method.getParameterType(i));
            parameters[method.getNumberOfParameters()] = llvm.ptr;
            var name = node == entry ? "kernel" : "helper." + node.getGraphNodeId();
            var function = llvm.function(name, llvm.i32, parameters);
            if (node != entry) llvm.internal(function);
            functions.put(node, function);
        }
        functions.forEach((node, function) -> new Method(node, function).emit());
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
        private MemorySegment callResult;

        Method(CGNode node, MemorySegment function) {
            this.node = node;
            this.function = function;
            resultType = integers.type(node.getMethod().getReturnType());
            var ir = node.getIR();
            cfg = ir.getControlFlowGraph();
            symbols = ir.getSymbolTable();
            values = new MemorySegment[symbols.getMaxValueNumber() + 1];
            for (int i = 0; i < ir.getNumberOfParameters(); i++) values[ir.getParameter(i)] = llvm.param(function, i);
            output = llvm.param(function, ir.getNumberOfParameters());
            blocks = new MemorySegment[cfg.getMaxNumber() + 1];
        }

        void emit() {
            var order = toList(DFS.iterateDiscoverTime(cfg, cfg.entry()));
            order.remove(cfg.exit());
            for (var block : order) blocks[block.getNumber()] = llvm.block(function, "b" + block.getNumber());
            // Each call loads its result before the next call. Allocate once, outside all loops.
            llvm.position(blocks[cfg.entry().getNumber()]);
            callResult = llvm.stackSlot(llvm.i64);
            for (var block : order) {
                llvm.position(blocks[block.getNumber()]);
                emit(block);
            }
        }

        private MemorySegment value(int number) {
            if (number <= 0) throw new IllegalArgumentException("Missing SSA operand");
            if (values[number] != null) return values[number];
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
                                values[op.getDef()] = call(call);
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
                            var value = value(result.getResult());
                            if (!llvm.typeOf(value).equals(resultType)) throw new IllegalArgumentException("Wrong result width");
                            llvm.store(value, output);
                            llvm.ret(llvm.constant(llvm.i32, 0));
                            return;
                        }
                        default -> throw new IllegalArgumentException("Unsupported WALA operation " + op.toString(symbols));
                    }
                } catch (IllegalArgumentException error) {
                    throw new IllegalArgumentException(node.getMethod().getSignature() + " at bytecode "
                            + cfg.getProgramCounter(op.iIndex()) + ": " + error.getMessage(), error);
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

        private MemorySegment call(SSAInvokeInstruction call) {
            var targets = graph.getPossibleTargets(node, call.getCallSite());
            if (targets.size() != 1) throw new IllegalArgumentException("Unresolved static call " + call.getDeclaredTarget());
            var target = targets.iterator().next();
            var caller = node.getMethod().getDeclaringClass();
            var callee = target.getMethod();
            var owner = callee.getDeclaringClass();
            if (owner != caller && (callee.isPrivate() || (!callee.isPublic() || !owner.isPublic())
                    && !Objects.equals(owner.getName().getPackage(), caller.getName().getPackage())))
                throw new IllegalArgumentException("Inaccessible static call " + callee.getSignature());
            var args = new MemorySegment[call.getNumberOfUses() + 1];
            for (int i = 0; i < call.getNumberOfUses(); i++) args[i] = value(call.getUse(i));
            args[call.getNumberOfUses()] = callResult;
            var status = llvm.call(functions.get(target), args);
            var success = llvm.block(function, "returned");
            var failure = llvm.block(function, "failed");
            llvm.branch(llvm.compare("eq", status, llvm.constant(llvm.i32, 0)), success, failure);
            llvm.position(failure);
            llvm.ret(status);
            llvm.position(success);
            return llvm.load(integers.type(callee.getReturnType()), callResult);
        }
    }
}
