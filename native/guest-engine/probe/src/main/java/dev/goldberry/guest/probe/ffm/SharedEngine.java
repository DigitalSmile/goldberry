package dev.goldberry.guest.probe.ffm;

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
public final class SharedEngine {
    private SharedEngine() {}

    /// Call once per process. The launcher grants this module native access
    /// for the platform thread check and the trusted engine's C entry point.
    /// The engine may exit without returning.
    @SuppressWarnings("restricted")
    public static int run(Path directory, String... args) throws Throwable {
        var linker = Linker.nativeLinker();
        if (System.getProperty("os.name").startsWith("Mac")) {
            // Reims enters CFRunLoopRun on Darwin. Check before library
            // constructors initialize thread-local state.
            var initial = linker.downcallHandle(linker.defaultLookup().findOrThrow("pthread_main_np"),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT));
            if ((int) initial.invokeExact() != 1) {
                throw new IllegalStateException("The Mac worker requires -XstartOnFirstThread.");
            }
        }
        var arena = Arena.global();
        var path = directory.resolve(System.mapLibraryName(args[0])).toAbsolutePath();
        var library = SymbolLookup.libraryLookup(path, arena);
        var main = linker.downcallHandle(library.findOrThrow("main"),
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        int argc = args.length;
        var argv = arena.allocate(ValueLayout.ADDRESS, argc + 1L);
        for (int i = 0; i < argc; i++) {
            argv.setAtIndex(ValueLayout.ADDRESS, i, arena.allocateFrom(args[i]));
        }
        argv.setAtIndex(ValueLayout.ADDRESS, argc, MemorySegment.NULL);
        return (int) main.invokeExact(argc, argv);
    }
}
