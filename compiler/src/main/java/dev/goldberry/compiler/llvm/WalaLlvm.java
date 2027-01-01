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
import com.ibm.wala.ssa.SSACheckCastInstruction;
import com.ibm.wala.ssa.SSAComparisonInstruction;
import com.ibm.wala.ssa.SSAConditionalBranchInstruction;
import com.ibm.wala.ssa.SSAConversionInstruction;
import com.ibm.wala.ssa.SSAFieldAccessInstruction;
import com.ibm.wala.ssa.SSAGetCaughtExceptionInstruction;
import com.ibm.wala.ssa.SSAGetInstruction;
import com.ibm.wala.ssa.SSAGotoInstruction;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSAInstanceofInstruction;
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
import dev.goldberry.compiler.wala.ProtectedFields;

/// Emits WALA's application call graph directly into one LLVM module.
public final class WalaLlvm {
    private final Llvm llvm;
    private final JavaIntegers integers;
    private final Program program;
    private final KernelStorage storage;
    private final ManagedHeap managed;
    private final Throwables exceptions;
    // Hidden arguments are state, output, heap, frame, pending throwable and caller trace.
    private static final int PREFIX = 6;
    private final Map<CGNode, MemorySegment> functions = new LinkedHashMap<>();

    private WalaLlvm(Llvm llvm, Program program) {
        this.llvm = llvm;
        this.integers = new JavaIntegers(llvm);
        this.program = program;
        this.storage = new KernelStorage(llvm, program);
        this.managed = storage.heap;
        exceptions = new Throwables(llvm, managed, storage.types);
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
            var parameters = new MemorySegment[method.getNumberOfParameters() + PREFIX];
            Arrays.fill(parameters, 0, PREFIX, llvm.ptr);
            for (int i = 0; i < method.getNumberOfParameters(); i++)
                parameters[i + PREFIX] = type(method.getParameterType(i));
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
        var heap = llvm.param(entry, 0);
        var parent = llvm.param(entry, 1);
        var none = llvm.zero(llvm.ptr);
        if (managed == null) {
            exceptions.report(entry, heap, parent, 0, none);
            llvm.ret(llvm.call(body, storage.prepare(), result, heap, parent, none, none, x, y));
            var direct = llvm.function("kernel", llvm.i32, llvm.i32, llvm.i32, llvm.ptr);
            llvm.position(llvm.block(direct, "entry"));
            llvm.ret(llvm.call(body, storage.prepare(), llvm.param(direct, 2), none, none, none, none,
                    llvm.param(direct, 0), llvm.param(direct, 1)));
        } else {
            llvm.call(exceptions.pending, heap, llvm.zero(llvm.ptr));
            var state = storage.attach(entry, heap, parent);
            var pending = llvm.stackSlot(llvm.ptr);
            llvm.store(llvm.zero(llvm.ptr), pending);
            parent = managed.frame(parent, pending, 1);
            var status = llvm.call(body, state, result, heap, parent, pending, llvm.zero(llvm.ptr), x, y);
            llvm.call(exceptions.pending, heap, llvm.load(llvm.ptr, pending));
            var custom = llvm.constant(llvm.i32, 12);
            llvm.ret(llvm.select(llvm.compare("ugt", status, custom), custom, status));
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
        private final boolean accessor;
        private final ArrayDeque<ISSABasicBlock> work = new ArrayDeque<>();
        private LiveReferences roots;
        private MemorySegment frame;
        private MemorySegment trace;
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
                values[ir.getParameter(i)] = llvm.param(function, i + PREFIX);
            state = llvm.param(function, 0);
            output = llvm.param(function, 1);
            pending = llvm.param(function, 4);
            handlers = node.getMethod().hasExceptionHandler()
                    ? new ExceptionHandlers(node, storage.types, program.graph()) : null;
            accessor = ProtectedFields.isAccessor(node.getMethod());
            blocks = new MemorySegment[cfg.getMaxNumber() + 1];
        }

        void emit() {
            // Each call loads its result before the next call. Allocate once, outside all loops.
            llvm.position(target(cfg.entry()));
            callResult = llvm.stackSlot(llvm.i64);
            trace = llvm.param(function, 5);
            frame = llvm.param(function, 3);
            if (managed != null) {
                roots = new LiveReferences(node);
                frame = managed.frame(llvm.param(function, 3), roots.capacity());
                managed.publish(frame, roots.atEntry(), this::value);
            }
            if (node.getMethod().isStatic() && !node.getMethod().isClinit() && !accessor)
                initialize(node.getMethod().getDeclaringClass(), llvm::ret);
            // Failed initialization occurs at the caller, before the requested method starts.
            if (!accessor) trace = exceptions.enter(node.getMethod(), trace);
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
            if (initializer != null) invoke(initializer, new MemorySegment[PREFIX], status -> {
                if (managed != null) {
                    // Errors propagate unchanged. A non-Error becomes ExceptionInInitializerError.
                    llvm.require(function, matches(status, TypeReference.JavaLangError), () -> {
                        var cause = llvm.load(llvm.ptr, pending);
                        var wrapped = implicit(7);
                        llvm.call(exceptions.setCause, llvm.load(llvm.ptr, pending), cause);
                        failed.accept(wrapped);
                    });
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
            if (symbols.isStringConstant(number)) return llvm.literal(symbols.getStringValue(number));
            if (symbols.isIntegerConstant(number)) return llvm.constant(llvm.i32, symbols.getIntValue(number));
            if (symbols.isBooleanConstant(number)) return llvm.constant(llvm.i32, symbols.isTrue(number) ? 1 : 0);
            if (symbols.isLongConstant(number)) return llvm.constant(llvm.i64, symbols.getLongValue(number));
            throw new IllegalArgumentException("Unsupported SSA value " + symbols.getValueString(number));
        }

        private void emit(ISSABasicBlock block) {
            for (var op : block) {
                try {
                    if (!accessor && op.iIndex() >= 0)
                        exceptions.line(trace, node.getMethod().getLineNumber(cfg.getProgramCounter(op.iIndex())));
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
                        case SSAInvokeInstruction call when !(call instanceof SSAInvokeDynamicInstruction) ->
                                call(call);
                        case SSAInstanceofInstruction test -> values[test.getDef()] =
                                llvm.cast("zext", instance(test.getRef(), test.getCheckedType(), false), llvm.i32);
                        case SSACheckCastInstruction cast -> {
                            var object = value(cast.getVal());
                            for (var type : cast.getDeclaredResultTypes())
                                llvm.require(function, instance(cast.getVal(), type, true), () -> fail(cast, 11));
                            values[cast.getDef()] = object;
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
                        case SSAArrayLoadInstruction load -> values[load.getDef()] =
                                llvm.load(load.typeIsPrimitive() ? llvm.i32 : llvm.ptr, element(load));
                        case SSAArrayStoreInstruction store -> {
                            if (!store.typeIsPrimitive()) throw new IllegalArgumentException("Unsupported reference array store");
                            llvm.store(value(store.getValue()), element(store));
                        }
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
            if (!access.isStatic()) {
                var object = value(access.getRef());
                llvm.require(function, llvm.compare("ne", object, llvm.zero(llvm.ptr)), () -> fail(access, 6));
                return exceptions.address(object, field);
            }
            if (field.getDeclaringClass() != node.getMethod().getDeclaringClass()) {
                if (managed != null) managed.publish(frame, roots.across(access), this::value);
                initialize(field.getDeclaringClass(), status -> dispatch(access, status, storage.types.matching(TypeReference.JavaLangError)));
            }
            return storage.address(state, field);
        }

        private MemorySegment allocate(SSANewInstruction allocation) {
            if (managed == null) return storage.allocate(state, node, allocation);
            int kind = storage.types.status(allocation.getConcreteType());
            if (kind == 0)
                return managed.allocate(function, llvm.param(function, 2), frame, value(allocation.getUse(0)),
                        status -> fail(allocation, status));
            initialize(storage.types.type(kind), status -> dispatch(allocation, status, storage.types.matching(TypeReference.JavaLangError)));
            var object = exceptions.create(llvm.param(function, 2), frame, kind, trace);
            llvm.require(function, llvm.compare("ne", object, llvm.zero(llvm.ptr)), () -> fail(allocation, 5));
            return object;
        }

        private MemorySegment data(SSAInstruction op, int number) {
            var array = value(number);
            if (!(node.getDU().getDef(number) instanceof SSANewInstruction))
                llvm.require(function, llvm.compare("ne", array, llvm.zero(llvm.ptr)), () -> fail(op, 6));
            return managed == null ? array : managed.data(array);
        }

        private MemorySegment element(SSAArrayReferenceInstruction access) {
            if (access.typeIsPrimitive() && access.getElementType() != TypeReference.Int)
                throw new IllegalArgumentException("Unsupported array element " + access.getElementType());
            var data = data(access, access.getArrayRef());
            var index = value(access.getIndex());
            llvm.require(function, llvm.compare("ult", index, llvm.load(llvm.i32, data)), () -> fail(access, 3));
            if (!access.typeIsPrimitive()) return managed.slot(value(access.getArrayRef()), llvm.cast("zext", index, llvm.i64));
            var offset = llvm.binary("add", llvm.cast("zext", index, llvm.i64), llvm.constant(llvm.i64, 1));
            return llvm.address(llvm.i32, data, offset);
        }

        private void call(SSAInvokeInstruction call) {
            if (managed != null) managed.publish(frame, roots.across(call), this::value);
            if (!call.isStatic()) {
                var receiver = value(call.getReceiver());
                if (!call.getDeclaredTarget().isInit())
                    llvm.require(function, llvm.compare("ne", receiver, llvm.zero(llvm.ptr)), () -> fail(call, 6));
                var resolved = program.graph().getClassHierarchy().resolveMethod(call.getDeclaredTarget());
                if (call.isDispatch() && storage.types.isThrowable(call.getDeclaredTarget().getDeclaringClass())
                        && !program.graph().getPossibleTargets(node, call.getCallSite()).isEmpty()) {
                    virtualCall(call, receiver);
                    return;
                }
                if (resolved != null && !Program.application(resolved.getDeclaringClass())) {
                    var result = libraryCall(call, receiver);
                    if (call.getNumberOfReturnValues() != 0) values[call.getReturnValue(0)] = result;
                    return;
                }
            }
            applicationCall(call, program.target(node, call));
            if (call.getNumberOfReturnValues() != 0)
                values[call.getReturnValue(0)] = llvm.load(type(call.getDeclaredResultType()), callResult);
        }

        private void applicationCall(SSAInvokeInstruction call, CGNode target) {
            var caller = node.getMethod().getDeclaringClass();
            var callee = target.getMethod();
            var owner = callee.getDeclaringClass();
            if (!Program.accessible(owner, caller, callee.isPublic(), callee.isPrivate()))
                throw new IllegalArgumentException("Inaccessible application call " + callee.getSignature());
            var args = new MemorySegment[call.getNumberOfUses() + PREFIX];
            for (int i = 0; i < call.getNumberOfUses(); i++) args[i + PREFIX] = value(call.getUse(i));
            invoke(target, args, status -> {
                if (ProtectedFields.isAccessor(callee)) dispatch(call, status, storage.types.matching(TypeReference.JavaLangError));
                else dispatch(call, status);
            });
        }

        private void virtualCall(SSAInvokeInstruction call, MemorySegment receiver) {
            var declared = call.getDeclaredTarget();
            var hierarchy = program.graph().getClassHierarchy();
            var targets = program.graph().getPossibleTargets(node, call.getCallSite());
            var branches = new LinkedHashMap<CGNode, MemorySegment>();
            var fallback = llvm.block(function, "inherited");
            var done = llvm.block(function, "dispatched");
            var codes = storage.types.matching(declared.getDeclaringClass());
            var table = llvm.switchOn(llvm.call(exceptions.kind, receiver), fallback, codes.length);
            boolean inherited = false;
            for (int code : codes) {
                var resolved = hierarchy.resolveMethod(storage.types.type(code), declared.getSelector());
                if (!Program.application(resolved.getDeclaringClass())) {
                    inherited = true;
                    continue;
                }
                var target = targets.stream().filter(t -> t.getMethod().equals(resolved)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Unresolved override " + resolved));
                var branch = branches.computeIfAbsent(target, _ -> llvm.block(function, "override"));
                llvm.addCase(table, llvm.constant(llvm.i32, code), branch);
            }
            for (var branch : branches.entrySet()) {
                llvm.position(branch.getValue());
                applicationCall(call, branch.getKey());
                llvm.branch(done);
            }
            llvm.position(fallback);
            if (inherited) {
                var result = libraryCall(call, receiver);
                if (call.getNumberOfReturnValues() != 0) llvm.store(result, callResult);
                llvm.branch(done);
            } else {
                fail(call, 11);
            }
            llvm.position(done);
            if (call.getNumberOfReturnValues() != 0)
                values[call.getReturnValue(0)] = llvm.load(type(call.getDeclaredResultType()), callResult);
        }

        private MemorySegment libraryCall(SSAInvokeInstruction call, MemorySegment receiver) {
            var target = call.getDeclaredTarget();
            var selector = target.getSelector().toString();
            var owner = target.getDeclaringClass();
            if (owner.getName().toString().equals("Ljava/lang/StackTraceElement"))
                return exceptions.stackElement(receiver, selector);
            if (owner.getName().equals(TypeReference.JavaLangString.getName())) {
                if (selector.equals("length()I")) return llvm.call(exceptions.length, receiver);
                if (selector.equals("equals(Ljava/lang/Object;)Z")) {
                    int argument = call.getUse(1);
                    if (!roots.text(argument)) return llvm.zero(llvm.i32);
                    return llvm.call(exceptions.equals, receiver, value(argument));
                }
            }
            if (!storage.types.isThrowable(owner))
                throw new IllegalArgumentException("Unsupported library call " + target);
            if (target.isInit() && owner.getName().equals(TypeReference.JavaLangExceptionInInitializerError.getName())) {
                var cause = selector.equals("<init>(Ljava/lang/Throwable;)V") ? value(call.getUse(1)) : llvm.zero(llvm.ptr);
                llvm.call(exceptions.setCause, receiver, cause);
                if (selector.equals("<init>(Ljava/lang/Throwable;)V")) return receiver;
            }
            return switch (selector) {
                case "<init>()V" -> receiver;
                case "<init>(Ljava/lang/String;)V" ->
                        llvm.call(exceptions.setMessage, receiver, value(call.getUse(1)));
                case "<init>(Ljava/lang/Throwable;)V" -> {
                    var result = llvm.call(exceptions.fromCause, llvm.param(function, 2), frame, receiver, value(call.getUse(1)));
                    check(call, result, 5);
                    yield result;
                }
                case "<init>(Ljava/lang/String;Ljava/lang/Throwable;)V" -> {
                    llvm.call(exceptions.setMessage, receiver, value(call.getUse(1)));
                    yield llvm.call(exceptions.setCause, receiver, value(call.getUse(2)));
                }
                case "<init>(Ljava/lang/String;Ljava/lang/Throwable;ZZ)V" ->
                        llvm.call(exceptions.init, receiver, value(call.getUse(1)), value(call.getUse(2)),
                                value(call.getUse(3)), value(call.getUse(4)));
                case "getMessage()Ljava/lang/String;", "getLocalizedMessage()Ljava/lang/String;" ->
                        llvm.call(exceptions.message, receiver);
                case "getCause()Ljava/lang/Throwable;", "getException()Ljava/lang/Throwable;" ->
                        llvm.call(exceptions.cause, receiver);
                case "initCause(Ljava/lang/Throwable;)Ljava/lang/Throwable;" -> {
                    var result = llvm.call(exceptions.initCause, receiver, value(call.getUse(1)));
                    check(call, result, 9, 10);
                    yield receiver;
                }
                case "addSuppressed(Ljava/lang/Throwable;)V" -> {
                    var result = llvm.call(exceptions.suppress, llvm.param(function, 2), frame, receiver, value(call.getUse(1)));
                    check(call, result, 5, 6, 9);
                    yield result;
                }
                case "getSuppressed()[Ljava/lang/Throwable;", "getStackTrace()[Ljava/lang/StackTraceElement;" -> {
                    var service = selector.startsWith("getSuppressed") ? exceptions.suppressedArray : exceptions.stackArray;
                    var array = llvm.call(service, llvm.param(function, 2), frame, receiver);
                    llvm.require(function, llvm.compare("ne", array, llvm.zero(llvm.ptr)), () -> fail(call, 5));
                    yield array;
                }
                default -> throw new IllegalArgumentException("Unsupported Throwable call " + target);
            };
        }

        private void check(SSAInstruction op, MemorySegment status, int... failures) {
            for (int code : failures)
                llvm.require(function, llvm.compare("ne", status, llvm.constant(llvm.i32, code)), () -> fail(op, code));
        }

        private MemorySegment matches(MemorySegment status, TypeReference type) {
            var match = llvm.compare("eq", status, llvm.constant(llvm.i32, -1));
            for (int code : storage.types.matching(type))
                match = llvm.binary("or", match, llvm.compare("eq", status, llvm.constant(llvm.i32, code)));
            return match;
        }

        private MemorySegment instance(int number, TypeReference type, boolean nullMatches) {
            if (!storage.types.isThrowable(type)) throw new IllegalArgumentException("Unsupported type test " + type);
            var object = value(number);
            var status = roots.text(number) ? llvm.zero(llvm.i32) : llvm.call(exceptions.kind, object);
            var matched = matches(status, type);
            return nullMatches ? llvm.binary("or", matched, llvm.compare("eq", object, llvm.zero(llvm.ptr))) : matched;
        }

        private void invoke(CGNode target, MemorySegment[] args, Consumer<MemorySegment> failure) {
            args[0] = state;
            args[1] = callResult;
            args[2] = llvm.param(function, 2);
            args[3] = frame;
            args[4] = pending;
            args[5] = trace;
            var status = llvm.call(functions.get(target), args);
            llvm.require(function, llvm.compare("eq", status, llvm.zero(llvm.i32)), () -> failure.accept(status));
        }

        private MemorySegment raise(MemorySegment object) {
            llvm.store(object, pending);
            return llvm.load(llvm.i32, managed.data(object));
        }

        private MemorySegment implicit(int status) {
            if (managed == null) {
                exceptions.report(function, llvm.param(function, 2), frame, status, trace);
                return llvm.constant(llvm.i32, status);
            }
            return raise(exceptions.implicit(llvm.param(function, 2), frame, status, trace));
        }

        private void fail(SSAInstruction op, int status) {
            if (managed != null) managed.publish(frame, roots.across(op), this::value);
            dispatch(op, implicit(status), status, 5);
        }

        private void dispatch(SSAInstruction op, MemorySegment status, int... possible) {
            if (handlers != null) {
                var unhandled = llvm.block(function, "unhandled");
                var codes = possible.length == 0 ? storage.types.matching(TypeReference.JavaLangThrowable)
                        : Arrays.stream(possible).distinct().toArray();
                var table = llvm.switchOn(status, unhandled, codes.length);
                for (int code : codes) {
                    var handler = handlers.handler(op, code);
                    if (handler != null)
                        llvm.addCase(table, llvm.constant(llvm.i32, code), edge(handlers.predecessor(op, handler), handler));
                }
                llvm.position(unhandled);
            }
            llvm.ret(status);
        }
    }
}
