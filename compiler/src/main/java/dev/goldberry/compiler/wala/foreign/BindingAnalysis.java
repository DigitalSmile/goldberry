package dev.goldberry.compiler.wala.foreign;

import static com.ibm.wala.util.collections.Iterator2Iterable.make;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.classLoader.IField;
import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.ipa.callgraph.AnalysisCacheImpl;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ipa.cha.IClassHierarchy;
import com.ibm.wala.ssa.IR;
import com.ibm.wala.ssa.ISSABasicBlock;
import com.ibm.wala.ssa.SSAArrayStoreInstruction;
import com.ibm.wala.ssa.SSACheckCastInstruction;
import com.ibm.wala.ssa.SSAConditionalBranchInstruction;
import com.ibm.wala.ssa.SSAGetInstruction;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAPutInstruction;
import com.ibm.wala.ssa.SSAReturnInstruction;
import com.ibm.wala.types.TypeReference;
import com.ibm.wala.util.graph.dominators.Dominators;

import dev.goldberry.compiler.wala.Program;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Close;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Downcall;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Library;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Presence;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Scope;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Signature;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Site;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Symbol;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Value;
import dev.goldberry.compiler.wala.input.ProtectedFields;

/// Folds only immutable binding inputs. Ordinary Java arguments and the call itself stay in the caller's SSA.
final class BindingAnalysis {
    private enum Token { LINKER, OPTIONS, EMPTY_PATH, ERASED }
    private record Layouts(TypeReference[] types, SSAArrayStoreInstruction[] writes) {}
    private record Handle(Signature signature, Symbol bound) {}
    private record Found(Symbol symbol) {}
    private record Holder(IClass type, Map<IField, Object> fields) {}
    private final AnalysisCacheImpl cache;
    private final IClassHierarchy hierarchy;
    private final IR root;
    private final Set<IMethod> active = new HashSet<>();
    private final Map<IField, Object> statics = new HashMap<>();
    private final Map<Integer, SSAInstruction> closed = new HashMap<>();
    private final List<Symbol> lookups = new ArrayList<>();

    BindingAnalysis(AnalysisCacheImpl cache, IR root) {
        this.cache = cache;
        this.root = root;
        hierarchy = root.getMethod().getClassHierarchy();
    }

    void analyze(CGNode node, Map<Integer, Site> sites) {
        var frame = new Frame(root);
        for (var op : root.getInstructions()) {
            if (op == null) continue;
            try {
                lookups.clear();
                var result = frame.evaluate(op);
                if (result == null) continue;
                if (op.hasDef()) frame.values.put(op.getDef(), result);
                var owner = op instanceof SSAGetInstruction get && get.isStatic()
                        ? hierarchy.resolveField(get.getDeclaredField()).getDeclaringClass() : null;
                sites.put(op.iIndex(), new Site(List.copyOf(lookups), result instanceof Value v ? v : null,
                        owner != null && Program.application(owner) ? owner : null));
            } catch (IllegalArgumentException e) {
                throw unsupported(op, e.getMessage());
            }
        }
        for (var entry : frame.values.entrySet()) {
            if (entry.getValue() instanceof Downcall || entry.getValue() instanceof Presence) continue;
            for (var use : make(node.getDU().getUses(entry.getKey()))) {
                if (sites.containsKey(use.iIndex())) continue;
                if (use instanceof SSAConditionalBranchInstruction
                        && (entry.getValue() instanceof Scope || entry.getValue() instanceof Symbol)
                        && (root.getSymbolTable().isNullConstant(use.getUse(0))
                        || root.getSymbolTable().isNullConstant(use.getUse(1)))) continue;
                throw unsupported(use.iIndex() < 0 ? node.getDU().getDef(entry.getKey()) : use,
                        "Foreign binding escapes its checked use");
            }
        }
    }

    private IllegalArgumentException unsupported(SSAInstruction op, String message) {
        return new IllegalArgumentException(root.getMethod().getSignature() + " at bytecode "
                + root.getControlFlowGraph().getProgramCounter(op.iIndex()) + ": " + message);
    }

    private final class Frame {
        final IR ir;
        final Map<Integer, Object> values = new HashMap<>();
        private Dominators<ISSABasicBlock> dominators;

