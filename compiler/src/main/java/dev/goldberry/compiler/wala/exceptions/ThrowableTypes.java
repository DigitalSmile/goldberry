package dev.goldberry.compiler.wala.exceptions;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.ipa.cha.IClassHierarchy;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.types.ClassLoaderReference;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.wala.Program;
import dev.goldberry.compiler.wala.foreign.ForeignBindings;

/// Concrete throwable types reachable in one compiled program. Values 2 through 12
/// identify built-in failures. The public entry folds all other failures into status 12.
public final class ThrowableTypes {
    private static final List<TypeReference> BUILTINS = List.of(
            TypeReference.JavaLangArithmeticException, TypeReference.JavaLangArrayIndexOutOfBoundsException,
            TypeReference.JavaLangNegativeArraySizeException, TypeReference.JavaLangOutOfMemoryError,
            TypeReference.JavaLangNullPointerException, TypeReference.JavaLangExceptionInInitializerError,
            javaType("NoClassDefFoundError"), javaType("IllegalArgumentException"),
            javaType("IllegalStateException"), javaType("ClassCastException"), TypeReference.JavaLangArrayStoreException);

    private final IClassHierarchy hierarchy;
    private final List<IClass> types = new ArrayList<>();

    /// Includes built-in failures and every throwable allocation in the reachable methods.
    ///
    /// @param program selected application and analysis roots
    public ThrowableTypes(Program program) {
        this(program.graph().getClassHierarchy());
        if (!program.foreign().isEmpty()) {
            types.add(hierarchy.lookupClass(ForeignBindings.MISSING_SYMBOL));
            types.add(hierarchy.lookupClass(ForeignBindings.LINK_ERROR));
        }
        for (var node : program.nodes()) {
            var ir = node.getIR();
            if (ir == null) continue;
            for (var op : ir.getInstructions()) {
                if (op instanceof SSANewInstruction allocation && isThrowable(allocation.getConcreteType())) {
                    var type = hierarchy.lookupClass(allocation.getConcreteType());
                    if (!types.contains(type)) types.add(type);
                }
            }
        }
    }

    ThrowableTypes(IClassHierarchy hierarchy) {
        this.hierarchy = hierarchy;
        for (var type : BUILTINS) types.add(hierarchy.lookupClass(type));
    }

    static int builtin(TypeReference type) {
        for (int i = 0; i < BUILTINS.size(); i++)
            if (BUILTINS.get(i).getName().equals(type.getName())) return i + 2;
        return 0;
    }

    private static TypeReference javaType(String name) {
        return TypeReference.findOrCreate(ClassLoaderReference.Primordial, "Ljava/lang/" + name);
    }

    /// {@return whether the class is assignable to Throwable}
    ///
    /// @param type declared reference
    public boolean isThrowable(TypeReference type) {
        if (!type.isClassType()) return false;
        var klass = hierarchy.lookupClass(type);
        return klass != null && hierarchy.isAssignableFrom(hierarchy.lookupClass(TypeReference.JavaLangThrowable), klass);
    }

    /// {@return the allocation's identifier, or zero for a non-throwable}
    ///
    /// @param type concrete allocated type
    public int status(TypeReference type) {
        int index = types.indexOf(hierarchy.lookupClass(type));
        return index < 0 ? 0 : index + 2;
    }

    /// {@return the concrete class for a failure or allocation}
    ///
    /// @param status internal identifier
    public IClass type(int status) {
        return types.get(status - 2);
    }

    /// {@return identifiers assignable to a particular catch or test type}
    ///
    /// @param target declared supertype
    public int[] matching(TypeReference target) {
        var base = hierarchy.lookupClass(target);
        if (base == null) throw new IllegalArgumentException("Unresolved type " + target);
        return IntStream.range(2, types.size() + 2).filter(i -> hierarchy.isAssignableFrom(base, type(i))).toArray();
    }
}
