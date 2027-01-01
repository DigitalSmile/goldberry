package dev.goldberry.compiler.llvm;

import static com.ibm.wala.util.collections.Iterator2Collection.toList;
import static com.ibm.wala.util.collections.Iterator2Iterable.make;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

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
import com.ibm.wala.ssa.SSAFieldAccessInstruction;
import com.ibm.wala.ssa.SSAGetCaughtExceptionInstruction;
import com.ibm.wala.ssa.SSAGetInstruction;
import com.ibm.wala.ssa.SSAGotoInstruction;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSAInvokeDynamicInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAPhiInstruction;
import com.ibm.wala.ssa.SSAPutInstruction;
import com.ibm.wala.ssa.SSAReturnInstruction;
import com.ibm.wala.ssa.SSASwitchInstruction;
import com.ibm.wala.ssa.SSAThrowInstruction;
import com.ibm.wala.ssa.SSAUnaryOpInstruction;
import com.ibm.wala.ssa.SymbolTable;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.wala.ExceptionHandlers;
import dev.goldberry.compiler.wala.LiveReferences;
import dev.goldberry.compiler.wala.Program;

/// Emits WALA's application call graph directly into one LLVM module.
public final class WalaLlvm {
    private final Llvm llvm;
    private final JavaIntegers integers;
    private final Program program;
    private final KernelStorage storage;
    private final ManagedHeap managed;
    private final boolean catches;
    private final int prefix;
    private final Map<CGNode, MemorySegment> functions = new LinkedHashMap<>();

    private WalaLlvm(Llvm llvm, Program program) {
        this.llvm = llvm;
        this.integers = new JavaIntegers(llvm);
        this.program = program;
        this.storage = new KernelStorage(llvm, program);
        this.managed = storage.heap;
        catches = program.nodes().stream().anyMatch(node -> node.getMethod().hasExceptionHandler());
        // The hidden arguments are state, output, then heap, frame and pending exception when needed.
        this.prefix = managed == null ? 2 : catches ? 5 : 4;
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
        var x = llvm.param(entry, 2);
        var y = llvm.param(entry, 3);
        var result = llvm.param(entry, 4);
        if (managed == null) {
            llvm.ret(llvm.call(body, storage.prepare(), result, x, y));
            var direct = llvm.function("kernel", llvm.i32, llvm.i32, llvm.i32, llvm.ptr);
            llvm.position(llvm.block(direct, "entry"));
            llvm.ret(llvm.call(body, storage.prepare(), llvm.param(direct, 2), llvm.param(direct, 0), llvm.param(direct, 1)));
        } else {
            var heap = llvm.param(entry, 0);
            var parent = llvm.param(entry, 1);
            var state = storage.attach(entry, heap, parent);
            if (catches) {
                var pending = llvm.stackSlot(llvm.ptr);
                llvm.store(llvm.zero(llvm.ptr), pending);
                parent = managed.frame(parent, pending, 1);
                llvm.ret(llvm.call(body, state, result, heap, parent, pending, x, y));
            } else {
                llvm.ret(llvm.call(body, state, result, heap, parent, x, y));
            }
        }
        functions.forEach((node, function) -> new Method(node, function).emit());
    }

