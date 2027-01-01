package dev.goldberry.compiler.wala.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import com.ibm.wala.ipa.cha.IClassHierarchy;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.wala.Program;
import dev.goldberry.compiler.wala.exceptions.ThrowableTypes;

/// Concrete array components in one program. The runtime reserves negative
/// codes for primitives and the first three positive codes for built-in references.
public final class ArrayTypes {
    // Negative one-based indices match the primitive component codes in the runtime.
    static final List<TypeReference> SCALARS = List.of(TypeReference.IntArray, TypeReference.ByteArray,
            TypeReference.BooleanArray, TypeReference.ShortArray, TypeReference.CharArray);

    private final IClassHierarchy hierarchy;
    private final ThrowableTypes types;
    private final List<TypeReference> components = new ArrayList<>(List.of(
            TypeReference.JavaLangThrowable, TypeReference.JavaLangStackTraceElement, TypeReference.JavaLangObject));

    /// Registers the concrete throwable array types reachable from this entry.
    ///
    /// @param program reachable allocation sites
    /// @param types throwable layouts in this program
    public ArrayTypes(Program program, ThrowableTypes types) {
        this.hierarchy = program.graph().getClassHierarchy();
        this.types = types;
        for (var node : program.nodes()) {
            for (var op : node.getIR().getInstructions()) {
                if (!(op instanceof SSANewInstruction allocation && allocation.getConcreteType().isArrayType())) continue;
                var element = allocation.getConcreteType().getArrayElementType();
                if (!types.isThrowable(element)) continue;
                var resolved = hierarchy.lookupClass(element).getReference();
                if (!components.contains(resolved)) components.add(resolved);
            }
        }
    }

    /// {@return whether the compiler can represent this array type, including a widened reference}
    ///
    /// @param type declared type
    public boolean supports(TypeReference type) {
        if (!type.isArrayType()) return false;
        var element = type.getArrayElementType();
        return HeapAnalysis.scalarArray(type) || types.isThrowable(element)
                || element.getName().equals(TypeReference.JavaLangObject.getName())
                || element.getName().equals(TypeReference.JavaLangStackTraceElement.getName());
    }

    /// {@return the component code for a concrete allocation}
    ///
    /// @param type allocated array type
    public int component(TypeReference type) {
        int scalar = SCALARS.indexOf(type);
        if (scalar >= 0) return -1 - scalar;
        var element = hierarchy.lookupClass(type.getArrayElementType());
        int code = components.indexOf(element.getReference()) + 1;
        if (code == 0) throw new IllegalArgumentException("Unknown array component " + type);
        return code;
    }

    /// {@return the allocated throwable subtypes that require a program-specific store check}
    public List<TypeReference> checkedComponents() {
        return List.copyOf(components.subList(3, components.size()));
    }

    /// {@return the concrete array types identified by runtime component codes}
    public List<TypeReference> concrete() {
        var result = new ArrayList<>(SCALARS);
        for (var component : components) result.add(component.getArrayTypeForElementType());
        return result;
    }

    /// {@return component codes assignable to an array cast or type test}
    ///
    /// @param type requested array type
    public int[] matching(TypeReference type) {
        if (HeapAnalysis.scalarArray(type)) return new int[]{component(type)};
        var target = hierarchy.lookupClass(type.getArrayElementType());
        return IntStream.rangeClosed(1, components.size())
                .filter(code -> hierarchy.isAssignableFrom(target, hierarchy.lookupClass(components.get(code - 1))))
                .toArray();
    }
}
