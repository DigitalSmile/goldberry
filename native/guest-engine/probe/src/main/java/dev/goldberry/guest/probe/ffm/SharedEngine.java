package dev.goldberry.guest.probe.ffm;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;

/// Binds one trusted adapter on the initial platform thread of a disposable
/// worker. A library can call exit or retain argv until process shutdown.
/// Never unload the library or release its arguments in this JVM.
public final class SharedEngine {
    /// Exact version of the private C interface understood by this worker.
    public static final int ABI_VERSION = 1;

    private static final int MAX_ARGS = 256;
    private static final int MAX_BYTES = 65536;

    /// Features compiled into the library. HVF still needs a compatible
    /// machine and a launcher with the appropriate entitlements.
    public enum Capability {
        IMAGE(1), X86_64(2), AARCH64(4), TCG(8), HVF(16), VMAPPLE(32);

        private final int bit;

        Capability(int bit) {
            this.bit = bit;
        }

        private static Set<Capability> decode(int mask) {
            var features = EnumSet.noneOf(Capability.class);
            int unknown = mask;
            for (var capability : values()) {
                if ((mask & capability.bit) != 0) {
                    features.add(capability);
                    unknown &= ~capability.bit;
                }
            }
            int tools = Integer.bitCount(mask & (IMAGE.bit | X86_64.bit | AARCH64.bit));
            boolean armOnly = features.contains(HVF) || features.contains(VMAPPLE);
            if (unknown != 0 || tools != 1 || (armOnly && !features.contains(AARCH64))
                    || (features.contains(IMAGE) && features.size() > 1)) {
                throw new IllegalStateException("Invalid engine capabilities: " + mask);
            }
            return Set.copyOf(features);
        }
    }

    private static Path loaded;
    private static SharedEngine engine;

    private final Thread owner = Thread.currentThread();
    private final Set<Capability> features;
    private final MethodHandle entry;
    private boolean started;

    @SuppressWarnings("restricted")
    private SharedEngine(Path path) throws Throwable {
        var linker = Linker.nativeLinker();
        var query = FunctionDescriptor.of(ValueLayout.JAVA_INT);
        if (System.getProperty("os.name").startsWith("Mac")) {
            // Reims enters CFRunLoopRun on Darwin. Check before library
            // constructors initialize thread-local state.
            var initial = linker.downcallHandle(linker.defaultLookup().findOrThrow("pthread_main_np"), query);
            if ((int) initial.invokeExact() != 1) {
                throw new IllegalStateException("The Mac worker requires -XstartOnFirstThread.");
            }
        }
        var library = SymbolLookup.libraryLookup(path, Arena.global());
        var version = linker.downcallHandle(symbol(library, "gb_engine_abi_version"), query);
        int abi = (int) version.invokeExact();
        if (abi != ABI_VERSION) {
            throw new IllegalStateException("Expected engine ABI " + ABI_VERSION + ", got " + abi);
        }
        var capabilities = linker.downcallHandle(symbol(library, "gb_engine_capabilities"), query);
        features = Capability.decode((int) capabilities.invokeExact());
        entry = linker.downcallHandle(symbol(library, "gb_engine_run"),
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    }

    private static MemorySegment symbol(SymbolLookup library, String name) {
        return library.find(name).orElseThrow(
                () -> new IllegalStateException("Engine ABI " + ABI_VERSION + " requires " + name));
    }

    private static synchronized SharedEngine load(Path directory, String library) throws Throwable {
        if (Thread.currentThread().isVirtual()) {
            throw new IllegalStateException("A worker requires a platform thread.");
        }
        if (library == null || !library.matches("[a-zA-Z0-9_-]+")) {
            throw new IllegalArgumentException("Expected a library base name.");
        }
        var path = directory.resolve(System.mapLibraryName(library)).toAbsolutePath().normalize();
        if (loaded == null) {
            // A failed bind may have already run native constructors.
            loaded = path;
            engine = new SharedEngine(path);
        }
        if (engine == null || !loaded.equals(path) || engine.owner != Thread.currentThread()) {
            throw new IllegalStateException("Use a fresh worker for another engine or thread.");
        }
        return engine;
    }

    /// Check the ABI and report the compiled features before starting the
    /// engine. Any subsequent call must use the same library and thread.
    public static Set<Capability> capabilities(Path directory, String library) throws Throwable {
        return load(directory, library).features;
    }

    /// Run once without additional feature requirements. The engine may
    /// terminate the worker without returning.
    public static int run(Path directory, String... args) throws Throwable {
        return run(directory, Set.of(), args);
    }

    /// Start only if all requested features are present. The first argument
    /// names the library. Up to 256 arguments may consume at most 64 KiB
    /// of UTF-8 including terminators. The engine may exit without returning.
    public static int run(Path directory, Set<Capability> required, String... args) throws Throwable {
        if (args == null || args.length == 0 || args.length > MAX_ARGS) {
            throw new IllegalArgumentException("Expected 1 to " + MAX_ARGS + " engine arguments.");
        }
        var arguments = args.clone();
        validate(arguments);
        var adapter = load(directory, arguments[0]);
        if (adapter.started) {
            throw new IllegalStateException("The worker has already started its engine.");
        }
        if (!adapter.features.containsAll(required)) {
            throw new IllegalStateException("Required engine capabilities " + required + ", found " + adapter.features);
        }
        adapter.started = true;
        var arena = Arena.global();
        int argc = arguments.length;
        var argv = arena.allocate(ValueLayout.ADDRESS, argc + 1L);
        for (int i = 0; i < argc; i++) {
            argv.setAtIndex(ValueLayout.ADDRESS, i, arena.allocateFrom(arguments[i]));
        }
        argv.setAtIndex(ValueLayout.ADDRESS, argc, MemorySegment.NULL);
        return (int) adapter.entry.invokeExact(argc, argv);
    }

    private static void validate(String[] args) {
        var encoder = StandardCharsets.UTF_8.newEncoder();
        int remaining = MAX_BYTES;
        for (var arg : args) {
            if (arg == null || arg.length() >= remaining || arg.indexOf(0) >= 0 || !encoder.canEncode(arg)) {
                throw new IllegalArgumentException("Invalid or oversized UTF-8 engine argument.");
            }
            remaining -= arg.getBytes(StandardCharsets.UTF_8).length + 1;
            if (remaining < 0) {
                throw new IllegalArgumentException("Engine arguments exceed " + MAX_BYTES + " UTF-8 bytes.");
            }
        }
    }
}
