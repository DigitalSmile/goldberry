package dev.goldberry.compiler.wala.exceptions;

import static com.ibm.wala.util.collections.Iterator2Iterable.make;

import com.ibm.wala.classLoader.IBytecodeMethod;
import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.core.util.shrike.ShrikeUtil;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ipa.callgraph.CallGraph;
import com.ibm.wala.shrike.shrikeBT.ExceptionHandler;
import com.ibm.wala.shrike.shrikeBT.IStoreInstruction;
import com.ibm.wala.shrike.shrikeCT.InvalidClassFileException;
import com.ibm.wala.ssa.ISSABasicBlock;
import com.ibm.wala.ssa.SSACFG;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAThrowInstruction;
import com.ibm.wala.types.TypeReference;
import com.ibm.wala.util.graph.traverse.DFS;

/// Maps a native failure back to its first matching Java exception handler.
/// The exception table gives priority and the SSA graph supplies the handler's incoming values.
public final class ExceptionHandlers {
    private final ThrowableTypes types;
    private final CGNode node;
    private final CallGraph graph;
    private final SSACFG cfg;
    private final ExceptionHandler[][] table;

    /// Reads the ordered handler ranges for one method.
    ///
    /// @param node application bytecode method
    public ExceptionHandlers(CGNode node) {
        this(node, new ThrowableTypes(node.getClassHierarchy()));
    }

    /// Reads the handler table using the program's concrete throwable classes.
    ///
    /// @param node application method
    /// @param types failure identifiers shared with every caller
    public ExceptionHandlers(CGNode node, ThrowableTypes types) {
        this(node, types, null);
    }

    /// Reads the handler table and uses the reachable callees to rule out impossible checked failures.
    ///
    /// @param node application method
    /// @param types program failure identifiers
    /// @param graph application graph containing the method
    public ExceptionHandlers(CGNode node, ThrowableTypes types, CallGraph graph) {
        this.node = node;
        this.graph = graph;
        this.types = types;
        cfg = node.getIR().getControlFlowGraph();
        if (!(node.getMethod() instanceof IBytecodeMethod<?> method))
            throw new IllegalArgumentException("Missing bytecode for " + node.getMethod());
        try {
            table = method.getHandlers();
        } catch (InvalidClassFileException error) {
            throw new IllegalArgumentException("Cannot read handlers for " + method.getSignature(), error);
        }
    }

    /// Maps a built-in throwable to the corresponding runtime failure.
    ///
    /// @param type exact class referenced by the allocation instruction
    /// @return native status code, or zero for an unsupported class
    public static int status(TypeReference type) {
        return ThrowableTypes.builtin(type);
    }

    /// Selects the first handler that can catch the failure at this instruction.
    ///
    /// @param op instruction from this method
    /// @param status failure that can arise at the instruction
    /// @return matching handler block or null when the failure propagates to the caller
    /// @throws IllegalArgumentException if WALA omitted the matching edge or its handler body
    public ISSABasicBlock handler(SSAInstruction op, int status) {
        int index = op.iIndex();
        var handlers = table[index];
        if (handlers == null || handlers.length == 0) return null;
        var method = cfg.getMethod();
        var hierarchy = method.getClassHierarchy();
        var loader = method.getDeclaringClass().getClassLoader().getReference();
        var thrown = types.type(status);
        for (var handler : handlers) {
            var name = handler.getCatchClass();
            if (name != null) {
                var caught = hierarchy.lookupClass(ShrikeUtil.makeTypeReference(loader, name));
                if (caught == null) throw new IllegalArgumentException("Unresolved catch type " + name);
                if (!hierarchy.isAssignableFrom(caught, thrown)) continue;
            }
            var target = cfg.getBlockForInstruction(handler.getHandler());
            if (target instanceof SSACFG.ExceptionHandlerBasicBlock block && block.getCatchInstruction() != null
                    && incoming(op, target) != null) return target;
            if (op instanceof SSAInvokeInstruction call && cannotThrow(call, thrown)) return null;
            throw new IllegalArgumentException("Missing WALA exception edge for " + thrown.getName()
                    + " in " + method.getSignature() + " at bytecode " + cfg.getProgramCounter(index));
        }
        return null;
    }

