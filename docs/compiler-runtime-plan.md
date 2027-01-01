# Native runtime kernel plan

[Delivery checklist](compiler-plan.md#delivery-checklist) · [Build and run](../compiler/runtime/README.md) ·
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
The callback always calls the [worker entry](../compiler/runtime/README.md#managed-arrays). Generated
code can now allocate, publish roots and survive collection in a helper.
[Target checks](verification.md#qr-and-managed-arrays)

## Ownership and ABI

The [C header](../compiler/runtime/include/gb_runtime.h) defines the
implemented `gb_rt_*` symbols. Keep the runtime a separate CMake target.
Only programs that need heap storage import these symbols.

| Resource | Owner and lifetime | Contract |
|---|---|---|
| Process allocator | One application through the last worker join | Build [rpmalloc](https://github.com/mjansson/rpmalloc) with libc overrides disabled. Each worker attaches and detaches its own allocator state. Finalize after the last join. |
| Managed storage | One application heap | [The collector](../compiler/runtime/src/heap.c) owns every allocation. A reference slot holds a pointer to an object header. Scalar payloads are untraced. Never pass an interior pointer as a root. |
| Root frames | Native callback or generated method activation | Caller frame, reference slots and slot count. On the current 64-bit targets their offsets are 0, 8 and 16 bytes. The frame occupies 24 bytes. Match these offsets against the LLVM target data layout. |
| Execution | The host owns its argument until `gb_rt_run` returns | Negative values indicate host failure. A completed worker returns its callback status. Scalar status 0 commits the result, 2 reports integer division or remainder by zero. |
| Native handles | Future I/O loop or owning native stack | Keep foreign handles and managed references in separate tables. Closing a handle must release its managed roots exactly once. |

**Compiler boundary.** Every object exports `gb_managed_v1(heap, parent, x, y, result)`.
Self-contained kernels also expose `kernel(x, y, result)` for direct calls.
The C adapter implements `gb_entry` and owns the argument block. The
generated helpers have internal linkage. C static assertions and LLVM
target data check pointer widths, field offsets, size and alignment.
The compiler infers the required storage before emission. Objects using
runtime services import one [ABI guard](../compiler/runtime/README.md#runtime-abi),
`gb_rt_require_abi_1`, alongside ordinary `gb_rt_*` calls. The host
checks `gb_rt_abi_version()` before starting a worker.
[Link and startup checks](verification.md#runtime-abi-guard)

## Native calls

Separate the signature from the address. The compiler knows the signature
for a declared function even when a library is selected at startup.
Use the target ABI to generate the following [LLVM calls](https://releases.llvm.org/21.1.0/docs/LangRef.html#call-instruction).

| Known at build time | Generated path |
|---|---|
| Signature and linked symbol | Call the external symbol directly. |
| Signature only | Resolve the symbol once per library lifetime. Call the cached pointer with its exact lowered function type. Invalidate it before unloading. |
| A finite set of signatures | Emit one typed adapter per required ABI shape. Select the adapter at binding time and reject an unknown descriptor. |
| Callback with user data | Emit a native entry for its signature and pass a stable context handle. Attach foreign threads and contain failures at the boundary. |
| Callback without user data | If each registration needs a distinct function address, evaluate a [context-binding stub](#optional-asmjit-adapters) in R4. |
| Known variadic argument list | Apply the platform's default promotions and variadic ABI rules or use a fixed C wrapper. |

Do not introduce a libffi dependency. Reject unproven signatures during
compilation. Supporting descriptors first known at runtime requires a
separate decision after the [AsmJit evaluation](#optional-asmjit-adapters).
Do not guess the calling convention or cast an incompatible pointer.

### Automatic FFM downcalls

**Implemented for fixed scalar signatures.** Both paths passed the
[Java, C and hardware comparisons](verification.md#automatic-ffm-downcalls).
The [compiler](../compiler/README.md#foreign-downcalls) supports bound and
unbound handles. [Runtime lookup](../compiler/runtime/README.md#foreign-libraries)
uses one cache per application or confined arena.
[ADR-0903](snapshot/adr/0903-foreign-calls-keep-their-java-signature-and-library-lifetime.md)
describes this boundary. General segment reads and writes, pointer
carriers, aggregates, shared arenas and linker options remain open.

Start at a reachable Java call. Follow WALA values from `invokeExact`
to the downcall handle, its `FunctionDescriptor`, linker options and
target address. Reuse the holder index and generated descriptors from
[ForeignSurface](../native/libgoldberry/src/main/java/dev/goldberry/natives/metadata/ForeignSurface.java)
to check coverage. Trace the symbol lookup to map each holder and call
site to its library and symbol. A descriptor alone cannot identify a
function. Apply the same analysis to other libraries without
requiring a Goldberry holder or a compiler rule per symbol.

For example, [ShimCalls](../native/libgoldberry/src/main/java/dev/goldberry/natives/calls/ShimCalls.java)
binds `goldberry_abi_version` and `goldberry_layout_count`. Both lower
to `i32 ()`, as does libpng's `png_access_version_number`. Emit a direct
LLVM call when the target is fixed at link time. When the library is
selected at runtime, resolve each symbol once per library lifetime and
call the cached address with the same target ABI. Keep the library alive
through the last call and invalidate its pointers before unloading.
Leave adapters for selecting among multiple precompiled signatures
and callback entry points to [R4](#r4-io-ffm-and-shutdown).

Preserve Java initialization order, optional symbol fallbacks and failure
handling. Check carriers, target layouts, calling convention, variadic
boundary and linker options. Retain arena lifetime and thread checks,
segment bounds, alignment, mutability and byte order at memory accesses.
Publish live roots across calls that can block or collect.

**Pass when** the compiler takes the Java fixtures from the
[direct FFM probe](verification.md#direct-ffm-probe) through both paths
without handwritten LLVM. Compare results with JDK 25 FFM and C, inspect
linked symbols and indirect calls, and verify one lookup per symbol per
load. Exercise unload and reload. Reject missing required symbols,
unknown signatures and invalid segment access before entering native code.
Record each target separately using the [call comparison](verification.md#native-call-options)
as a baseline.

### Optional AsmJit adapters

In R4, evaluate runtime code generation for a real binding whose signature
is first known at runtime or whose callback needs a distinct address to
bind a context. Keep downcalls with known signatures in LLVM, even when
the library supplies the function address at runtime. For a new downcall
signature, validate the descriptor and cache the adapter by target ABI
and signature. Pass the resolved address separately.

Start with a callback that takes two integers and has no user data argument.
Validate its ABI, then generate a stub that passes a stable context handle
and both arguments to a precompiled dispatcher. Keep the handle rooted
until the callback is unregistered and in-flight calls finish. Release the
stub before unloading its target library. When executable memory is
unavailable, use a compatible precompiled adapter or report an unsupported
binding.

Record whether the extra capability or measured savings justify an optional
dependency using the [adapter comparison](verification.md#asmjit-adapter-comparison).

## Implementation sequence

### R0. Standalone native host and worker heap — implemented

The current collector is precise for the slots supplied by the caller.
It stops the sole mutator during a collection, marks iteratively using
links in object headers and sweeps unreachable objects through `rpfree`.
Allocation pressure triggers collection before reporting budget exhaustion.
Workers collect unreachable objects before returning. Application teardown
releases the state, diagnostic and message roots and collects the remainder.

Keep the C tests for transitive references, cycles, multiple root frames,
budget pressure, size overflow, nested launch rejection and worker reuse.
The [link test](../compiler/runtime/test/link.sh) is the end-to-end check
for the compiled scalar ABI.

### R1. First allocation from LLVM

Implemented for [one-dimensional arrays](../compiler/README.md#copying-and-cloning-arrays).
[ManagedArrays](../compiler/src/main/java/dev/goldberry/compiler/llvm/runtime/ManagedArrays.java)
binds `gb_rt_alloc_array(heap, roots, length, component)`. The emitter
rejects negative lengths. The runtime widens to 64 bits for the length
word and elements, then checks the heap budget.
The compiler accesses the payload through `gb_rt_data`. The root
slots hold object headers. Every method frame starts with a zero count
and links to its caller. The compiler publishes each live set before
the next potential collection.

The [link test](../compiler/runtime/test/link.sh) checks the imports,
missing-provider failure, managed execution and independent QR linkage.
[First managed arrays](verification.md#qr-and-managed-arrays) ·
[Array copy and clone](verification.md#array-copy-and-clone)

### R2. Root lifetime, exceptions and class state

[LiveReferences](../compiler/src/main/java/dev/goldberry/compiler/wala/analysis/LiveReferences.java)
follows WALA def-use chains to find array aliases. It computes liveness
backwards to a fixed point, substituting the corresponding phi inputs
on each incoming edge. Each frame exposes only its live prefix.
Array results pass through the caller's slot without an intervening
collection. Managed static fields are roots until the application exits.
[Lifetime checks](verification.md#managed-reference-lifetimes)

[ExceptionHandlers](../compiler/src/main/java/dev/goldberry/compiler/wala/exceptions/ExceptionHandlers.java)
checks the original handler ranges in order. Generated code routes the
status to the selected block and hands the pending reference to the
catch instruction. Liveness includes exceptional predecessors.
[ProtectedFields](../compiler/src/main/java/dev/goldberry/compiler/wala/input/ProtectedFields.java)
makes potentially throwing static accesses visible to WALA without
changing the input files. Custom classes carry their actual fields,
message, cause, suppressed failures and a snapshot of Java frames.
[Hardware results](verification.md#throwables-and-application-state)

### R3. Java threads and a shared heap

[Application sessions](../compiler/runtime/README.md#embedding-contract)
give successive workers the same heap and class state. The caller
controls the lifetime. Overlapping and nested calls fail before the
second worker starts. [ADR-0898](snapshot/adr/0898-applications-own-state-and-java-failures.md)

Define the Java thread record, thread-local roots, pending exception, interrupt
flag and native attachment. Map platform threads to [libuv threads](https://docs.libuv.org/en/v1.x/threading.html).
A thread must register before receiving a managed reference and unregister
only after dropping its roots. Keep mutators serialized until concurrent collection is verified.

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

- [ ] Evaluate [optional AsmJit adapters](#optional-asmjit-adapters) for
  callbacks without user data and signatures discovered at runtime.
  Keep [fixed scalar downcalls](verification.md#automatic-ffm-downcalls)
  on LLVM and [compare with precompiled adapters](verification.md#asmjit-adapter-comparison)
  before deciding whether to add the dependency.

**Pass when** cancellation races with completion without double delivery,
a callback survives collection, and repeated launch and shutdown leave no
live handles or workers. Continue with the [application tests](compiler-plan.md#boundary-for-standalone-applications).

## Reuse decisions and release checks

The [independent compiler](snapshot/adr/0895-goldberry-owns-java-execution.md)
owns managed execution. Use the current precise collector as the baseline
for the [allocation and GC plan](compiler-gc-plan.md).
The [LLVM probe](verification.md#independent-compiler-reuse) exercised
nested frames under optimization. The [WALA tests](verification.md#qr-and-managed-arrays) exercise generated frames.
[Forced collection](verification.md#worker-state-and-exception-handling)
also covers references in handlers.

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
