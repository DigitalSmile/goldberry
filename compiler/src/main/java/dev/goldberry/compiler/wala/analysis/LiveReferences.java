package dev.goldberry.compiler.wala.analysis;

import static com.ibm.wala.util.collections.Iterator2Collection.toList;
import static com.ibm.wala.util.collections.Iterator2Iterable.make;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;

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
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAPhiInstruction;
import com.ibm.wala.ssa.SSAPutInstruction;
import com.ibm.wala.types.TypeReference;
import com.ibm.wala.util.graph.traverse.DFS;

/// The SSA references to keep alive when a managed operation or its failure can collect.
public final class LiveReferences {
    private final BitSet entry;
    private final BitSet[] across;
    private final BitSet strings = new BitSet();

    /// Computes the live references at entry and each potential collection point.
    ///
    /// @param node application method
    public LiveReferences(CGNode node) {
        var ir = node.getIR();
        var cfg = ir.getControlFlowGraph();
        var references = references(node);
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

    private BitSet references(CGNode node) {
        var ir = node.getIR();
        var pending = new ArrayDeque<Integer>();
        var literals = new ArrayDeque<Integer>();
        for (int i = 1; i <= ir.getSymbolTable().getMaxValueNumber(); i++)
            if (ir.getSymbolTable().isStringConstant(i)) literals.add(i);
        for (int i = 0; i < ir.getNumberOfParameters(); i++) {
            var type = ir.getParameterType(i);
            if (type.isReferenceType()) (managed(type) ? pending : literals).add(ir.getParameter(i));
        }
        for (var op : make(ir.iterateAllInstructions())) {
            switch (op) {
                case SSANewInstruction _, SSAGetCaughtExceptionInstruction _ -> pending.add(op.getDef());
                case SSAArrayLoadInstruction load when managed(load.getElementType()) -> pending.add(load.getDef());
                case SSACheckCastInstruction cast when managed(cast.getDeclaredResultTypes()[0]) -> pending.add(cast.getDef());
                case SSAGetInstruction g when g.getDeclaredFieldType().isReferenceType() ->
                        (managed(g.getDeclaredFieldType()) ? pending : literals).add(g.getDef());
                case SSAInvokeInstruction call when call.getDeclaredResultType().isReferenceType() ->
                        (managed(call.getDeclaredResultType()) ? pending : literals).add(call.getReturnValue(0));
                default -> {}
            }
        }
        var references = new BitSet();
        propagate(node, pending, references);
        propagate(node, literals, strings);
        if (strings.intersects(references))
            throw new IllegalArgumentException("Cannot merge text and heap references in " + node.getMethod().getSignature());
        return references;
    }

    private static void propagate(CGNode node, ArrayDeque<Integer> pending, BitSet references) {
        var uses = node.getDU();
        while (!pending.isEmpty()) {
            int value = pending.remove();
            if (references.get(value)) continue;
            references.set(value);
            for (var use : make(uses.getUses(value)))
                if (use instanceof SSAPhiInstruction phi) pending.add(phi.getDef());
        }
    }

    /// {@return whether this SSA value represents application-lifetime text}
    ///
    /// @param number SSA value number
    public boolean text(int number) {
        return strings.get(number);
    }

    /// String literals and throwable text stay valid for the application's lifetime.
    ///
    /// @param type declared SSA type
    /// @return whether a value of this type needs a traced slot
    public static boolean managed(TypeReference type) {
        return type.isReferenceType() && !type.getName().equals(TypeReference.JavaLangString.getName());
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