    private MemorySegment type(TypeReference type) {
        return storage.reference(type) ? llvm.ptr : integers.type(type);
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
        private final MemorySegment pending;
        private final ExceptionHandlers handlers;
        private final ArrayDeque<ISSABasicBlock> work = new ArrayDeque<>();
        private LiveReferences roots;
        private MemorySegment frame;
        private MemorySegment callResult;

        Method(CGNode node, MemorySegment function) {
            this.node = node;
            this.function = function;
            var result = node.getMethod().getReturnType();
            resultType = result == TypeReference.Void ? null : type(result);
            var ir = node.getIR();
            cfg = ir.getControlFlowGraph();
            symbols = ir.getSymbolTable();
            values = new MemorySegment[symbols.getMaxValueNumber() + 1];
            for (int i = 0; i < ir.getNumberOfParameters(); i++)
                values[ir.getParameter(i)] = llvm.param(function, i + prefix);
            state = llvm.param(function, 0);
            output = llvm.param(function, 1);
            pending = catches ? llvm.param(function, 4) : null;
            handlers = node.getMethod().hasExceptionHandler() ? new ExceptionHandlers(node) : null;
            blocks = new MemorySegment[cfg.getMaxNumber() + 1];
        }

        void emit() {
            // Each call loads its result before the next call. Allocate once, outside all loops.
            llvm.position(target(cfg.entry()));
            callResult = llvm.stackSlot(llvm.i64);
            if (managed != null) {
                roots = new LiveReferences(node);
                frame = managed.frame(llvm.param(function, 3), roots.capacity());
                managed.publish(frame, roots.atEntry(), this::value);
            }
            if (!node.getMethod().isClinit()) initialize(node.getMethod().getDeclaringClass(), llvm::ret);
            while (!work.isEmpty()) {
                var block = work.remove();
                if (!block.isEntryBlock()) llvm.position(blocks[block.getNumber()]);
                emit(block);
            }
        }

        // A catch block is reachable only if some emitted failure actually selects it.
        private MemorySegment target(ISSABasicBlock block) {
            int index = block.getNumber();
            if (blocks[index] == null) {
                blocks[index] = llvm.block(function, "b" + index);
                work.add(block);
            }
            return blocks[index];
        }

        private void initialize(IClass owner, Consumer<MemorySegment> failure) {
            var flag = storage.flag(state, owner);
            if (flag == null) return;
            var done = llvm.block(function, "started");
            var start = llvm.block(function, "initialize");
            var phase = llvm.load(llvm.i8, flag);
            if (managed != null)
                llvm.require(function, llvm.compare("ne", phase, llvm.constant(llvm.i8, 2)), () -> failure.accept(implicit(8)));
            llvm.branch(llvm.compare("ne", phase, llvm.zero(llvm.i8)), done, start);
            llvm.position(start);
            // Reentry must skip the parents too, even when this class has no initializer of its own.
            llvm.store(llvm.constant(llvm.i8, 1), flag);
            Consumer<MemorySegment> failed = status -> {
                llvm.store(llvm.constant(llvm.i8, 2), flag);
                failure.accept(status);
            };
            for (var parent : Program.parents(owner)) initialize(parent, failed);
            var initializer = program.initializer(owner);
            if (initializer != null) invoke(initializer, new MemorySegment[prefix], status -> {
                if (managed != null) {
                    // Errors propagate unchanged. A non-Error becomes ExceptionInInitializerError.
                    var error = llvm.binary("or", llvm.compare("eq", status, llvm.constant(llvm.i32, 5)),
                            llvm.compare("uge", status, llvm.constant(llvm.i32, 7)));
                    llvm.require(function, error, () -> failed.accept(implicit(7)));
                }
                failed.accept(status);
            });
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
                        case SSAGetCaughtExceptionInstruction caught -> {
                            values[caught.getDef()] = llvm.load(llvm.ptr, pending);
                            llvm.store(llvm.zero(llvm.ptr), pending);
                        }
                        case SSAThrowInstruction thrown -> {
                            var object = value(thrown.getUse(0));
                            llvm.require(function, llvm.compare("ne", object, llvm.zero(llvm.ptr)), () -> fail(thrown, 6));
                            dispatch(thrown, raise(object));
                            return;
                        }
                        case SSABinaryOpInstruction binary -> values[op.getDef()] = integers.binary(function,
                                binary.getOperator(), value(op.getUse(0)), value(op.getUse(1)), status -> fail(binary, status));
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
                        case SSAInvokeInstruction call when call.isSpecial() && call.getDeclaredTarget().isInit()
                                && call.getNumberOfUses() == 1
                                && ExceptionHandlers.status(call.getDeclaredTarget().getDeclaringClass()) != 0 -> {
                            // The supported no-argument throwable constructors are complete at allocation.
                        }
                        case SSAGetInstruction get -> {
                            var address = fieldAddress(get);
                            values[get.getDef()] = llvm.load(type(get.getDeclaredFieldType()), address);
                        }
                        case SSAPutInstruction put -> llvm.store(value(put.getVal()), fieldAddress(put));
                        case SSANewInstruction allocation -> {
                            if (managed != null) managed.publish(frame, roots.across(allocation), this::value);
                            values[allocation.getDef()] = allocate(allocation);
                        }
                        case SSAArrayLengthInstruction length ->
                                values[length.getDef()] = llvm.load(llvm.i32, data(length, length.getArrayRef()));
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
            var target = target(to);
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

        private MemorySegment fieldAddress(SSAFieldAccessInstruction access) {
            var field = program.field(access);
            if (field.getDeclaringClass() != node.getMethod().getDeclaringClass()) {
                if (managed != null) managed.publish(frame, roots.across(access), this::value);
                initialize(field.getDeclaringClass(), status -> dispatch(access, status, 5, 7, 8));
            }
            return storage.address(state, field);
        }

        private MemorySegment allocate(SSANewInstruction allocation) {
            if (managed == null) return storage.allocate(state, node, allocation);
            int kind = ExceptionHandlers.status(allocation.getConcreteType());
            if (kind == 0)
                return managed.allocate(function, llvm.param(function, 2), frame, value(allocation.getUse(0)),
                        status -> fail(allocation, status));
            return managed.construct(function, llvm.param(function, 2), frame, kind, () -> fail(allocation, 5));
        }

        private MemorySegment data(SSAInstruction op, int number) {
            var array = value(number);
            if (!(node.getDU().getDef(number) instanceof SSANewInstruction))
                llvm.require(function, llvm.compare("ne", array, llvm.zero(llvm.ptr)), () -> fail(op, 6));
            return managed == null ? array : managed.data(array);
        }

        private MemorySegment element(SSAArrayReferenceInstruction access) {
            if (access.getElementType() != TypeReference.Int)
                throw new IllegalArgumentException("Unsupported array element " + access.getElementType());
            var data = data(access, access.getArrayRef());
            var index = value(access.getIndex());
            llvm.require(function, llvm.compare("ult", index, llvm.load(llvm.i32, data)), () -> fail(access, 3));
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
            if (managed != null) managed.publish(frame, roots.across(call), this::value);
            invoke(target, args, status -> dispatch(call, status));
            if (callee.getReturnType() != TypeReference.Void)
                values[call.getReturnValue(0)] = llvm.load(type(callee.getReturnType()), callResult);
        }

        private void invoke(CGNode target, MemorySegment[] args, Consumer<MemorySegment> failure) {
            args[0] = state;
            args[1] = callResult;
            if (managed != null) {
                args[2] = llvm.param(function, 2);
                args[3] = frame;
                if (catches) args[4] = pending;
            }
            var status = llvm.call(functions.get(target), args);
            llvm.require(function, llvm.compare("eq", status, llvm.zero(llvm.i32)), () -> failure.accept(status));
        }

        private MemorySegment raise(MemorySegment object) {
            if (catches) llvm.store(object, pending);
            return llvm.load(llvm.i32, managed.data(object));
        }

        private MemorySegment implicit(int status) {
            var code = llvm.constant(llvm.i32, status);
            if (!catches) return code;
            return raise(managed.exception(llvm.param(function, 2), frame, code));
        }

        private void fail(SSAInstruction op, int status) {
            if (catches) managed.publish(frame, roots.across(op), this::value);
            dispatch(op, implicit(status), status, 5);
        }

        private void dispatch(SSAInstruction op, MemorySegment status, int... possible) {
            if (handlers != null) {
                var unhandled = llvm.block(function, "unhandled");
                var codes = possible.length == 0 ? new int[]{2, 3, 4, 5, 6, 7, 8}
                        : Arrays.stream(possible).distinct().toArray();
                var table = llvm.switchOn(status, unhandled, codes.length);
                var from = cfg.getBlockForInstruction(op.iIndex());
                for (int code : codes) {
                    var handler = handlers.handler(op, code);
                    if (handler != null)
                        llvm.addCase(table, llvm.constant(llvm.i32, code), edge(from, handler));
                }
                llvm.position(unhandled);
            }
            llvm.ret(status);
        }
    }
}
