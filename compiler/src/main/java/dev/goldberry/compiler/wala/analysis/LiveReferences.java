package dev.goldberry.compiler.wala.analysis;

import static com.ibm.wala.util.collections.Iterator2Collection.toList;
import static com.ibm.wala.util.collections.Iterator2Iterable.make;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.ISSABasicBlock;
import com.ibm.wala.ssa.SSACFG;
import com.ibm.wala.ssa.SSAArrayLoadInstruction;
import com.ibm.wala.ssa.SSACheckCastInstruction;
import com.ibm.wala.ssa.SSAFieldAccessInstruction;
import com.ibm.wala.ssa.SSAGetCaughtExceptionInstruction;
import com.ibm.wala.ssa.SSAGetInstruction;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSALoadMetadataInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAPhiInstruction;
import com.ibm.wala.ssa.SSAPutInstruction;
import com.ibm.wala.types.ClassLoaderReference;
import com.ibm.wala.types.TypeName;
import com.ibm.wala.types.TypeReference;
import com.ibm.wala.util.graph.traverse.DFS;

import dev.goldberry.compiler.wala.foreign.ForeignBindings;

/// The SSA references to keep alive when a managed operation or its failure can collect.
public final class LiveReferences {
    private static final Set<TypeName> PERMANENT = Set.of(TypeReference.JavaLangString.getName(),
            TypeReference.JavaLangClass.getName(), TypeName.string2TypeName("Ljava/lang/Module"),
            TypeName.string2TypeName("Ljava/lang/ClassLoader"));

    private final BitSet entry;
    private final BitSet[] across;
    private final Map<TypeName, BitSet> permanent = new HashMap<>();

    /// Computes the live references at entry and each potential collection point.
    ///
    /// @param node application method
    public LiveReferences(CGNode node) {
        this(node, new ForeignBindings());
    }

    /// Excludes binding metadata and native addresses from the roots.
    ///
    /// @param node application method
    /// @param foreign resolved foreign bindings
    public LiveReferences(CGNode node, ForeignBindings foreign) {
        var ir = node.getIR();
        var cfg = ir.getControlFlowGraph();
        var references = references(node, foreign);
        var order = toList(DFS.iterateFinishTime(cfg));
        var afterPhis = new BitSet[cfg.getMaxNumber() + 1];
        Arrays.setAll(afterPhis, _ -> new BitSet());
        across = new BitSet[ir.getInstructions().length];
        boolean changed;
        do {
            changed = false;
            for (var block : order) {
                var live = liveOut(cfg, block, cfg.getNormalSuccessors(block), afterPhis, references);
                var failure = liveOut(cfg, block, cfg.getExceptionalSuccessors(block), afterPhis, references);
                for (var op : toList(block.iterator()).reversed()) {
                    if (op instanceof SSAPhiInstruction) continue;
                    if (op.hasDef()) live.clear(op.getDef());
                    int site = op.iIndex();
                    if (site < 0) continue;
                    // Arithmetic and array checks collect only when constructing a failure.
                    if (site == block.getLastInstructionIndex()) {
                        live.or(failure);
                        across[site] = failure;
                    }
                    if (op instanceof SSAPutInstruction put && references.get(put.getVal())) live.set(put.getVal());
                    // The callee roots its arguments before it can collect. The result does not exist yet.
                    if (op instanceof SSANewInstruction || op instanceof SSAInvokeInstruction
                            || op instanceof SSAFieldAccessInstruction access && access.isStatic())
                        across[site] = (BitSet) live.clone();
                    for (int i = 0; i < op.getNumberOfUses(); i++) {
                        int value = op.getUse(i);
                        if (value > 0 && references.get(value)) live.set(value);
                    }
                }
                int index = block.getNumber();
                if (!live.equals(afterPhis[index])) {
                    afterPhis[index] = live;
                    changed = true;
                }
            }
        } while (changed);
        entry = afterPhis[cfg.entry().getNumber()];
    }

    private static BitSet liveOut(SSACFG cfg, ISSABasicBlock block, Collection<ISSABasicBlock> successors,
                                 BitSet[] afterPhis, BitSet references) {
        var live = new BitSet();
        for (var next : successors) {
            var needed = afterPhis[next.getNumber()];
            var phis = toList(next.iteratePhis());
            if (phis.isEmpty()) {
                live.or(needed);
                continue;
            }
            int index = toList(cfg.getPredNodes(next)).indexOf(block);
            var edge = (BitSet) needed.clone();
            // Loop phis may swap values, so remove all definitions before adding any incoming operand.
            for (var phi : phis) edge.clear(phi.getDef());
            for (var phi : phis) {
                int value = phi.getUse(index);
                if (needed.get(phi.getDef()) && value > 0 && references.get(value)) edge.set(value);
            }
            live.or(edge);
        }
        return live;
    }

