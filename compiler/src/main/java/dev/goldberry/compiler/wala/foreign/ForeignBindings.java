package dev.goldberry.compiler.wala.foreign;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.ipa.callgraph.AnalysisCacheImpl;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.types.ClassLoaderReference;
import com.ibm.wala.types.TypeReference;

/// Facts about foreign bindings keyed by the original WALA method and instruction.
///
/// @hidden
public final class ForeignBindings {
    public static final TypeReference MISSING_SYMBOL =
            TypeReference.findOrCreate(ClassLoaderReference.Primordial, "Ljava/util/NoSuchElementException");
    public static final TypeReference LINK_ERROR =
            TypeReference.findOrCreate(ClassLoaderReference.Primordial, "Ljava/lang/UnsatisfiedLinkError");

    /// An observed binding value or use requiring target code.
    public sealed interface Value permits Library, Symbol, Downcall, Presence, Scope, Close {}

    /// A library requested by the application.
    ///
    /// @param name literal library name or path
    /// @param arena local scope value number, or zero for the global arena
    public record Library(String name, int arena) implements Value {}

    /// A lookup with the failure behavior of its Java use.
    ///
    /// @param library defining library and lifetime
    /// @param name literal export name
    /// @param failure exception on absence, or null for an optional result
    /// @param optional whether the symbol may remain unresolved at link time
    public record Symbol(Library library, String name, TypeReference failure, boolean optional) implements Value {}

    /// A validated default-ABI function descriptor.
    ///
    /// @param result scalar result or void
    /// @param arguments native parameters without the target address
    public record Signature(TypeReference result, List<TypeReference> arguments) {}

    /// An exact call at the original invocation site.
    ///
    /// @param symbol resolved target
    /// @param signature checked native carriers
    /// @param firstArgument index of the first native argument in the invocation's WALA uses
    public record Downcall(Symbol symbol, Signature signature, int firstArgument) implements Value {}

    /// A test of an optional symbol.
    ///
    /// @param symbol export being tested
    /// @param present true for isPresent, false for isEmpty
    public record Presence(Symbol symbol, boolean present) implements Value {}

    /// An arena created in this method.
    ///
    /// @param number scope value number, or zero for the global arena
    public record Scope(int number) implements Value {}

    /// The end of a confined arena's lifetime.
    ///
    /// @param number scope value number
    public record Close(int number) implements Value {}

    /// Effects of a binding instruction after folding its metadata.
    ///
    /// @param lookups symbol acquisitions in evaluation order
    /// @param value binding fact, or null for an erased metadata operation
    /// @param initialize class requiring an active-use guard, if any
    public record Site(List<Symbol> lookups, Value value, IClass initialize) {}

    private final Map<IMethod, Map<Integer, Site>> sites = new HashMap<>();
    private final Map<SymbolKey, Signature> signatures = new HashMap<>();
    private final Set<SymbolKey> required = new HashSet<>();
    private record SymbolKey(String library, String symbol) {}

    public void analyze(CGNode node, AnalysisCacheImpl cache) {
        var local = new HashMap<Integer, Site>();
        new BindingAnalysis(cache, node.getIR()).analyze(node, local);
        if (!local.isEmpty()) sites.put(node.getMethod(), local);
        local.forEach((index, site) -> {
            for (var symbol : site.lookups)
                if (!symbol.optional) required.add(new SymbolKey(symbol.library.name, symbol.name));
            if (site.value instanceof Downcall(var symbol, var signature, _)) {
                var key = new SymbolKey(symbol.library.name, symbol.name);
                var old = signatures.putIfAbsent(key, signature);
                if (old != null && !old.equals(signature))
                    throw new IllegalArgumentException("Conflicting foreign signatures for " + key
                            + " in " + node.getMethod().getSignature() + " at bytecode "
                            + node.getIR().getControlFlowGraph().getProgramCounter(index));
            }
        });
    }

    public Signature signature(Symbol symbol) {
        return signatures.get(new SymbolKey(symbol.library.name, symbol.name));
    }

    public boolean optional(Symbol symbol) {
        return !required.contains(new SymbolKey(symbol.library.name, symbol.name));
    }

    public Site site(CGNode node, SSAInstruction instruction) {
        var local = sites.get(node.getMethod());
        return local == null || instruction == null ? null : local.get(instruction.iIndex());
    }

    public boolean isEmpty() {
        return sites.isEmpty();
    }
}
