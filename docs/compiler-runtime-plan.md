# Native runtime kernel plan

[Compiler plan](compiler-plan.md) · [Build and run](../compiler/runtime/README.md) ·
[Independent compiler reuse](compiler-reuse.md) ·
[ABI decision](snapshot/adr/0894-link-native-services-through-a-small-c-abi.md) ·
[Evidence](verification.md#native-runtime-kernel)

The runtime provides services that need state, memory ownership or an OS
operation. LLVM can generate calls, synchronization instructions and root
updates. It does not supply Java's object lifetime or thread semantics.
Keep language analysis in WALA and native services in C17 compiled by
`zig cc`.

## What runs today

```text
JDK 25 bytecode → WALA SSA → Java semantics → LLVM 21 → kernel.o
                                                            │
C17 worker and heap → zig cc → libgb_runtime.a ───────────────┤
rpmalloc + libuv + C17 command entry ────────────────────────┤
                                                            ↓
                                                   zig cc → gb_run
```

The [native entry](../compiler/runtime/src/main.c) parses two signed
integers. [The host](../compiler/runtime/src/worker.c) initializes
rpmalloc, starts a dedicated libuv thread to run the callback and joins it.
The callback calls the existing `kernel(x, y, result)`. The kernel can
also run without this host. It currently has no managed references.
The [heap tests](../compiler/runtime/test/runtime_test.c) exercise the
collector from C. Generated Java code does not yet call it.

## Ownership and ABI

The [C header](../compiler/runtime/include/gb_runtime.h) defines the
implemented `gb_rt_v1_*` symbols. Keep the runtime a separate CMake target.
Only a managed build should require these symbols in its generated object.

| Resource | Owner and lifetime | Contract |
|---|---|---|
| Process allocator | One launch through worker termination | Build [rpmalloc](https://github.com/mjansson/rpmalloc) with libc overrides disabled. Each worker attaches and detaches its own allocator state. Finalize after the last join. |
| Managed storage | One worker heap today | [The collector](../compiler/runtime/src/heap.c) owns every allocation. A reference slot holds a pointer to an object header. Scalar payloads are untraced. Never pass an interior pointer as a root. |
| Root frames | Native callback today, generated method activation in R1 | Caller frame, reference slots and slot count. On the current 64-bit targets their offsets are 0, 8 and 16 bytes. The frame occupies 24 bytes. Match these offsets against the LLVM target data layout. |
| Execution | The host owns its argument until `gb_rt_v1_run` returns | Negative values indicate host failure. A completed worker returns its callback status. Scalar status 0 commits the result, 2 reports integer division or remainder by zero. |
| Native handles | Future I/O loop or owning native stack | Keep foreign handles and managed references in separate tables. Closing a handle must release its managed roots exactly once. |

**Compiler boundary.** Keep `kernel` and its current ABI for independently
linkable objects. For a managed build, introduce a separate versioned
`gb_managed_v1` entry matching `gb_entry`. Start with a C adapter that
owns the argument and result layout. The adapter calls generated helpers
with a heap, the current root frame, Java arguments and a result slot.
Use private helper symbols. Check version, layout, argument widths and
alignment in both C and LLVM before exposing the entry. A mismatched
runtime must fail the link. Never silently substitute one mode for another.

## Native calls

Separate the signature from the address. The compiler knows the signature
for a declared function even when a library is selected at startup.
Use the target ABI to generate the following [LLVM calls](https://releases.llvm.org/21.1.0/docs/LangRef.html#call-instruction).

| Known at build time | Generated path |
|---|---|
| Signature and linked symbol | Call the external symbol directly. |
| Signature only | Resolve the symbol once per library lifetime. Call the cached pointer with its exact lowered function type. Invalidate it before unloading. |
| A finite set of signatures | Emit one typed adapter per required ABI shape. Select the adapter at binding time and reject an unknown descriptor. |
| Callback with user data | Emit a native entry for its signature and pass a stable context handle. Attach foreign threads and contain failures at the boundary. A callback without a context argument needs a separate lifetime and identity design. |
| Known variadic argument list | Apply the platform's default promotions and variadic ABI rules or use a fixed C wrapper. |

Do not introduce a libffi dependency. A genuinely unknown signature needs
a separate design decision. The current plan diagnoses it. Do not guess
the calling convention or cast an incompatible pointer.

Use [ForeignSurface](../native/libgoldberry/src/main/java/dev/goldberry/natives/metadata/ForeignSurface.java)
and the generated descriptors to check coverage. Include layout,
calling convention, variadic boundary and options in the binding key.
Keep segment bounds, lifetime, thread and root checks on all paths.
[Local call comparison](verification.md#native-call-options)

## Implementation sequence

### R0. Standalone native host and worker heap — implemented

The current collector is precise for the slots supplied by the caller.
It stops the sole mutator during a collection, marks iteratively using
links in object headers and sweeps unreachable objects through `rpfree`.
Allocation pressure triggers collection before reporting budget exhaustion.
Each worker exits through a final collection with no roots. No Java
thread, managed exception or application class state crosses launches.

Keep the C tests for transitive references, cycles, multiple root frames,
budget pressure, size overflow, nested launch rejection and worker reuse.
The [link test](../compiler/runtime/test/link.sh) is the end-to-end check
for the compiled scalar ABI.

### R1. First allocation from LLVM

1. Add the [managed test entry](compiler-plan.md#first-managed-call)
   alongside the bounded [QR kernel](compiler-plan.md#3-compile-the-qr-tables).
   Use a variable-length `int[]` whose elements are read after a helper
   allocates a second array. Keep the existing scalar entry unchanged.
2. Have WALA resolve the allocation type and uses. Use a conservative
   first root map with a zeroed slot for each reference definition and
   reference parameter in a method. Publish each result before the next
   allocating call. Pass the parent frame into helpers, including through
   loops and joins. Treat an unknown call as unsupported.
3. Lower length validation, checked byte counts and bounds in the semantic
   layer. Emit a call to `gb_rt_v1_alloc(heap, roots, 0, bytes)` for the
   length and elements of a primitive array. Store its length before use.
   A reference array instead needs one traced slot per element. Keep payload
   access behind `gb_rt_v1_data` and reference access behind `gb_rt_v1_slot`.
4. Carry failure through the existing status path without publishing
   a partial result. Specify distinct failures for negative length, bounds
   and exhausted storage. Test that a missing heap provider fails the link.

**Pass when** the real emitted object imports the expected versioned
symbols, matches HotSpot on valid arguments, survives forced collection
inside the helper and preserves the output sentinel on failure. Inspect
the optimized object as well as the source IR. A scalar control must
still link with `-nostdlib -Wl,-z,defs`.

### R2. Root lifetime, exceptions and class state

Use WALA def-use chains and backward liveness to retire roots at last use.
Include phi inputs on their incoming edges and handler inputs at each
potential throw. Bound the live set in loops. Clear dead slots before
collection. Keep a reference result rooted until its caller has acquired
it. Start with explicit stack frames. Revisit [LLVM statepoints](https://releases.llvm.org/21.1.0/docs/Statepoints.html)
only if measured root publication costs justify the complexity.

Give a managed invocation a rooted pending exception and class state.
Select handlers in Java order and propagate unhandled failures to the
host. Keep initialization ordered by resolved declaring class. Cover
same-thread reentry, failed initialization and subsequent active use.
Add roots for application statics before allowing references to outlive
a method. Keep observable state scoped to one application instance.

**Pass when** a forced collection at every allocating operation preserves
an exception through catch and finally, a returned reference, an alias
held only by a parent, and a static cycle until teardown. Measure retained
bytes after repeated invocations and the cost of publishing roots.

### R3. Java threads and a shared heap

First separate the application lifetime from the worker lifetime. Define
the Java thread record, thread-local roots, pending exception, interrupt
flag and native attachment. Map platform threads to [libuv threads](https://docs.libuv.org/en/v1.x/threading.html).
A thread must register before receiving a managed reference and unregister
only after dropping its roots. Keep independent heaps isolated until the
shared collector passes its tests.

For the first shared heap use cooperative stop-the-world collection.
Emit polls at allocations, calls that may block and loop back edges.
Publish frames before acknowledging a stop. Count registered threads in
managed code, blocked code and foreign calls separately. Resume only after
all roots have been scanned. A blocked or foreign thread must publish
stable handles before leaving managed code and wait for resumption on
return. Do not park a thread while it holds a collector-internal lock.

Implement monitor ownership, reentry, wait/notify, interruption, volatile
access and start/join visibility according to [Java's memory model](https://docs.oracle.com/javase/specs/jls/se25/html/jls-17.html).
Test with barriers and controlled schedules, including collection during
join, wait, native work and shutdown. Exercise repeated allocation and
handoff under a race detector. Keep virtual threads and moving collection
out of this milestone.

### R4. I/O, FFM and shutdown

Use one owner for each [libuv loop](https://docs.libuv.org/en/v1.x/design.html).
Submit cross-thread work through a synchronized queue and wake the owner
with `uv_async_send`. Reserve the [libuv pool](https://docs.libuv.org/en/v1.x/threadpool.html)
for bounded blocking operations. Keep the desktop UI on its required
thread. A Java task waiting for I/O must leave the collector free to run.

Start with a monotonic timer, a file read and cancellation. Then bind
one real native call and callback. Check ABI, library and buffer lifetime,
thread attachment and exception transfer. Hold managed references in
registered handles until the last native completion. On shutdown refuse
new work, cancel and drain requests, close handles, run close callbacks,
join workers, release roots, then finalize the allocator.

**Pass when** cancellation races with completion without double delivery,
a callback survives collection, and repeated launch and shutdown leave no
live handles or workers. Continue with the [application tests](compiler-plan.md#boundary-for-standalone-applications).

## Reuse decisions and release checks

The [independent compiler](snapshot/adr/0895-goldberry-owns-java-execution.md)
owns managed execution. Keep the current precise collector through R1.
The [LLVM probe](verification.md#independent-compiler-reuse) exercised
nested frames under optimization. Emitting those frames from WALA and
testing live references through Java exceptions remain open.

[LLVM's GC support](https://releases.llvm.org/21.1.0/docs/GarbageCollection.html)
provides compiler mechanisms. The runtime still needs a collector.
Compare the current exact collector against [BDWGC](https://www.hboehm.info/gc/)
if conservative retention is acceptable, or [MMTk](https://github.com/mmtk/mmtk-core)
if the team accepts a Rust dependency and a VM binding. Compare the same
allocation traces, live bytes, pause distributions, footprint and target
coverage before replacing the collector. A replacement must own its managed
allocation domain. Avoid mixing free operations between allocators.

Run the native lane separately from Java-only builds. Check C layout,
symbol versions, target triples, dependency checksums and notices.
Qualify Linux x64 and ARM64 with GNU and musl, macOS ARM64 and Windows
x64. Record link, emulation and hardware evidence separately in
[Verification](verification.md#native-runtime-kernel).
