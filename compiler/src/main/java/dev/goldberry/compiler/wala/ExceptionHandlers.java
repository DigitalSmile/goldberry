package dev.goldberry.compiler.wala;

import java.util.List;

import com.ibm.wala.classLoader.IBytecodeMethod;
import com.ibm.wala.core.util.shrike.ShrikeUtil;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.shrike.shrikeBT.ExceptionHandler;
import com.ibm.wala.shrike.shrikeCT.InvalidClassFileException;
import com.ibm.wala.ssa.ISSABasicBlock;
import com.ibm.wala.ssa.SSACFG;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.types.ClassLoaderReference;
import com.ibm.wala.types.TypeReference;

/// Maps a native failure back to its first matching Java exception handler.
/// The exception table gives priority and the SSA graph supplies the handler's incoming values.
public final class ExceptionHandlers {
    private static final List<TypeReference> FAILURES = List.of(
            TypeReference.JavaLangArithmeticException, TypeReference.JavaLangArrayIndexOutOfBoundsException,
            TypeReference.JavaLangNegativeArraySizeException, TypeReference.JavaLangOutOfMemoryError,
            TypeReference.JavaLangNullPointerException, TypeReference.JavaLangExceptionInInitializerError,
            TypeReference.findOrCreate(ClassLoaderReference.Primordial, "Ljava/lang/NoClassDefFoundError"));

    private final SSACFG cfg;
    private final ExceptionHandler[][] table;

    /// Reads the ordered handler ranges for one method.
    ///
    /// @param node application bytecode method
    public ExceptionHandlers(CGNode node) {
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
        for (int i = 0; i < FAILURES.size(); i++)
            if (FAILURES.get(i).getName().equals(type.getName())) return i + 2;
        return 0;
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
        if (status < 2 || status >= FAILURES.size() + 2)
            throw new IllegalArgumentException("Unknown Java failure status " + status);
        var thrown = hierarchy.lookupClass(FAILURES.get(status - 2));
        for (var handler : handlers) {
            var name = handler.getCatchClass();
            if (name != null) {
                var caught = hierarchy.lookupClass(ShrikeUtil.makeTypeReference(loader, name));
                if (caught == null) throw new IllegalArgumentException("Unresolved catch type " + name);
                if (!hierarchy.isAssignableFrom(caught, thrown)) continue;
            }
            var source = cfg.getBlockForInstruction(index);
            var target = cfg.getBlockForInstruction(handler.getHandler());
            // A later throwing instruction in the same block can have different incoming locals.
            if (source.getLastInstructionIndex() != index || !cfg.hasExceptionalEdge(source, target)
                    || !(target instanceof SSACFG.ExceptionHandlerBasicBlock block) || block.getCatchInstruction() == null)
                throw new IllegalArgumentException("Missing WALA exception edge for " + thrown.getName()
                        + " in " + method.getSignature() + " at bytecode " + cfg.getProgramCounter(index));
            return target;
        }
        return null;
    }
}