    // Checked failures require an explicit throw. A missing throws clause alone proves nothing.
    private boolean cannotThrow(SSAInvokeInstruction call, IClass thrown) {
        var hierarchy = node.getClassHierarchy();
        if (graph == null || hierarchy.isSubclassOf(thrown, hierarchy.lookupClass(TypeReference.JavaLangError))
                || hierarchy.isSubclassOf(thrown, hierarchy.lookupClass(TypeReference.JavaLangRuntimeException)))
            return false;
        var targets = graph.getPossibleTargets(node, call.getCallSite());
        if (targets.isEmpty()) return false;
        for (var callee : make(DFS.iterateDiscoverTime(graph, targets.iterator()))) {
            var ir = callee.getIR();
            if (ir == null) return false;
            for (var op : ir.getInstructions()) {
                if (op instanceof SSAThrowInstruction raise
                        && (!(callee.getDU().getDef(raise.getUse(0)) instanceof SSANewInstruction allocation)
                        || hierarchy.lookupClass(allocation.getConcreteType()) == thrown)) return false;
            }
        }
        return true;
    }

    /// Identifies which incoming values the handler sees at this instruction.
    ///
    /// @param op throwing instruction
    /// @param handler selected handler block
    /// @return WALA predecessor to use for the handler's phi operands
    public ISSABasicBlock predecessor(SSAInstruction op, ISSABasicBlock handler) {
        var block = incoming(op, handler);
        if (block == null) throw new IllegalArgumentException("Missing WALA handler predecessor");
        return block;
    }

    private ISSABasicBlock incoming(SSAInstruction op, ISSABasicBlock handler) {
        var source = cfg.getBlockForInstruction(op.iIndex());
        if (source.getLastInstructionIndex() != op.iIndex()) return null;
        if (cfg.getExceptionalSuccessors(source).contains(handler)) return source;
        // Constructing a cast or array failure can exhaust the heap even when WALA omits that edge.
        if (!(op instanceof SSAInvokeInstruction) && independent(handler)) return source;
        // Shrike omits custom initialization errors on new. The next call sees the same locals
        // only when it is the allocation's constructor and no local was assigned on the way.
        if (!(op instanceof SSANewInstruction allocation)) return null;
        var next = cfg.getNormalSuccessors(source);
        if (next.size() != 1) return null;
        var constructor = next.iterator().next();
        if (cfg.getPredNodeCount(constructor) != 1
                || !(constructor.getLastInstruction() instanceof SSAInvokeInstruction call)
                || !call.isSpecial() || !call.getDeclaredTarget().isInit() || call.getReceiver() != allocation.getDef()
                || !cfg.getExceptionalSuccessors(constructor).contains(handler)) return null;
        try {
            var instructions = ((IBytecodeMethod<?>) node.getMethod()).getInstructions();
            for (int i = op.iIndex() + 1; i < call.iIndex(); i++)
                if (instructions[i] instanceof IStoreInstruction) return null;
        } catch (InvalidClassFileException error) {
            throw new IllegalArgumentException("Cannot read locals for " + node.getMethod(), error);
        }
        return constructor;
    }

    private boolean independent(ISSABasicBlock handler) {
        if (handler.iteratePhis().hasNext() || cfg.getSuccNodeCount(handler) != 1
                || !cfg.getSuccNodes(handler).next().isExitBlock()) return false;
        var symbols = node.getIR().getSymbolTable();
        for (var op : handler) {
            for (int i = 0; i < op.getNumberOfUses(); i++) {
                int value = op.getUse(i);
                if (symbols.isConstant(value)) continue;
                var def = node.getDU().getDef(value);
                if (def == null || node.getIR().getBasicBlockForInstruction(def) != handler) return false;
            }
        }
        return true;
    }
}
