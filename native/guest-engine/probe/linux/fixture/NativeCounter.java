package dev.goldberry.counter;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Path;

import dev.goldberry.bind.Property;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Runs the counter through two adjacent shared libraries and a Java callback.
public final class NativeCounter {
    public static void main(String[] args) throws Throwable {
        boolean test = args.length == 1 && args[0].equals("--test");
        var count = Property.of(test ? 20 : 0);
        var library = Path.of("/proc/self/exe").toRealPath().resolveSibling("libcounter.so");
        try (var arena = Arena.ofConfined()) {
            var linker = Linker.nativeLinker();
            var nativeCount = linker.downcallHandle(SymbolLookup.libraryLookup(library, arena).findOrThrow("count"),
                    FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS));
            var increment = MethodHandles.lookup().findStatic(
                    NativeCounter.class, "increment", MethodType.methodType(int.class, int.class));
            var callback = linker.upcallStub(increment, FunctionDescriptor.of(JAVA_INT, JAVA_INT), arena);
            count.set((int) nativeCount.invokeExact((int) count.get(), callback));
        }
        if (count.get() != (test ? 41 : 1)) {
            throw new AssertionError(count.get());
        }
        System.out.println("Goldberry counter = " + count.get());
    }

    private static int increment(int value) {
        return value + 1;
    }
}