        Frame(IR ir) {
            this.ir = ir;
        }

        private boolean dominates(SSAInstruction before, SSAInstruction after) {
            var cfg = ir.getControlFlowGraph();
            if (dominators == null) dominators = Dominators.make(cfg, cfg.entry());
            return dominators.isDominatedBy(cfg.getBlockForInstruction(after.iIndex()),
                    cfg.getBlockForInstruction(before.iIndex()));
        }

        private Object value(int number) {
            var table = ir.getSymbolTable();
            return table.isStringConstant(number) ? table.getStringValue(number) : values.get(number);
        }

        private <T> T require(int number, Class<T> type) {
            var value = value(number);
            if (type.isInstance(value)) return type.cast(value);
            throw new IllegalArgumentException("Unknown foreign " + type.getSimpleName() + " at v" + number);
        }

        private int constant(int number) {
            if (!ir.getSymbolTable().isIntegerConstant(number))
                throw new IllegalArgumentException("Expected constant foreign layout index or length");
            return ir.getSymbolTable().getIntValue(number);
        }

        Object evaluate(SSAInstruction op) {
            return switch (op) {
                case SSAGetInstruction get -> read(get);
                case SSAPutInstruction put -> write(put);
                case SSANewInstruction allocation -> allocate(allocation);
                case SSAArrayStoreInstruction store when value(store.getArrayRef()) instanceof Layouts(var layouts, var writes) -> {
                    int index = constant(store.getIndex());
                    if (index < 0 || index >= layouts.length || layouts[index] != null)
                        throw new IllegalArgumentException("Invalid or repeated layout index " + index);
                    layouts[index] = require(store.getValue(), TypeReference.class);
                    writes[index] = store;
                    yield Token.ERASED;
                }
                case SSACheckCastInstruction cast when value(cast.getVal()) instanceof Symbol address
                        && cast.getDeclaredResultTypes()[0].getName().toString().equals("Ljava/lang/foreign/MemorySegment") -> address;
                case SSAInvokeInstruction call -> invoke(call);
                default -> null;
            };
        }

        private Object allocate(SSANewInstruction allocation) {
            var type = allocation.getConcreteType();
            switch (type.getName().toString()) {
                case "[Ljava/lang/foreign/MemoryLayout" -> {
                    int length = constant(allocation.getUse(0));
                    if (length < 0 || length > 255) throw new IllegalArgumentException("Invalid descriptor length");
                    return new Layouts(new TypeReference[length], new SSAArrayStoreInstruction[length]);
                }
                case "[Ljava/lang/foreign/Linker$Option" -> {
                    if (constant(allocation.getUse(0)) != 0) throw new IllegalArgumentException("Unsupported linker options");
                    return Token.OPTIONS;
                }
                case "[Ljava/lang/String" -> {
                    if (ir.getSymbolTable().isIntegerConstant(allocation.getUse(0)) && constant(allocation.getUse(0)) == 0) {
                        for (var use : make(cache.getDefUse(ir).getUses(allocation.getDef()))) {
                            if (use instanceof SSAInvokeInstruction call && call.getDeclaredTarget().getSignature()
                                    .equals("java.nio.file.Path.of(Ljava/lang/String;[Ljava/lang/String;)Ljava/nio/file/Path;"))
                                return Token.EMPTY_PATH;
                        }
                    }
                    return null;
                }
                default -> {
                    if (ir == root || !type.isClassType()) return null;
                    var owner = hierarchy.lookupClass(type);
                    if (owner == null || !Program.application(owner) || !Modifier.isFinal(owner.getModifiers()))
                        throw new IllegalArgumentException("Unsupported foreign holder " + type);
                    if (owner.getClassInitializer() != null) inline(owner.getClassInitializer());
                    return new Holder(owner, new HashMap<>());
                }
            }
        }

