package dev.goldberry.compiler.wala.analysis;

import java.util.HashSet;
import java.util.Set;

import com.ibm.wala.analysis.typeInference.TypeInference;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.SSAArrayReferenceInstruction;
import com.ibm.wala.ssa.SSAArrayStoreInstruction;
import com.ibm.wala.ssa.SSACheckCastInstruction;
import com.ibm.wala.ssa.SSAGetInstruction;
import com.ibm.wala.ssa.SSAInstanceofInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAPhiInstruction;
import com.ibm.wala.ssa.SSAPutInstruction;
import com.ibm.wala.ssa.SSAThrowInstruction;
import com.ibm.wala.types.TypeReference;
import com.ibm.wala.util.graph.traverse.DFS;

import dev.goldberry.compiler.wala.Program;

/// Determines whether the reachable methods need a managed heap or can share bounded storage.
public final class HeapAnalysis {
    private static final int MAX_ARRAY_BYTES = 16 * 1024;

    private HeapAnalysis() {}

    /// {@return whether this array uses one 32-bit slot per element}
    ///
    /// @param type declared array type
    public static boolean scalarArray(TypeReference type) {
        return type != null && ArrayTypes.SCALARS.contains(type);
    }

    /// {@return whether the call names the static `System.arraycopy` service}
    ///
    /// @param call invocation being analyzed
    public static boolean arrayCopy(SSAInvokeInstruction call) {
        var target = call.getDeclaredTarget();
        return call.isStatic() && target.getDeclaringClass().getName().equals(TypeReference.JavaLangSystem.getName())
                && target.getSelector().toString().equals("arraycopy(Ljava/lang/Object;ILjava/lang/Object;II)V");
    }

    /// Chooses one representation for the whole graph, including helpers and initializers.
    ///
    /// @param program the selected entry and all methods needed to execute it
    /// @return whether any reachable operation requires managed storage
    public static boolean requiresHeap(Program program) {
        long bytes = 0;
        for (var node : program.nodes()) {
            var method = node.getMethod();
            if (!method.isStatic() || method.hasExceptionHandler() || method.getReturnType().isReferenceType())
                return true;
            var ir = node.getIR();
            if (ir == null) continue;
            var symbols = ir.getSymbolTable();
            var cfg = ir.getControlFlowGraph();
            TypeInference types = null;
            for (var op : ir.getInstructions()) {
                if (program.foreign().site(node, op) != null) continue;
                if (op instanceof SSAThrowInstruction || op instanceof SSAInstanceofInstruction
                        || op instanceof SSACheckCastInstruction
                        || op instanceof SSAArrayReferenceInstruction access && !access.typeIsPrimitive()
                        || op instanceof SSAInvokeInstruction call && !call.isStatic()
                        && !call.getDeclaredTarget().getSignature().equals("java.lang.Class.desiredAssertionStatus()Z"))
                    return true;
                if (op instanceof SSAPutInstruction put && writesSharedState(program, node, put)) return true;
                if (op instanceof SSAArrayStoreInstruction store
                        && !writable(program, node, store.getArrayRef(), new HashSet<>()))
                    return true;
                if (op instanceof SSAInvokeInstruction call && arrayCopy(call)) {
                    if (types == null) types = TypeInference.make(ir, false);
                    var source = types.getType(call.getUse(0)).getTypeReference();
                    int destination = call.getUse(2);
                    if (!scalarArray(source) || source != types.getType(destination).getTypeReference()
                            || !writable(program, node, destination, new HashSet<>())) return true;
                }
                if (!(op instanceof SSANewInstruction allocation)) continue;
                if (!scalarArray(allocation.getConcreteType())) return true;
                int size = allocation.getUse(0);
                if (!symbols.isIntegerConstant(size)) return true;
                int length = symbols.getIntValue(size);
                bytes += (length + 1L) * Integer.BYTES;
                if (length < 0 || bytes > MAX_ARRAY_BYTES) return true;
                var block = cfg.getBlockForInstruction(allocation.iIndex());
                if (DFS.getReachableNodes(cfg, cfg.getNormalSuccessors(block)).contains(block)) return true;
            }
        }
        return program.hasInitializationCycle();
    }

    private static boolean writesSharedState(Program program, CGNode node, SSAPutInstruction put) {
        var method = node.getMethod();
        if (!method.isClinit() || program.field(put).getDeclaringClass() != method.getDeclaringClass()) return true;
        var type = put.getDeclaredFieldType();
        return type.isClassType() && !type.getName().equals(TypeReference.JavaLangClass.getName())
                || scalarArray(type) && !writable(program, node, put.getVal(), new HashSet<>());
    }

    // A phi is writable only when every path leads to fresh storage or this initializer's own table.
    private static boolean writable(Program program, CGNode node, int value, Set<Integer> seen) {
        if (!seen.add(value) || node.getIR().getSymbolTable().isNullConstant(value)) return true;
        return switch (node.getDU().getDef(value)) {
            case SSANewInstruction _ -> true;
            case SSAGetInstruction get -> node.getMethod().isClinit()
                    && program.field(get).getDeclaringClass() == node.getMethod().getDeclaringClass();
            case SSAPhiInstruction phi -> {
                for (int i = 0; i < phi.getNumberOfUses(); i++)
                    if (!writable(program, node, phi.getUse(i), seen)) yield false;
                yield true;
            }
            case null, default -> false;
        };
    }
}
