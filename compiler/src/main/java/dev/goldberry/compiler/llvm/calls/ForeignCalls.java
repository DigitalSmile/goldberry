package dev.goldberry.compiler.llvm.calls;

import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.llvm.ir.FloatingEnvironment;
import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.method.ExceptionFlow;
import dev.goldberry.compiler.llvm.method.MethodFrame;
import dev.goldberry.compiler.llvm.module.KernelModule;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Close;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Downcall;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Library;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Presence;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Scope;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Site;
import dev.goldberry.compiler.wala.foreign.ForeignBindings.Symbol;

/// Emits the same scalar C prototype for link-time and arena-owned runtime addresses.
///
/// @hidden
public final class ForeignCalls {
    private final KernelModule module;
    private final Llvm llvm;
    private final Map<String, MemorySegment> linked = new HashMap<>();
    private final Map<String, String> libraries = new HashMap<>();
    private final Map<Symbol, MemorySegment> addresses = new IdentityHashMap<>();
    private final MemorySegment lookup, scoped, open, close, load;

    public ForeignCalls(KernelModule module, boolean runtime) {
        this.module = module;
        llvm = module.llvm;
        var ptr = llvm.ptr;
        lookup = runtime ? llvm.function("gb_rt_lookup", ptr, ptr, ptr, ptr) : null;
        scoped = runtime ? llvm.function("gb_rt_scope_lookup", ptr, ptr, ptr, ptr, ptr) : null;
        open = runtime ? llvm.function("gb_rt_open_scope", ptr, ptr) : null;
        close = runtime ? llvm.function("gb_rt_close_scope", llvm.i32, ptr, ptr) : null;
        load = runtime ? llvm.function("gb_rt_open_library", llvm.i32, ptr, ptr, ptr) : null;
    }

    public void emit(MethodFrame method, ExceptionFlow failures, SSAInstruction op, Site binding) {
        MemorySegment resolved = null;
        for (var symbol : binding.lookups()) {
            var address = address(method, symbol);
            // Reuse only a dominating acquisition. Confined addresses need a fresh lifetime check.
            if (lookup != null && symbol.library().arena() == 0) addresses.put(symbol, address);
            if (symbol == binding.value()) resolved = address;
            if (symbol.failure() != null) {
                if (lookup != null || symbol.optional()) {
                    int kind = module.storage.types.status(symbol.failure());
                    llvm.require(method.function, present(address), () -> failures.fail(op, kind,
                            symbol.name() + " in " + symbol.library().name()));
                } else {
                    // Binding also requires exports of holders whose call method is never reached.
                    llvm.storeVolatile(address, method.callResult);
                }
            }
        }
        var result = switch (binding.value()) {
            case null -> null;
            case Library(var name, int arena) -> {
                if (lookup != null) {
                    var scope = arena == 0 ? llvm.zero(llvm.ptr) : method.values.get(arena);
                    var status = llvm.call(load, method.heap, scope, llvm.literal(name));
                    llvm.require(method.function, llvm.compare("eq", status, llvm.zero(llvm.i32)),
                            () -> failures.fail(op, 9, "Cannot load " + name));
                }
                yield null;
            }
            case Downcall call -> invoke(method, failures, op, call);
            case Scope(int number) -> {
                if (number == 0 || lookup == null) yield method.callResult;
                var scope = llvm.call(open, method.heap);
                llvm.require(method.function, present(scope), () -> failures.fail(op, 5));
                yield scope;
            }
            case Close(int number) -> {
                if (lookup != null) {
                    var status = llvm.call(close, method.heap, method.values.get(number));
                    llvm.require(method.function, llvm.compare("eq", status, llvm.zero(llvm.i32)), () -> failures.fail(op, 10));
                }
                yield null;
            }
            case Presence(var symbol, boolean found) -> llvm.cast("zext", llvm.compare(found ? "ne" : "eq",
                    address(method, symbol), llvm.zero(llvm.ptr)), llvm.i32);
            case Symbol symbol -> resolved != null ? resolved : address(method, symbol);
        };
        if (result != null && op.hasDef()) method.values.bind(op.getDef(), result);
    }

    private MemorySegment present(MemorySegment pointer) {
        return llvm.compare("ne", pointer, llvm.zero(llvm.ptr));
    }

    private MemorySegment address(MethodFrame method, Symbol symbol) {
        var library = symbol.library();
        if (lookup != null) {
            var acquired = addresses.get(symbol);
            if (acquired != null) return acquired;
            var path = llvm.literal(library.name());
            var name = llvm.literal(symbol.name());
            return library.arena() == 0 ? llvm.call(lookup, method.heap, path, name)
                    : llvm.call(scoped, method.heap, method.values.get(library.arena()), path, name);
        }
        var previous = libraries.putIfAbsent(symbol.name(), library.name());
        if (previous != null && !previous.equals(library.name()))
            throw new IllegalArgumentException("Ambiguous linked symbol " + symbol.name());
        return linked.computeIfAbsent(symbol.name(), name -> {
            var shape = module.program.foreign().signature(symbol);
            var result = shape == null || shape.result() == TypeReference.Void ? llvm.voidType : module.type(shape.result());
            var parameters = shape == null ? new MemorySegment[0]
                    : shape.arguments().stream().map(module::type).toArray(MemorySegment[]::new);
            return llvm.external(name, module.program.foreign().optional(symbol), result, parameters);
        });
    }

    private MemorySegment invoke(MethodFrame method, ExceptionFlow failures, SSAInstruction op, Downcall call) {
        var address = address(method, call.symbol());
        if (lookup != null || call.symbol().failure() == null)
            llvm.require(method.function, present(address), () -> failures.fail(op, 6));
        var signature = call.signature();
        var arguments = new MemorySegment[signature.arguments().size()];
        for (int i = 0; i < arguments.length; i++) {
            arguments[i] = method.values.get(op.getUse(call.firstArgument() + i));
            if (!llvm.typeOf(arguments[i]).equals(module.type(signature.arguments().get(i))))
                throw new IllegalArgumentException("Invalid native argument " + i);
        }
        var result = signature.result() == TypeReference.Void ? llvm.voidType : module.type(signature.result());
        return FloatingEnvironment.preserve(llvm, () -> llvm.foreignCall(result, address, arguments));
    }
}