        private Object read(SSAGetInstruction get) {
            var ref = get.getDeclaredField();
            if (get.isStatic() && ref.getDeclaringClass().getName().toString().equals("Ljava/lang/foreign/ValueLayout")) {
                return switch (ref.getName().toString()) {
                    case "JAVA_INT" -> TypeReference.Int;
                    case "JAVA_LONG" -> TypeReference.Long;
                    case "JAVA_FLOAT" -> TypeReference.Float;
                    case "JAVA_DOUBLE" -> TypeReference.Double;
                    case "ADDRESS" -> ref.getFieldType();
                    default -> throw new IllegalArgumentException("Unsupported foreign layout " + ref);
                };
            }
            if (!get.isStatic() && value(get.getRef()) instanceof Holder holder)
                return holder.fields.get(hierarchy.resolveField(ref));
            if (!get.isStatic() || !bindingType(ref.getFieldType())) return null;
            var field = hierarchy.resolveField(ref);
            if (field == null || !field.isStatic() || !field.isFinal() || !Program.application(field.getDeclaringClass())
                    || !Program.accessible(field.getDeclaringClass(), ir.getMethod().getDeclaringClass(),
                            field.isPublic(), field.isPrivate()))
                throw new IllegalArgumentException("Unresolved or mutable foreign field " + ref);
            if (!statics.containsKey(field)) {
                var initializer = field.getDeclaringClass().getClassInitializer();
                if (initializer == null) throw new IllegalArgumentException("Uninitialized foreign field " + ref);
                int before = lookups.size();
                inline(initializer);
                // The real initializer performs these lookups at first use, not at the field read.
                lookups.subList(before, lookups.size()).clear();
            }
            if (!statics.containsKey(field)) throw new IllegalArgumentException("Unknown foreign field " + ref);
            return statics.get(field);
        }

        private Object write(SSAPutInstruction put) {
            var source = value(put.getVal());
            if (source == null || source instanceof String || source instanceof Downcall || source instanceof Presence) return null;
            var field = hierarchy.resolveField(put.getDeclaredField());
            if (field == null || !field.isFinal() || field.getDeclaringClass() != ir.getMethod().getDeclaringClass())
                throw new IllegalArgumentException("Foreign binding requires a final field");
            if (put.isStatic() && ir.getMethod().isClinit() && bindingType(field.getFieldTypeReference())) {
                if (source instanceof Scope scope && scope.number() != 0)
                    throw new IllegalArgumentException("Confined arena escapes its method");
                statics.put(field, source);
            } else if (!put.isStatic() && ir.getMethod().isInit()) {
                require(put.getRef(), Holder.class).fields.put(field, source);
            } else throw new IllegalArgumentException("Unsupported foreign field store " + field);
            return Token.ERASED;
        }

