package dev.goldberry.compiler.llvm;

import java.lang.foreign.MemorySegment;

import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.ISSABasicBlock;
import com.ibm.wala.ssa.SSAArrayLengthInstruction;
import com.ibm.wala.ssa.SSAArrayLoadInstruction;
import com.ibm.wala.ssa.SSAArrayStoreInstruction;
import com.ibm.wala.ssa.SSABinaryOpInstruction;
import com.ibm.wala.ssa.SSACheckCastInstruction;
import com.ibm.wala.ssa.SSAComparisonInstruction;
import com.ibm.wala.ssa.SSAConditionalBranchInstruction;
import com.ibm.wala.ssa.SSAConversionInstruction;
import com.ibm.wala.ssa.SSAGetCaughtExceptionInstruction;
import com.ibm.wala.ssa.SSAGetInstruction;
import com.ibm.wala.ssa.SSAGotoInstruction;
import com.ibm.wala.ssa.SSAInstanceofInstruction;
import com.ibm.wala.ssa.SSAInvokeDynamicInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSALoadMetadataInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAPhiInstruction;
import com.ibm.wala.ssa.SSAPutInstruction;
import com.ibm.wala.ssa.SSAReturnInstruction;
import com.ibm.wala.ssa.SSASwitchInstruction;
import com.ibm.wala.ssa.SSAThrowInstruction;
import com.ibm.wala.ssa.SSAUnaryOpInstruction;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.llvm.calls.Calls;
import dev.goldberry.compiler.llvm.memory.ClassInitialization;
import dev.goldberry.compiler.llvm.memory.MemoryAccess;
import dev.goldberry.compiler.llvm.method.ControlFlow;
import dev.goldberry.compiler.llvm.method.ExceptionFlow;
import dev.goldberry.compiler.llvm.method.MethodFrame;
import dev.goldberry.compiler.llvm.method.SsaValues;
import dev.goldberry.compiler.llvm.module.KernelModule;
import dev.goldberry.compiler.llvm.module.KernelStorage;

/// Routes each WALA instruction to the lowering that owns its Java behavior.
final class MethodEmitter {
    private final MethodFrame method;
    private final ControlFlow flow;
    private final ExceptionFlow failures;
    private final ClassInitialization classes;
    private final MemoryAccess memory;
    private final Calls calls;

    MethodEmitter(KernelModule module, CGNode node, MemorySegment function) {
        var ir = node.getIR();
        var values = new SsaValues(module.llvm, ir.getSymbolTable());
        flow = new ControlFlow(module, function, ir.getControlFlowGraph(), values);
        method = new MethodFrame(module, node, function, values);
        failures = new ExceptionFlow(method, flow);
        classes = new ClassInitialization(method, failures);
        memory = new MemoryAccess(method, failures, classes);
        calls = new Calls(method, failures, classes);
    }

    void emit() {
        classes.onEntry();
        // Failed initialization occurs at the caller, before the requested method starts.
        method.enter();
        flow.emit(this::emit);
    }

    private void emit(ISSABasicBlock block) {
        var llvm = method.llvm;
        var numbers = method.module.numbers;
        var values = method.values;
        for (var op : block) {
            try {
                if (op.iIndex() >= 0) method.line(flow.bytecodeOffset(op.iIndex()));
                var binding = method.module.program.foreign().site(method.node, op);
                if (binding != null) {
                    method.publish(op);
                    if (binding.initialize() != null) classes.onUse(binding.initialize(), op);
                    method.module.foreign.emit(method, failures, op, binding);
                    continue;
                }
                switch (op) {
                    case SSAPhiInstruction _, SSAGotoInstruction _ -> {}
                    case SSAGetCaughtExceptionInstruction caught -> failures.caught(caught);
                    case SSAThrowInstruction thrown -> {
                        failures.rethrow(thrown);
                        return;
                    }
                    case SSABinaryOpInstruction binary -> values.bind(op.getDef(), numbers.binary(method.function,
                            binary.getOperator(), values.get(op.getUse(0)), values.get(op.getUse(1)),
                            status -> failures.fail(binary, status)));
                    case SSAUnaryOpInstruction _ -> values.bind(op.getDef(), numbers.negate(values.get(op.getUse(0))));
                    case SSAComparisonInstruction cmp -> values.bind(cmp.getDef(),
                            numbers.compare(cmp.getOperator(), values.get(cmp.getUse(0)), values.get(cmp.getUse(1))));
                    case SSAConversionInstruction cast -> values.bind(cast.getDef(),
                            numbers.convert(cast.getToType(), values.get(cast.getUse(0))));
                    case SSAInvokeInstruction call when !(call instanceof SSAInvokeDynamicInstruction) ->
                            calls.emit(call);
                    case SSALoadMetadataInstruction load when load.getType() == TypeReference.JavaLangClass
                            && load.getToken() instanceof TypeReference type ->
                            values.bind(load.getDef(), method.module.mirrors.literal(
                                    method.node.getMethod().getDeclaringClass(), type));
                    case SSAInstanceofInstruction test -> values.bind(test.getDef(),
                            llvm.cast("zext", failures.instance(test.getRef(), test.getCheckedType(), false), llvm.i32));
                    case SSACheckCastInstruction cast -> failures.cast(cast);
                    case SSAGetInstruction get -> values.bind(get.getDef(), memory.load(get));
                    case SSAPutInstruction put -> memory.store(put);
                    case SSANewInstruction allocation -> values.bind(allocation.getDef(), memory.allocate(allocation));
                    case SSAArrayLengthInstruction length -> values.bind(length.getDef(), memory.length(length));
                    case SSAArrayLoadInstruction load -> values.bind(load.getDef(), memory.load(load));
                    case SSAArrayStoreInstruction store -> memory.store(store);
                    case SSAConditionalBranchInstruction branch -> {
                        flow.branch(block, branch);
                        return;
                    }
                    case SSASwitchInstruction select -> {
                        flow.select(block, select);
                        return;
                    }
                    case SSAReturnInstruction result -> {
                        method.finish(result);
                        return;
                    }
                    default -> throw values.unsupported(op);
                }
            } catch (IllegalArgumentException error) {
                throw KernelStorage.unsupported(method.node, op, error);
            }
        }
        flow.fallThrough(block);
    }
}
