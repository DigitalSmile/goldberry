# Native runtime kernel

This opt-in C17 library starts one worker with [libuv](https://docs.libuv.org/en/v1.x/threading.html)
and manages a private heap using [rpmalloc](https://github.com/mjansson/rpmalloc).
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
`JAVA_HOME` and `LLVM_LIBRARY` set, and `nm` and `cc` on `PATH`. The script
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

## Embedding contract

Link the CMake target `gb_runtime` to include its static dependencies.
Use [gb_runtime.h](include/gb_runtime.h) from a trusted native caller.
`gb_rt_v1_run` owns rpmalloc for the duration of a synchronous launch.
Do not share that allocator instance with another user. Standard libc
allocation remains unchanged. The caller waits for the worker and keeps
its argument alive through return. Overlapping and nested launches fail.

The heap budget counts requested object bytes, reference slots and
headers. It excludes allocator bookkeeping. Each object has zeroed slots
followed by scalar data. Keep references only in the slots and in the
explicit `gb_frame` chain supplied at allocation or collection. Every
slot must contain null or a live object from the same heap. Native locals
and scalar data are invisible to the collector. Use the requested data
length when accessing the payload. All pointers expire when their object
is reclaimed or the worker exits.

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

Call `gb_managed_v1` repeatedly from the same worker callback to reuse
class state. Each CLI invocation starts a fresh worker. The
[state test](test/state_test.c) calls the [same Java entry](../src/test/java/dev/goldberry/compiler/runtime/WorkerState.java)
on two workers in succession. Run it from the repository root with
the same environment as the managed array example.

```bash
work=$(mktemp -d)
entry='dev.goldberry.compiler.runtime.WorkerState.run(II)I'
./gradlew -Pgoldberry.skipNative=true :compiler:testClasses :compiler:walaOnlyCompile \
    --args="x86_64-linux-gnu $entry compiler/build/classes/java/test $work/out"
cmake -S compiler/runtime -B "$work/out" -G Ninja -DCMAKE_BUILD_TYPE=Release
cmake --build "$work/out" --target state_test --parallel 2
"$work/out/state_test"
```

Each worker hosts one compiled program. Its first successful
`gb_rt_v1_state(heap, roots, references, bytes)` call reserves a zeroed
object against the heap budget. Subsequent calls return the same object
across entries on that worker. A different slot count or payload size
returns null and leaves the original state intact. Store managed static
references in its slots. The collector traces the state even when every
caller frame has returned. At shutdown the worker releases this root and
collects all remaining objects, including cycles. A new launch starts
with no class state.

`gb_rt_v1_exception(heap, roots, status)` accepts statuses 2 through 8.
It creates a fresh throwable for each call while storage is available.
Invalid statuses return null. If allocation fails, the worker supplies
a reserved `OutOfMemoryError` outside the heap budget. Read the actual
`int32_t` status through `gb_rt_v1_data` before selecting a handler and
treat the payload as read-only. Both services can collect. Publish all
live references, including a pending throwable, before calling either.

### Worker entry

The CLI adapter calls `gb_managed_v1(heap, parent, x, y, result)` with a
16 MiB budget and a null parent. A native caller with live references
must pass its current frame. The generated code stores each `int[]`
length in the first 32-bit word of the scalar payload, followed by the
elements. The result slot must be writable and aligned for `int32_t`.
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

[Verification](../../docs/verification.md#worker-state-and-exception-handling)
