package dev.goldberry.guest.probe;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.nio.file.Path;

/// Runs one trusted shared executable on the initial Java platform thread.
/// The library can call exit or retain argv until process shutdown. Keep both
/// alive for the lifetime of this disposable JVM.
final class EngineWorker {
    private EngineWorker() {}

    public static void main(String[] args) throws Throwable {
        var arena = Arena.global();
        var path = Path.of(args[0]).resolve(System.mapLibraryName(args[1])).toAbsolutePath();
        var library = SymbolLookup.libraryLookup(path, arena);
        var main = Linker.nativeLinker().downcallHandle(library.findOrThrow("main"),
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        int argc = args.length - 1;
        var argv = arena.allocate(ValueLayout.ADDRESS, argc + 1L);
        for (int i = 0; i < argc; i++) {
            argv.setAtIndex(ValueLayout.ADDRESS, i, arena.allocateFrom(args[i + 1]));
        }
        argv.setAtIndex(ValueLayout.ADDRESS, argc, MemorySegment.NULL);
        System.exit((int) main.invokeExact(argc, argv));
    }
}
