# Native runtime kernel

This opt-in C17 library starts [libuv workers](https://docs.libuv.org/en/v1.x/threading.html)
and manages a private application heap using [rpmalloc](https://github.com/mjansson/rpmalloc).
It builds outside the Java compiler JAR. The compiler chooses storage
from the reachable Java code. Every object exposes the same worker
entry. Self-contained objects also support direct calls to `kernel`.

## Build and run

Use JDK 25 and LLVM 21 to [emit the Score example](../README.md#compile-a-kernel).
Keep the same shell so `$work/out/kernel.o` points to the object.
Put Zig 0.15.2, CMake 3.28 or newer and Ninja on `PATH`. Run from the
repository root on Linux x64.

```bash
cmake -S compiler/runtime -B "$work/out" -G Ninja -DCMAKE_BUILD_TYPE=Release
cmake --build "$work/out" --parallel 2
ctest --test-dir "$work/out" --output-on-failure
"$work/out/gb_run" 5 7
```

Expect `162`. CMake uses `zig cc -std=c17` for the runtime and picks up
`kernel.o` in the build directory at configure time. The existing
`KERNEL_OBJECT` file path can point to an object elsewhere. Without an
object CMake builds the static library and tests alone. Match the object's
architecture, OS and C ABI to the linker target. The build stages dependency
notices under `notices/` beside the executable.

Recompile older objects that only export `kernel` before linking them
with the worker. Existing direct callers can still use that symbol.

The first configure fetches SHA-256-pinned source archives for
[rpmalloc 2.0.1](https://github.com/mjansson/rpmalloc/tree/2.0.1)
and [libuv 1.53.0](https://github.com/libuv/libuv/releases/tag/v1.53.0).
For offline builds pass `-DRPMALLOC_URL=/absolute/path/rpmalloc.tar.gz`
and `-DLIBUV_URL=/absolute/path/libuv.tar.gz` using the same archives as
[the build](CMakeLists.txt). The hashes still apply.

## Runtime ABI

The runtime exports `gb_rt_*` services. Before starting an application,
compare `gb_rt_abi_version()` with `GB_RT_ABI_VERSION` from
[gb_runtime.h](include/gb_runtime.h). The CLI checks this before starting
a worker. Embedded hosts should do the same.

Generated objects that import these services call `gb_rt_require_abi_1`
at entry. A runtime without that symbol fails a strict link. With a
missing or incompatible heap the entry returns a negative status and
leaves both the caller's result and the previous failure untouched.
Successful entry clears the previous failure before any allocation.
The separate `gb_managed_v1` entry convention stays the same. A
self-contained kernel still has no runtime imports.

**Migration.** Replace the `gb_rt_v1_` prefix in C callers with `gb_rt_`.
Rebuild the C runtime and hosts, regenerate managed objects and relink.
No compatibility aliases are provided for the old service names.
[Compatibility checks](../../docs/verification.md#runtime-abi-guard)

## Foreign libraries

An object compiled with [runtime lookup](../README.md#foreign-downcalls)
uses the additional ABI 1 services in [gb_foreign.h](include/gb_foreign.h).
Rebuild the runtime before linking these objects. The loader uses libuv.
On musl, link a dynamic executable with a matching dynamic loader.

Register trusted file paths in the application callback, before calling
`gb_rt_call`. For the [test entry](../src/test/java/dev/goldberry/compiler/runtime/ForeignCalls.java),
the two names are `goldberry` and `png`. Check each registration result.

```c
int32_t status = gb_rt_library(application, "goldberry", goldberry_path);
if (status != GB_SUCCESS) return status;
status = gb_rt_library(application, "png", png_path);
if (status != GB_SUCCESS) return status;
```

The application copies both strings. Unmapped names go to the platform
loader. An application keeps global libraries open across workers.
Confined lookups belong to their creating worker and close with the arena.
Worker exit closes outstanding confined scopes. The loader invalidates
addresses before releasing each handle, including on failure. A platform
may retain the mapped image and its global data after close.

Use `gb_rt_lookup_error(heap)` on the worker to inspect the last loader
diagnostic before the next operation. The text is borrowed. The
[worker driver](test/foreign_calls_test.c) uses `gb_rt_lookup_count` to
check the number of distinct symbol resolutions, including misses.
[Hardware results](../../docs/verification.md#automatic-ffm-downcalls)

## Managed arrays

This example uses
[`KeepAlive`](../src/test/java/dev/goldberry/compiler/runtime/KeepAlive.java),
which reads its first array after a helper allocates a second one.

```bash
work=$(mktemp -d)
entry='dev.goldberry.compiler.runtime.KeepAlive.run(II)I'
./gradlew -Pgoldberry.skipNative=true :compiler:testClasses :compiler:walaOnlyCompile \
    --args="x86_64-linux-gnu $entry compiler/build/classes/java/test $work/out"
cmake -S compiler/runtime -B "$work/out" -G Ninja -DCMAKE_BUILD_TYPE=Release
cmake --build "$work/out" --parallel 2
cmake --build "$work/out" --target keep_alive_test
ctest --test-dir "$work/out" --output-on-failure
"$work/out/keep_alive_test"
"$work/out/gb_run" 1 7
"$work/out/gb_run" 2 7
```

Expect `14` and `7`. The [fixture test](test/keep_alive_test.c) limits the
heap to 160 bytes so the helper must collect. It checks that
both the caller's array and a native parent root survive, then reclaims all
three objects. A separate call exhausts the heap inside the helper.

Run `bash compiler/runtime/test/link.sh` with a populated Gradle cache,
`JAVA_HOME` and `LLVM_LIBRARY` set, and `nm` and `cc` on `PATH`. Linux
also uses `objcopy` to test an incompatible ABI. The script
accepts the same archive options. It compiles both fixtures and the QR
encoder's original `GaloisField.multiply` through WALA. A
[standalone C test](test/qr_test.c) compares all 65,536 byte pairs with
shift-and-reduce multiplication, then checks short-circuit evaluation and
the result sentinel on invalid indices. The script runs the QR kernel on
the worker too. On Linux it verifies that both scalar objects link without
a runtime and the managed object requires its heap provider. A loop
allocates 32 MiB in a 16 MiB heap and checks that the first array survives
when the allocation site is reused. [Lifetime tests](../src/test/java/dev/goldberry/compiler/runtime/ArrayLifetime.java)
also replace a large array after its last read, swap two live arrays
and keep a static table reachable across collection.

### Copy and clone services

Rebuild the runtime when linking newly compiled managed arrays. The
[array services](include/gb_runtime.h) use `gb_rt_alloc_array` for
`int[]`, `byte[]` and reference arrays. Boolean, short and char arrays
require `gb_rt_alloc_narrow_array`. An older ABI 1 provider rejects
this import at link time. Both allocators record a length and a distinct
component code, so even a zero-length copy between different primitive
kinds fails. The existing `gb_rt_alloc` remains available for raw
payloads. Reference arrays have a traced slot for
each element. The first scalar word holds the immutable length.
Only managed object headers and null may enter reference slots.

`gb_rt_arraycopy` and `gb_rt_array_store` cannot collect.
The compiled module supplies a synchronous `gb_accepts` predicate for
throwable subtypes. A failed store returns `GB_APPLICATION_EXCEPTION`
and the generated code raises `ArrayStoreException`. The
[worker test](test/array_copies_test.c) checks the copied prefix and
the untouched result slot on an uncaught failure.

`gb_rt_array_clone` roots the source during allocation. It copies the
slots and scalar payload into a fresh object. It returns null on exhaustion
or a non-array argument. Generated code checks the receiver for null
before calling this service.

## Embedding contract

Link the CMake target `gb_runtime` to include its static dependencies.
Use [gb_runtime.h](include/gb_runtime.h) from a trusted native caller.
`gb_rt_run(entry, argument, heap_bytes)` runs one worker in a fresh
application. To reuse class state across workers, call
`gb_rt_application(session, argument, heap_bytes)`. The host callback
`session` runs on the calling thread.

```c
static int32_t session(gb_application *app, void *argument) {
    int32_t status = gb_rt_call(app, initialize, argument);
    if (status != 0) return status;
    return gb_rt_call(app, exercise, argument);
}
```

Each call starts a new worker and waits for it to finish. Keep the
argument alive through return. Calls may come from different host
threads. Only one worker at a time may access the application heap.
Nested and overlapping calls fail immediately with `UV_EBUSY`.
Join every submitting thread before the host callback returns. Its
return ends the application and invalidates the application handle.

One application owns rpmalloc for its entire lifetime. Overlapping or
nested application launches fail. Do not share that allocator instance
with another user. Standard libc allocation remains unchanged.

The heap budget counts requested object bytes, reference slots and
headers. It excludes allocator bookkeeping. Each object has zeroed slots
followed by scalar data. Keep references only in the slots and in the
explicit `gb_frame` chain supplied at allocation or collection. Every
slot must contain null or a live object from the same heap. Native locals
and scalar data are invisible to the collector. Use the requested data
length when accessing the payload. A worker collects unreachable
objects before exiting. Pointers expire when their object is reclaimed
or the application ends.

Generated frames reserve space for the largest live set. At each
allocation or call the collector sees only the first `count` slots.
A callee publishes its live parameters before running class initialization.
No collection can occur between a successful return and the caller loading
the result.

The collector runs on allocation pressure and explicit requests. It
marks live objects without moving them, frees unreachable cycles and
returns the number of objects freed. Allocation returns null on invalid
size or exhaustion.

### Class state and exceptions

Each CLI invocation starts a fresh application. The
[state test](test/state_test.c) calls the [same Java entry](../src/test/java/dev/goldberry/compiler/runtime/WorkerState.java)
from two successive workers, then repeats the sequence in a fresh
application. Run it from the repository root with the same environment
as the managed array example.

```bash
work=$(mktemp -d)
entry='dev.goldberry.compiler.runtime.WorkerState.run(II)I'
./gradlew -Pgoldberry.skipNative=true :compiler:testClasses :compiler:walaOnlyCompile \
    --args="x86_64-linux-gnu $entry compiler/build/classes/java/test $work/out"
cmake -S compiler/runtime -B "$work/out" -G Ninja -DCMAKE_BUILD_TYPE=Release
cmake --build "$work/out" --target state_test --parallel 2
"$work/out/state_test"
```

Each application hosts one compiled program. Its first successful
`gb_rt_state(heap, roots, references, bytes)` call reserves a zeroed
object against the heap budget. Subsequent calls return the same object
across workers. A different slot count or payload size
returns null and leaves the original state intact. Store managed static
references in its slots. The collector traces the state even when every
caller frame has returned. At shutdown the application releases this root and
collects all remaining objects, including cycles. A new launch starts
with no class state.

`gb_rt_exception(heap, roots, status)` accepts statuses 2 through 8.
It creates a fresh throwable for each call while storage is available.
Invalid statuses return null. If allocation fails, the worker supplies
a reserved `OutOfMemoryError` outside the heap budget. Read the actual
`int32_t` status through `gb_rt_data` before selecting a handler and
treat the payload as read-only. Both services can collect. Publish all
live references, including a pending throwable, before calling either.

### Throwable objects and stack traces

[gb_throwable.h](include/gb_throwable.h) exposes the throwable services.
`gb_rt_throwable` constructs a fresh object and returns null on allocation
failure. `gb_rt_failure` creates an implicit failure and falls back to
the reserved `OutOfMemoryError` if the heap cannot hold the snapshot.
Read the dispatch identifier from the first `int32_t` of `gb_rt_data`.
Use `gb_rt_fields` for additional scalar fields. The first application
reference slot is `GB_THROWABLE_REFS`. The collector follows the cause,
suppressed exceptions and application references, including cycles.

Construction copies each `gb_trace` from the current method through its
callers. Rethrowing preserves this snapshot. Supply class, method, file
and message strings as immutable UTF-8 literals that remain valid for the
application lifetime. The embedded NUL encoding is `C0 80`. A null file
or negative line records missing source information.
`gb_rt_stack_array` and `gb_rt_suppressed_array` each return a fresh
array with an `int32_t` length in the scalar payload and one traced slot
per element. The stack elements hold copies of individual `gb_trace`
records. Both array operations and suppression list growth can collect.
Publish other live references in the caller's root frame before calling.

`gb_rt_from_cause` sets the cause and derives the detail message for
`Throwable(Throwable)`. A null cause yields a null message. Otherwise the
message is the cause's class name, followed by `: ` and the cause's message
when present. Generated code can keep the text after both throwables die.
Until strings have independent managed lifetimes, the application retains
one copy of each distinct composed message against its heap budget through
shutdown. Equal composed messages share an address. Use content comparison
for these strings.

Inspect `gb_rt_last(heap)` on the active worker after an uncaught
failure. The generated entry uses `gb_rt_pending` to record the object.
The [ABI guard](#runtime-abi) clears this root on the next valid entry.
The CLI prints the available
stack, suppressed exceptions and cause chain to stderr before the failure
status. The [native tests](test/throwable_test.c) exercise these references
under collection pressure and on an exhausted heap.

### Worker entry

For kernels with [floating-point arithmetic](../README.md#floating-point-values),
both exported entries run Java with nearest-even rounding and gradual
underflow. They restore the caller's floating-point control and status
on success and failure. The CMake host links the platform math library.
Keep the Windows Universal CRT import libraries available when linking
objects that use fused multiply-add.

The CLI adapter calls `gb_managed_v1(heap, parent, x, y, result)` with a
16 MiB budget and a null parent. A native caller with live references
must pass its current frame. The generated code stores each primitive
array's length in the first 32-bit word of the scalar payload, followed
by one word per element. [Narrow values](../README.md#narrow-primitive-values)
occupy those words after sign extension or zero extension.
[Class mirrors](../README.md#class-mirrors), module and loader references
have permanent addresses in the compiled module. Keep them in scalar
storage outside the root chain. The generated code uses the existing
array component and throwable kind services to resolve runtime classes.
The result slot must be writable and aligned for `int32_t`.
Only success writes to it.

| Exit status | Meaning |
|---|---|
| 0 | Success, signed result on stdout |
| 1 | Invalid arguments or host failure |
| 2 | Division or remainder by zero |
| 3 | Array index out of bounds |
| 4 | Negative array length |
| 5 | Allocation failed |
| 6 | Null array reference or null throw |
| 7 | `ExceptionInInitializerError` |
| 8 | `NoClassDefFoundError` on subsequent use of a failed class |
| 9 | `IllegalArgumentException` |
| 10 | `IllegalStateException` |
| 11 | `ClassCastException` |
| 12 | Other uncaught throwable. Inspect its class with `gb_rt_class_name`. |

The object uses private type numbers for dispatch and returns 12 for
those failures at the public boundary. A self-contained object calls
the worker's diagnostic callback through the versioned heap prefix.
It can still be linked independently. If the heap cannot hold a scalar
diagnostic, the original status is available without a trace.

[Verification](../../docs/verification.md#throwables-and-application-state)
