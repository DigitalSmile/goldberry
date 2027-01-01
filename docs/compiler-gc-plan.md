# Allocation and garbage collection for compiled applications

[Compiler checklist](compiler-plan.md#runtime) ·
[Runtime plan](compiler-runtime-plan.md#implementation-sequence) ·
[Verification](verification.md#compiler-memory-management)

**Goal.** Reduce allocation and collection pauses in applications built by
the independent compiler. Start with Goldberry's precise C collector.
Choose what to ship from measurements on the same compiled workloads.
The build JVM and applications running on HotSpot or Native Image keep
their own memory managers.

## One heap per application

Keep the [application lifetime](snapshot/adr/0898-applications-own-state-and-java-failures.md)
and [explicit roots](snapshot/adr/0894-link-native-services-through-a-small-c-abi.md).
Trace toolkit and user objects together. An [element](../core/src/main/java/dev/goldberry/widget/Element.java)
holds application [state](../core/src/main/java/dev/goldberry/widget/State.java),
which points back to the element. A button callback can also capture that
state. Treating every reference across two heaps as a root would keep an
otherwise unreachable cycle alive. Independent heaps make sense only for
isolated applications that exchange no managed pointers.

Choose storage by proven lifetime, regardless of the declaring package.
Keep large arrays in the same reachability graph even if they use separate
storage. Keep native resources under explicit ownership. A pending native
callback must retain its managed arguments through completion or cancellation.

## 1. Investigate allocation and pause costs

- [ ] Measure the [existing collector](../compiler/runtime/src/heap.c) on
  short-lived arrays, a retained graph with frequent replacements, large
  arrays and exceptions under heap pressure. Separate collections on
  allocation, explicit requests and worker exit.
- [ ] Record allocations and bytes per operation, live bytes after collection,
  peak resident memory, throughput, p50, p95, p99 and worst pause.
  Record heap limits, inputs, compiler flags, hardware and sample counts.
  Use the benchmark source set for timing. Keep correctness tests deterministic.
- [ ] When the [standalone applications](compiler-plan.md#standalone-applications)
  run, replay counter actions and Showcase rebuilds. Trace missed frames
  alongside collection pauses to distinguish GC from layout and paint costs.
  Use virtual time for the input sequence and real hardware for measurements.

**Pass when** the baseline is reproducible and identifies the cost to
reduce. Agree on a measurable improvement and acceptable limits for pauses,
memory and throughput before comparing prototypes. Record missing workloads
as open in [Verification](verification.md#compiler-memory-management).

## 2. Prototype and compare

- [ ] Extend [HeapAnalysis](../compiler/src/main/java/dev/goldberry/compiler/wala/analysis/HeapAnalysis.java)
  to choose storage per allocation. Start with a method that needs the heap
  but also creates a bounded local primitive array. Prove the array stays
  local across aliases, calls and exceptions before eliminating it or using
  bounded stack space. Return or store the array in a second fixture.
  Check that only the first fixture avoids that heap allocation and both
  match HotSpot. Fall back to managed storage whenever proof fails.
- [ ] If temporary storage dominates, try scoped scratch space for layout
  or paint data. Prove the last use on normal and exceptional paths before
  resetting it. Retained widgets, submitted buffers and asynchronous work
  can outlive a frame. If allocation itself dominates, compare a per-worker
  bump allocator with the existing checked, zeroed allocation path.
  Preserve the application budget and publish live roots before a slow
  path that can collect.
- [ ] If tracing dominates, compare a young generation with full collection.
  Track old-to-young references through field stores, array stores, bulk
  copies and clones. Test a young object reachable only from an old one.
  Evaluate incremental work between frames only if pauses still exceed
  the agreed budget. Ensure progress under continuous load.
- [ ] Before building a more complex collector, assess [Ravenbrook MPS](https://memory-pool-system.readthedocs.io/en/latest/guide/overview.html)
  against the same requirements. Check Zig with MinGW and both musl targets
  early. Use one [arena](https://memory-pool-system.readthedocs.io/en/latest/topic/arena.html)
  with exact roots. The [AMS pool](https://memory-pool-system.readthedocs.io/en/latest/pool/ams.html)
  is for experiments. [AMC](https://memory-pool-system.readthedocs.io/en/latest/pool/amc.html)
  can move objects, so test relocation of live LLVM values and native handles
  and recompute interior addresses after collection.

**Pass when** the comparison isolates each change against the baseline
with identical inputs and heap budgets. Record the simplest qualifying
design and rejected alternatives in an ADR. Keeping the current collector
is a valid outcome. Any collector choice applies to the whole application.

## 3. Qualify for production

- [ ] Extend [compiler and runtime tests](../compiler/runtime/README.md#managed-arrays)
  to force collection across calls, loops, handlers and class initialization.
  Retain an element and its user state through one root, then reclaim the
  cycle after clearing it. Check identity, zeroing, overflow, recoverable
  exhaustion, untouched result slots on failure and repeated launch and teardown.
- [ ] Exercise [shared heap coordination](compiler-runtime-plan.md#r3-java-threads-and-a-shared-heap)
  and [native calls](compiler-runtime-plan.md#r4-io-ffm-and-shutdown) during
  blocking, handoff, cancellation and shutdown. Run race and memory checks
  where supported. Keep workers serialized until coordination passes.
- [ ] Run optimized builds on Linux x64 and ARM64 with GNU and musl,
  macOS ARM64 and Windows x64 with MinGW. Verify layouts, ABI guards,
  dependency notices and independent linking of heap-free kernels.
  Report emission, linking and hardware execution separately.
- [ ] Repeat the application benchmarks, including sustained rebuilds
  and idle recovery. Check the agreed limits and investigate retained
  growth. Document the selected defaults, supported cases and how to
  reproduce the baseline in the [runtime README](../compiler/runtime/README.md).

**Done when** correctness, hardware and application measurements for the
selected design pass and are linked from [Verification](verification.md#compiler-memory-management).
Keep the [compiler item](compiler-plan.md#runtime) open until then.
