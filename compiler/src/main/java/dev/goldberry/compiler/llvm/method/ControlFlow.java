package dev.goldberry.compiler.llvm.method;

import static com.ibm.wala.util.collections.Iterator2Collection.toList;
import static com.ibm.wala.util.collections.Iterator2Iterable.make;

import java.lang.foreign.MemorySegment;
import java.util.ArrayDeque;
import java.util.function.Consumer;

import com.ibm.wala.ssa.ISSABasicBlock;
import com.ibm.wala.ssa.SSACFG;
import com.ibm.wala.ssa.SSAConditionalBranchInstruction;
import com.ibm.wala.ssa.SSASwitchInstruction;

import dev.goldberry.compiler.llvm.ir.JavaIntegers;
import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.module.KernelModule;

/// Discovers reachable native blocks on demand and connects WALA phis on their incoming edges.
///
/// @hidden
public final class ControlFlow {
    private final Llvm llvm;
    private final MemorySegment function;
    private final SSACFG cfg;
    private final MemorySegment[] blocks;
    private final ArrayDeque<ISSABasicBlock> work = new ArrayDeque<>();
    private final SsaValues values;
    private final JavaIntegers integers;

    public ControlFlow(KernelModule module, MemorySegment function, SSACFG cfg, SsaValues values) {
        llvm = module.llvm;
        this.function = function;
        this.cfg = cfg;
        this.values = values;
        integers = module.integers;
        blocks = new MemorySegment[cfg.getMaxNumber() + 1];
        llvm.position(target(cfg.entry()));
    }

    public int bytecodeOffset(int instruction) {
        return cfg.getProgramCounter(instruction);
    }

    public void emit(Consumer<ISSABasicBlock> emitBlock) {
        while (!work.isEmpty()) {
            var block = work.remove();
            if (!block.isEntryBlock()) llvm.position(blocks[block.getNumber()]);
            emitBlock.accept(block);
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

    // Create phis on the first incoming edge. Each later edge, including a back edge, adds its own value.
    MemorySegment edge(ISSABasicBlock from, ISSABasicBlock to) {
        var target = target(to);
        var phis = to.iteratePhis();
        if (phis.hasNext()) {
            int index = toList(cfg.getPredNodes(to)).indexOf(from);
            var source = llvm.insertionBlock();
            llvm.position(target);
            for (var phi : make(phis)) values.incoming(phi, index, source);
            llvm.position(source);
        }
        return target;
    }

    public void branch(ISSABasicBlock block, SSAConditionalBranchInstruction branch) {
        var test = integers.condition(branch.getOperator(),
                values.get(branch.getUse(0)), values.get(branch.getUse(1)));
        llvm.branch(test, edge(block, cfg.getBlockForInstruction(branch.getTarget())),
                edge(block, cfg.getBlockForInstruction(branch.iIndex() + 1)));
    }

    public void select(ISSABasicBlock block, SSASwitchInstruction select) {
        var pairs = select.getCasesAndLabels();
        var table = llvm.switchOn(values.get(select.getUse(0)),
                edge(block, cfg.getBlockForInstruction(select.getDefault())), pairs.length / 2);
        for (int i = 0; i < pairs.length; i += 2)
            llvm.addCase(table, llvm.constant(llvm.i32, pairs[i]),
                    edge(block, cfg.getBlockForInstruction(pairs[i + 1])));
    }

    public void fallThrough(ISSABasicBlock block) {
        llvm.branch(edge(block, cfg.getNormalSuccessors(block).iterator().next()));
    }
}
