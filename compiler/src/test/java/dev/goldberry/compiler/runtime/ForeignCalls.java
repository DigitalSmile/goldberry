package dev.goldberry.compiler.runtime;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;

import dev.goldberry.natives.calls.ShimCalls;

/// The same three downcalls with process-wide and confined library lifetimes.
@SuppressWarnings("restricted")
public final class ForeignCalls {
    private ForeignCalls() {}

    public static int run(int op, int x) throws Throwable {
        var shim = ShimCalls.bind(SymbolLookup.libraryLookup("goldberry", Arena.global()));
        var png = SymbolLookup.libraryLookup("png", Arena.global());
        var version = Linker.nativeLinker().downcallHandle(png.findOrThrow("png_access_version_number"),
                FunctionDescriptor.of(JAVA_INT));
        return switch (op) {
            case 0 -> shim.abiVersion().call();
            case 1 -> shim.layoutCount().call();
            case 2 -> (int) version.invokeExact();
            default -> -1;
        };
    }

    public static int confined(int op, int x) throws Throwable {
        try (var arena = Arena.ofConfined()) {
            var shim = ShimCalls.bind(SymbolLookup.libraryLookup("goldberry", arena));
            var png = SymbolLookup.libraryLookup("png", arena);
            var version = Linker.nativeLinker().downcallHandle(png.findOrThrow("png_access_version_number"),
                    FunctionDescriptor.of(JAVA_INT));
            return switch (op) {
                case 0 -> shim.abiVersion().call();
                case 1 -> shim.layoutCount().call();
                case 2 -> (int) version.invokeExact();
                default -> -1;
            };
        }
    }
}