    private BitSet references(CGNode node, ForeignBindings foreign) {
        var ir = node.getIR();
        var references = new BitSet();
        for (int i = 1; i <= ir.getSymbolTable().getMaxValueNumber(); i++)
            if (ir.getSymbolTable().isStringConstant(i)) values(TypeReference.JavaLangString, references).set(i);
        for (int i = 0; i < ir.getNumberOfParameters(); i++) {
            var type = ir.getParameterType(i);
            if (type.isReferenceType()) values(type, references).set(ir.getParameter(i));
        }
        for (var op : make(ir.iterateAllInstructions())) {
            if (foreign.site(node, op) != null) continue;
            switch (op) {
                case SSANewInstruction _, SSAGetCaughtExceptionInstruction _ -> references.set(op.getDef());
                case SSAArrayLoadInstruction load when managed(load.getElementType()) -> references.set(load.getDef());
                case SSALoadMetadataInstruction load when load.getType() == TypeReference.JavaLangClass ->
                        values(load.getType(), references).set(load.getDef());
                case SSACheckCastInstruction cast -> values(cast.getDeclaredResultTypes()[0], references).set(cast.getDef());
                case SSAGetInstruction g when g.getDeclaredFieldType().isReferenceType() ->
                        values(g.getDeclaredFieldType(), references).set(g.getDef());
                case SSAInvokeInstruction call when call.getDeclaredResultType().isReferenceType() ->
                        values(call.getDeclaredResultType(), references).set(call.getReturnValue(0));
                default -> {}
            }
        }
        propagate(node, references);
        var seen = new BitSet();
        for (var group : permanent.values()) {
            propagate(node, group);
            if (group.intersects(references) || group.intersects(seen))
                throw new IllegalArgumentException("Cannot merge text, metadata and heap references in "
                        + node.getMethod().getSignature());
            seen.or(group);
        }
        return references;
    }

    private BitSet values(TypeReference type, BitSet references) {
        return managed(type) ? references : permanent.computeIfAbsent(type.getName(), _ -> new BitSet());
    }

    private static void propagate(CGNode node, BitSet references) {
        var pending = new ArrayDeque<Integer>();
        references.stream().forEach(pending::add);
        var uses = node.getDU();
        while (!pending.isEmpty()) {
            int value = pending.remove();
            for (var use : make(uses.getUses(value))) {
                if (use instanceof SSAPhiInstruction phi && !references.get(phi.getDef())) {
                    references.set(phi.getDef());
                    pending.add(phi.getDef());
                }
            }
        }
    }

    /// {@return whether this SSA value represents application-lifetime text}
    ///
    /// @param number SSA value number
    public boolean text(int number) {
        return permanentType(number) == TypeReference.JavaLangString;
    }

    /// {@return whether this SSA value lives outside the collected heap}
    ///
    /// @param number SSA value number
    public boolean permanent(int number) {
        return permanentType(number) != null;
    }

    /// {@return the type of text or metadata outside the heap, or null for other values}
    ///
    /// @param number SSA value number
    public TypeReference permanentType(int number) {
        for (var entry : permanent.entrySet())
            if (entry.getValue().get(number)) return TypeReference.findOrCreate(ClassLoaderReference.Primordial, entry.getKey());
        return null;
    }

    /// Metadata, string literals and throwable text stay valid for the application's lifetime.
    ///
    /// @param type declared SSA type
    /// @return whether a value of this type needs a traced slot
    public static boolean managed(TypeReference type) {
        return type.isReferenceType() && !PERMANENT.contains(type.getName());
    }

    /// {@return the maximum number of root slots needed at any one collection point}
    public int capacity() {
        int count = entry.cardinality();
        for (var live : across) if (live != null) count = Math.max(count, live.cardinality());
        return count;
    }

    /// {@return the live reference parameters to publish before class initialization}
    public int[] atEntry() {
        return entry.stream().toArray();
    }

    /// Returns the references needed if the instruction collects. Calls, allocations and
    /// static initialization protect both continuations. Checks that collect only on
    /// failure need just the handler's incoming references.
    ///
    /// @param op indexed instruction from this method
    /// @return live SSA value numbers in ascending order
    public int[] across(SSAInstruction op) {
        int index = op.iIndex();
        if (index < 0 || index >= across.length) throw new IllegalArgumentException("Expected an indexed instruction");
        return across[index] == null ? new int[0] : across[index].stream().toArray();
    }
}
