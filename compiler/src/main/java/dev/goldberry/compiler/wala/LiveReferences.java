package dev.goldberry.compiler.wala;

import static com.ibm.wala.util.collections.Iterator2Collection.toList;
import static com.ibm.wala.util.collections.Iterator2Iterable.make;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.BitSet;

import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.ISSABasicBlock;
import com.ibm.wala.ssa.SSACFG;
import com.ibm.wala.ssa.SSAGetInstruction;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAPhiInstruction;
import com.ibm.wala.types.TypeReference;
import com.ibm.wala.util.graph.traverse.DFS;

/// The SSA references a managed method must keep alive when a call or allocation can collect.
/// Only normal successors resume execution in the supported subset.
public final class LiveReferences {
    private final BitSet entry;
    private final BitSet[] across;

    /// Computes the live references at entry and each potential collection point.
    ///
    /// @param node application method without exception handlers
    public LiveReferences(CGNode node) {
        if (node.getMethod().hasExceptionHandler())
            throw new IllegalArgumentException("Unsupported exception handlers in " + node.getMethod().getSignature());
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
                var live = liveOut(cfg, block, afterPhis, references);
                for (var op : toList(block.iterator()).reversed()) {
                    if (op instanceof SSAPhiInstruction) continue;
                    if (op.hasDef()) live.clear(op.getDef());
                    // The callee roots its arguments before it can collect. The result does not exist yet.
                    if (op instanceof SSANewInstruction || op instanceof SSAInvokeInstruction || op instanceof SSAGetInstruction)
                        across[op.iIndex()] = (BitSet) live.clone();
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

    private static BitSet liveOut(SSACFG cfg, ISSABasicBlock block, BitSet[] afterPhis, BitSet references) {
        var live = new BitSet();
        for (var next : cfg.getNormalSuccessors(block)) {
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

    private static BitSet references(CGNode node) {
        var ir = node.getIR();
        var pending = new ArrayDeque<Integer>();
        for (int i = 0; i < ir.getNumberOfParameters(); i++)
            if (ir.getParameterType(i) == TypeReference.IntArray) pending.add(ir.getParameter(i));
        for (var op : make(ir.iterateNormalInstructions())) {
            switch (op) {
                case SSANewInstruction n when n.getConcreteType() == TypeReference.IntArray -> pending.add(n.getDef());
                case SSAGetInstruction g when g.isStatic() && g.getDeclaredFieldType() == TypeReference.IntArray ->
                        pending.add(g.getDef());
                case SSAInvokeInstruction call when call.getDeclaredResultType() == TypeReference.IntArray ->
                        pending.add(call.getReturnValue(0));
                default -> {}
            }
        }
        var references = new BitSet();
        var uses = node.getDU();
        while (!pending.isEmpty()) {
            int value = pending.remove();
            if (references.get(value)) continue;
            references.set(value);
            for (var use : make(uses.getUses(value)))
                if (use instanceof SSAPhiInstruction phi) pending.add(phi.getDef());
        }
        return references;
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

    /// Returns the references needed when execution resumes, excluding the instruction's result.
    ///
    /// @param op allocation, invocation or field read from this method
    /// @return live SSA value numbers in ascending order
    public int[] across(SSAInstruction op) {
        int index = op.iIndex();
        if (index < 0 || index >= across.length || across[index] == null)
            throw new IllegalArgumentException("Expected an allocation, call or field read");
        return across[index].stream().toArray();
    }
}