        private Object invoke(SSAInvokeInstruction call) {
            var target = call.getDeclaredTarget();
            var owner = target.getDeclaringClass().getName().toString();
            var name = target.getName().toString();
            var receiver = call.isStatic() ? null : value(call.getReceiver());
            return switch (owner) {
                case "Ljava/lang/foreign/Arena" -> switch (name) {
                    case "global" -> new Scope(0);
                    case "ofConfined" -> {
                        if (ir != root || ir.getMethod().isClinit())
                            throw new IllegalArgumentException("Confined arena requires a local lifetime");
                        yield new Scope(call.getDef());
                    }
                    case "close" -> {
                        int number = require(call.getReceiver(), Scope.class).number();
                        if (number == 0) throw new IllegalArgumentException("Cannot close the global arena");
                        var previous = closed.put(number, call);
                        if (ir != root || previous != null && dominates(previous, call))
                            throw new IllegalArgumentException("Repeated or hidden arena close");
                        yield new Close(number);
                    }
                    default -> throw unsupportedCall(call);
                };
                case "Ljava/nio/file/Path" -> {
                    if (!name.equals("of") || call.getNumberOfUses() != 2 || value(call.getUse(1)) != Token.EMPTY_PATH)
                        throw unsupportedCall(call);
                    yield require(call.getUse(0), String.class);
                }
                case "Ljava/lang/foreign/SymbolLookup" -> switch (name) {
                    case "libraryLookup" -> {
                        var path = require(call.getUse(0), String.class);
                        if (path.isBlank() || path.indexOf(0) >= 0) throw new IllegalArgumentException("Invalid library name");
                        int arena = require(call.getUse(1), Scope.class).number();
                        if (closed.containsKey(arena)) throw new IllegalArgumentException("Closed foreign arena");
                        yield new Library(path, arena);
                    }
                    case "findOrThrow" -> symbol(call, ForeignBindings.MISSING_SYMBOL);
                    case "find" -> new Found(symbol(call, null));
                    default -> throw unsupportedCall(call);
                };
                case String s when s.equals("Ljava/util/Optional") && receiver instanceof Found(var address) -> switch (name) {
                    case "isPresent", "isEmpty" -> new Presence(address, name.equals("isPresent"));
                    case "orElse" -> {
                        if (!ir.getSymbolTable().isNullConstant(call.getUse(1))) throw unsupportedCall(call);
                        yield address;
                    }
                    case "get", "orElseThrow" -> {
                        if (call.getNumberOfUses() != 1) throw unsupportedCall(call);
                        yield lookup(new Symbol(address.library(), address.name(), ForeignBindings.MISSING_SYMBOL, true));
                    }
                    default -> throw unsupportedCall(call);
                };
                case "Ljava/lang/foreign/FunctionDescriptor" -> descriptor(call, name);
                case "Ljava/lang/foreign/Linker" -> switch (name) {
                    case "nativeLinker" -> Token.LINKER;
                    case "downcallHandle" -> {
                        int last = call.getNumberOfUses() - 1;
                        if (receiver != Token.LINKER || value(call.getUse(last)) != Token.OPTIONS)
                            throw new IllegalArgumentException("Unknown linker or unsupported options");
                        var bound = last == 3 ? require(call.getUse(1), Symbol.class) : null;
                        if (bound != null && bound.failure() == null)
                            bound = lookup(new Symbol(bound.library(), bound.name(), TypeReference.JavaLangNullPointerException, true));
                        yield new Handle(require(call.getUse(last - 1), Signature.class), bound);
                    }
                    default -> throw unsupportedCall(call);
                };
                case "Ljava/lang/invoke/MethodHandle" -> {
                    if (!name.equals("invokeExact")) throw unsupportedCall(call);
                    yield downcall(call, require(call.getReceiver(), Handle.class));
                }
                case "Ldev/goldberry/natives/Downcalls" -> switch (name) {
                    case "symbol" -> symbol(call, ForeignBindings.LINK_ERROR);
                    case "optionalSymbol" -> symbol(call, null);
                    case "link" -> new Handle(require(call.getUse(0), Signature.class), null);
                    case "describe" -> require(call.getUse(0), Signature.class);
                    default -> throw unsupportedCall(call);
                };
                case String s when ir != root && target.isInit()
                        && (s.equals("Ljava/lang/Object") || s.equals("Ljava/lang/Record")) -> Token.ERASED;
                default -> {
                    if (owner.startsWith("Ljava/lang/foreign/")) throw unsupportedCall(call);
                    if (ir == root && !(receiver instanceof Holder)
                            && !(call.isStatic() && call.getNumberOfUses() == 1 && value(call.getUse(0)) instanceof Library)
                            && !bindingType(target.getReturnType())) yield null;
                    var resolved = hierarchy.resolveMethod(target);
                    if (resolved == null || !Program.application(resolved.getDeclaringClass())) throw unsupportedCall(call);
                    var declaring = resolved.getDeclaringClass();
                    if (!Program.accessible(declaring, ir.getMethod().getDeclaringClass(),
                            resolved.isPublic(), resolved.isPrivate())) throw unsupportedCall(call);
                    if (resolved.isStatic() && declaring != root.getMethod().getDeclaringClass()
                            && declaring.getClassInitializer() != null && !ProtectedFields.isAccessor(resolved))
                        throw unsupportedCall(call);
                    if (receiver instanceof Holder holder && holder.type != declaring) throw unsupportedCall(call);
                    if (ir == root && !(receiver instanceof Holder) && !ProtectedFields.isAccessor(resolved)
                            && !resolved.isStatic()) throw unsupportedCall(call);
                    var args = new Object[call.getNumberOfUses()];
                    for (int i = 0; i < args.length; i++) args[i] = value(call.getUse(i));
                    var result = inline(resolved, args);
                    if (result instanceof Downcall(var symbol, var signature, _)) {
                        if (!signature.arguments().isEmpty() || target.getReturnType() != signature.result())
                            throw unsupportedCall(call);
                        yield new Downcall(symbol, signature, call.getNumberOfUses());
                    }
                    yield result;
                }
            };
        }

        private Signature descriptor(SSAInvokeInstruction call, String name) {
            boolean returns = name.equals("of");
            if (!returns && !name.equals("ofVoid")) throw unsupportedCall(call);
            var result = returns ? require(call.getUse(0), TypeReference.class) : TypeReference.Void;
            var args = require(call.getUse(returns ? 1 : 0), Layouts.class);
            for (var write : args.writes)
                if (write == null || !dominates(write, call))
                    throw new IllegalArgumentException("Incomplete or conditional foreign descriptor");
            return new Signature(result, List.of(args.types));
        }

        private Symbol symbol(SSAInvokeInstruction call, TypeReference failure) {
            var library = require(call.getUse(0), Library.class);
            var name = require(call.getUse(1), String.class);
            if (!name.matches("[A-Za-z_][A-Za-z_0-9]*") || name.startsWith("gb_rt_") || name.equals("kernel")
                    || name.equals("gb_managed_v1"))
                throw new IllegalArgumentException("Unsupported foreign symbol " + name);
            return lookup(new Symbol(library, name, failure, failure == null));
        }

        private Symbol lookup(Symbol symbol) {
            if (closed.containsKey(symbol.library().arena())) throw new IllegalArgumentException("Closed foreign arena");
            lookups.add(symbol);
            return symbol;
        }

        private Downcall downcall(SSAInvokeInstruction call, Handle handle) {
            var target = call.getDeclaredTarget();
            var sig = handle.signature();
            boolean unbound = handle.bound() == null;
            if (target.getReturnType() != sig.result() || sig.result().isReferenceType()
                    || target.getNumberOfParameters() != sig.arguments().size() + (unbound ? 1 : 0)
                    || unbound && !target.getParameterType(0).getName().toString().equals("Ljava/lang/foreign/MemorySegment"))
                throw unsupportedCall(call);
            var address = unbound ? require(call.getUse(1), Symbol.class) : handle.bound();
            if (closed.containsKey(address.library().arena())) throw new IllegalArgumentException("Closed foreign arena");
            for (int i = 0; i < sig.arguments().size(); i++) {
                var arg = sig.arguments().get(i);
                if (arg.isReferenceType() || target.getParameterType(i + (unbound ? 1 : 0)) != arg)
                    throw unsupportedCall(call);
            }
            return new Downcall(address, sig, unbound ? 2 : 1);
        }
    }

    private Object inline(IMethod method, Object... args) {
        if (method.isNative() || method.isSynchronized() || !active.add(method))
            throw new IllegalArgumentException("Unsupported foreign helper " + method);
        var ir = cache.getIR(method);
        var frame = new Frame(ir);
        Downcall invoked = null;
        for (int i = 0; i < args.length; i++) frame.values.put(ir.getParameter(i), args[i]);
        try {
            for (var op : ir.getInstructions()) {
                if (op == null) continue;
                if (op instanceof SSAReturnInstruction ret) {
                    if (ret.returnsVoid()) {
                        if (invoked != null) break;
                        return Token.ERASED;
                    }
                    var value = frame.value(ret.getResult());
                    if (value == null || invoked != null && value != invoked) break;
                    return value;
                }
                var result = frame.evaluate(op);
                if (result == null || invoked != null) break;
                if (result instanceof Downcall downcall) invoked = downcall;
                if (op.hasDef()) frame.values.put(op.getDef(), result);
            }
            throw new IllegalArgumentException("Unsupported foreign helper body " + method.getSignature());
        } finally {
            active.remove(method);
        }
    }

    private static boolean bindingType(TypeReference type) {
        var name = type.getName().toString();
        return name.startsWith("Ljava/lang/foreign/") || name.equals("Ljava/lang/invoke/MethodHandle");
    }

    private static IllegalArgumentException unsupportedCall(SSAInvokeInstruction call) {
        return new IllegalArgumentException("Unsupported foreign call or carrier mismatch " + call.getDeclaredTarget());
    }
}
