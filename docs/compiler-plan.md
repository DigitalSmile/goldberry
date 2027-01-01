# WALA to LLVM compiler plan

**Goal.** Compile trusted JDK 25 bytecode to native libraries and executables.
WALA owns the frontend. Keep Java-specific code small by reusing the graph
and emitting LLVM directly. The [QR kernel](#3-compile-the-qr-tables) links directly
or with the [C17 host](../compiler/runtime/README.md). The first
[managed program](#first-managed-call) allocates arrays from LLVM and
keeps references alive across a collecting call. Both passed on
[all six targets](verification.md#qr-and-managed-arrays).

The worker also supports [application state and custom exceptions](verification.md#throwables-and-application-state).

[Delivery checklist](#delivery-checklist) ·
[Build and ABI](../compiler/README.md) ·
[Java SE 25 versus LLVM 21](compiler-semantics.md) ·
[Independent compiler reuse](compiler-reuse.md) ·
[Native runtime plan](compiler-runtime-plan.md) ·
[Architecture decision](snapshot/adr/0893-emit-llvm-directly-from-wala-ssa.md) ·
[Baseline and checks](verification.md#production-kernel-baseline)

## Delivery checklist

Check an item when its named cases pass and link the result in
[Verification](verification.md#wala-compiler). Record remaining cases as
separate open items. The IDs refer to the [original requirements and
acceptance checks](compiler-changes.md).

### Compiler and libraries

- [x] Compile static integer kernels from class files, directories and JARs.
  [Compare Lottie scaling with HotSpot](verification.md#production-kernel-baseline).
- [x] Discover initializers, run them on first use and compile bounded `int[]`
  tables. [Verify every QR product](verification.md#qr-and-managed-arrays).
- [x] [Survey JDK bodies and native dependencies](verification.md#independent-compiler-reuse)
  and emit selected methods in isolation.
- [x] Group [heap analysis and LLVM emission](#compiler-responsibilities)
  into packages by responsibility. [Compare objects for all six targets](verification.md#compiler-emission-refactor).
- [x] Resolve target JDK bodies and initializers from application calls,
  starting with [`Integer.rotateLeft`](verification.md#static-jdk-calls) (F09, D02).
- [x] Implement [array copy and clone](verification.md#array-copy-and-clone)
  with checked reference copies and overlap handling (A13, array part of H02).
- [x] Provide [class mirrors for runtime type queries](verification.md#class-mirrors)
  for the application and `java.base` (Y01).
- [x] Implement [narrow primitive storage and call boundaries](verification.md#narrow-primitive-values) (N08).
- [x] Add [floating-point arithmetic, comparisons and conversions](verification.md#floating-point-values)
  including raw bit transport, fused operations and rounding control (N09–N15).
- [x] Lower [fixed scalar FFM downcalls](verification.md#automatic-ffm-downcalls)
  from Java bytecode to linked symbols or typed pointers cached per
  library lifetime. [Scope and remaining work](compiler-runtime-plan.md#automatic-ffm-downcalls)
  (M10–M11, P05–P06).
- [ ] **Next** · Generalize layouts, constructors, casts and virtual and interface calls
  beyond throwable classes (A01–A07, D03–D05).
- [ ] Extend FFM to data segments, memory access checks, non-scalar
  carriers and additional arena and linker options (M10–M11, P05–P06).
- [ ] Support general reference arrays, checked stores and multidimensional allocation (A08–A12).
- [ ] Implement identity hashes and fieldwise cloning for non-array objects (H02).
- [ ] Compile QR `Level` and verify each `values()` result is independent.
- [ ] Verify class inputs and stack maps, support module paths and multi-release
  JARs, and enforce access rules (F01–F05, L01–L07).
- [ ] Link dynamic calls and captured lambdas, expose reflection metadata
  and accept classes supplied at runtime (D06, Y03–Y10, L12).

### Runtime

- [x] R0 · [Run a kernel on a C17 worker](verification.md#native-runtime-kernel)
  with a bounded heap and precise collection.
- [x] R0 · [Check the runtime ABI](verification.md#runtime-abi-guard) at
  link time and startup while keeping standalone kernels independent (M01).
- [x] R1 · Allocate dynamic `int[]` values from LLVM and keep a caller's array
  alive [through collection in a helper](verification.md#qr-and-managed-arrays).
- [x] R2 · [Retire dead roots](verification.md#managed-reference-lifetimes)
  and preserve live locals through [catch and finally](verification.md#worker-state-and-exception-handling).
- [x] R2 · Preserve [custom exceptions](verification.md#throwables-and-application-state),
  causes, suppressed failures and Java frames. Handle protected static reads and writes.
- [ ] R2 · Recover missing handler edges when constructor arguments change locals (D10).
- [ ] R2 · Support explicitly replaced stack traces (H09).
- [ ] R2 · Manage general Java strings and their lifetimes (Y02).
- [x] R3 · Share [class state and initialization failures](verification.md#throwables-and-application-state)
  across successive workers in one application.
- [ ] R3 · [Allow concurrent workers](compiler-runtime-plan.md#r3-java-threads-and-a-shared-heap)
  with coordinated collection, monitors, interrupts and Java memory ordering (H04, M04–M09, T01–T06, T08).
- [ ] [Investigate allocation and garbage collection](compiler-gc-plan.md),
  prototype compiler-assisted allocation on one application heap and
  [qualify the selected design for production](verification.md#compiler-memory-management)
  on all six targets (A14, M02–M04, H01, H03–H04).
- [x] R4 · [Probe typed calls and callbacks on Linux x64](verification.md#native-call-options).
- [ ] R4 · Generate [typed adapters and callbacks](compiler-runtime-plan.md#native-calls).
  Verify aggregates, lifetimes and calling conventions on each target (M10–M11, P05–P06).
- [ ] R4 · [Evaluate optional AsmJit adapters](compiler-runtime-plan.md#optional-asmjit-adapters)
  for signatures discovered at runtime and callbacks without a user data
  argument. Compare with [precompiled adapters](verification.md#asmjit-adapter-comparison).
- [ ] R4 · Run timers and cancellable file reads, then [drain I/O and shut down](compiler-runtime-plan.md#r4-io-ffm-and-shutdown)
  without leaking handles or workers.

### Standalone applications

- [x] [Walk the counter and Showcase entry graphs](verification.md#semantic-inventory)
  and identify missing actions and callbacks.
- [ ] Reach the woven counter commands and Showcase startup callbacks.
  Resolve resources, providers and native dependencies (F08, Y12, P02).
- [ ] Launch a [Java `main(String[])`](#boundary-for-standalone-applications)
  without a JVM. Compare arguments, output, uncaught failures and exit status with HotSpot (T09–T10).
- [ ] Run the counter smoke test on Linux x64, including both actions.
- [ ] Run the Showcase CPU smoke test on Linux x64 and verify startup and shutdown.

## Target boundary

The independent compiler targets modern Java for Goldberry. Exclude
`java.desktop` (including AWT and Swing), desktop data transfer, legacy
subroutine bytecode and verification, finalizers, Java object serialization
and RMI. JNI compatibility and VM tooling bridges remain outside the
target. Goldberry's own native UI, explicit resource lifetimes and modern
foreign calls stay in scope. The full Java SE tables are reference
material. They do not define the target's supported API.

Use the JDK at build time for tools and Java method bodies. **Do not
link the target against JDK native libraries.** A reachable `native`
declaration has no Java body to compile. Assign its behavior to an LLVM
operation, a Goldberry service or an explicit platform provider. For
example, use checked overlap-safe copies for compatible primitive
`System.arraycopy` calls, Goldberry type metadata for `Object.getClass`
and a runtime clock for `System.nanoTime`. Report unimplemented reachable
operations with the caller and target. Check transitive imports too.
[Native calls](compiler-runtime-plan.md#native-calls) ·
[Verification](verification.md#native-call-options)

## Architecture

Goldberry owns all Java execution in the target program. The build
JDK supplies tools and the target JDK supplies class bodies. The
[library experiments](verification.md#independent-compiler-reuse)
exercise that separation. [ADR-0895](snapshot/adr/0895-goldberry-owns-java-execution.md)

The [implementation checklist](compiler-changes.md) covers the full
specification comparison. The milestones below exercise selected parts.
The [coverage tables](compiler-jvm.md) map the input formats and WALA
operations to the checklist. [Survey results](verification.md#semantic-inventory)

```text
JDK 25 class files or JAR
    → WALA class hierarchy, call graph, control flow and SSA
    → Java semantics applied to WALA values and edges
    → LLVM verification, optimization and object emission
    → kernel.o → direct link for self-contained kernels
               → zig cc + C17 host + runtime services → executable
```

### Compiler responsibilities

The command line stays at `dev.goldberry.compiler.wala.WalaMain`.
[WalaLlvm.emit](../compiler/src/main/java/dev/goldberry/compiler/llvm/WalaLlvm.java)
builds one module and exports its entry points. [MethodEmitter](../compiler/src/main/java/dev/goldberry/compiler/llvm/MethodEmitter.java)
routes each WALA instruction to the relevant operation. These packages
live under `dev.goldberry.compiler`.

| Package | Responsibility |
|---|---|
| [`wala`](../compiler/src/main/java/dev/goldberry/compiler/wala/Program.java) | Select the entry, [follow application and JDK calls](../compiler/src/main/java/dev/goldberry/compiler/wala/ProgramGraph.java), discover required initializers and resolve declarations. |
| [`wala.input`](../compiler/src/main/java/dev/goldberry/compiler/wala/input/ProtectedFields.java) | Preserve exceptional control flow for protected static accesses and distinct NaN payloads in WALA's analysis copy. |
| [`wala.analysis`](../compiler/src/main/java/dev/goldberry/compiler/wala/analysis/HeapAnalysis.java) | Select storage for the graph and identify [live roots](../compiler/src/main/java/dev/goldberry/compiler/wala/analysis/LiveReferences.java) at each collection point. |
| [`wala.exceptions`](../compiler/src/main/java/dev/goldberry/compiler/wala/exceptions/ExceptionHandlers.java) | Identify concrete throwable classes and select the matching Java handler and predecessor. |
| [`wala.foreign`](../compiler/src/main/java/dev/goldberry/compiler/wala/foreign/BindingAnalysis.java) | Trace symbols, libraries, lifetimes and constant descriptors through reachable FFM bindings. |
| [`llvm.ir`](../compiler/src/main/java/dev/goldberry/compiler/llvm/ir/Llvm.java) | Own LLVM 21 bindings, [numeric operations](../compiler/src/main/java/dev/goldberry/compiler/llvm/ir/JavaNumbers.java), verification and optimization. |
| [`llvm.runtime`](../compiler/src/main/java/dev/goldberry/compiler/llvm/runtime/ManagedHeap.java) | Emit heap, root frame and [throwable services](../compiler/src/main/java/dev/goldberry/compiler/llvm/runtime/Throwables.java) against the [C17 ABI](../compiler/runtime/include/gb_runtime.h). |
| [`llvm.module`](../compiler/src/main/java/dev/goldberry/compiler/llvm/module/KernelModule.java) | Declare helpers, emit [class mirrors](../compiler/src/main/java/dev/goldberry/compiler/llvm/module/ClassMirrors.java) and lay out [class state and bounded storage](../compiler/src/main/java/dev/goldberry/compiler/llvm/module/KernelStorage.java) once per module. |
| [`llvm.method`](../compiler/src/main/java/dev/goldberry/compiler/llvm/method/MethodFrame.java) | Bind [SSA values](../compiler/src/main/java/dev/goldberry/compiler/llvm/method/SsaValues.java), manage the activation and connect [normal](../compiler/src/main/java/dev/goldberry/compiler/llvm/method/ControlFlow.java) and [exceptional](../compiler/src/main/java/dev/goldberry/compiler/llvm/method/ExceptionFlow.java) edges. |
| [`llvm.memory`](../compiler/src/main/java/dev/goldberry/compiler/llvm/memory/MemoryAccess.java) | Guard [first use](../compiler/src/main/java/dev/goldberry/compiler/llvm/memory/ClassInitialization.java), allocate objects and emit checked field and array accesses. |
| [`llvm.calls`](../compiler/src/main/java/dev/goldberry/compiler/llvm/calls/Calls.java) | Dispatch application calls, throwable overrides, [library calls](../compiler/src/main/java/dev/goldberry/compiler/llvm/calls/LibraryCalls.java) and [FFM downcalls](../compiler/src/main/java/dev/goldberry/compiler/llvm/calls/ForeignCalls.java). |

**Review rule.** Every new lowering must explain the Java behavior it
preserves and work for unrelated classes with that behavior. Reject patches
that decode JVM opcodes again, build a second IR, identify javac instruction
sequences, or depend on private synthetic names. A missing capability should
identify the method, operation and original offset when available.

## Libraries for the semantic layer

Use WALA 1.9.0 as the only analysis dependency for now. Keep facts keyed
by WALA method, instruction and value number. A semantic rule should
answer a question such as which class owns a field, which references
must survive a call, or which failure edge applies. Emit the result
directly through the existing LLVM binding.

| Library | Use in Goldberry |
|---|---|
| [WALA IR and DefUse](https://github.com/wala/WALA/wiki/Intermediate-Representation-%28IR%29) | Use now for control flow, phi inputs and chains of definitions and uses. Resolve declarations in the WALA hierarchy. |
| [WALA pointer analysis](https://github.com/wala/WALA/wiki/Pointer-Analysis) and [IFDS](https://wala.github.io/javadoc/com/ibm/wala/dataflow/IFDS/package-summary.html) | Use pointer analysis for aliases and dispatch when the hierarchy alone is too broad. Use the existing interprocedural data-flow solver if a concrete cross-method escape or effect problem warrants it. |
| [qbicc](https://github.com/qbicc/qbicc) | Study its Java-to-native design for library and VM boundaries. It is a complete compiler project. Keep the current WALA frontend and LLVM emitter. |

## From WALA to a native service

| WALA evidence | Java decision | LLVM and runtime contract |
|---|---|---|
| Integer operands and conversion types | Preserve wrapping, shift distance, narrowing and division failure. | Emit LLVM arithmetic and a status edge. No heap import. |
| Floating operands and conversion types | Preserve rounding, subnormals, signed zeros, comparison bias and saturation. | Set the [floating-point environment](../compiler/src/main/java/dev/goldberry/compiler/llvm/ir/FloatingEnvironment.java) around Java execution. Use platform math symbols where required. |
| A resolved static access | Identify the declaring type, first active use and storage lifetime. | Call the initializer on the required edge. Use isolated storage when proven safe, otherwise require managed class state. |
| Allocation, array length, loads and stores | Establish element type, checked size, lifetime, null and bounds behavior. | Use bounded local storage when proven safe. Otherwise pass live roots and the component code to the [array allocator](../compiler/runtime/README.md#copy-and-clone-services). Copies and clones preserve the actual array kind. |
| A call site and its possible targets | Establish dispatch, access, failure and whether the call may collect or block. | Use a direct helper when unambiguous. Preserve a dynamic receiver check otherwise. Publish live references before an allocating call. Reject unknown targets. |
| A throw or exceptional edge | Resolve catch order and the values visible at the throwing instruction. | Keep the pending throwable rooted. Branch to the matching handler or propagate failure without writing a result. |
| A native or foreign operation | Establish the exact signature, ownership and effects in the target ABI. | Use a tested service binding. Reject missing symbols or an incompatible ABI before execution. |

Keep the direct ABI for self-contained kernels. Every program uses the
same [worker entry](compiler-runtime-plan.md#ownership-and-abi).

## First three changes

### 1. Find the required initializers

[Program](../compiler/src/main/java/dev/goldberry/compiler/wala/Program.java)
retains the selected method independently of WALA's analysis roots.
[ProgramGraph](../compiler/src/main/java/dev/goldberry/compiler/wala/ProgramGraph.java)
queues each Java body once. It checks the entry and each required
initializer for helper recursion. The [graph tests](../compiler/src/test/java/dev/goldberry/compiler/wala/ProgramTest.java)
cover both gaps from the [baseline](verification.md#production-kernel-baseline).
One initializer was outside the entry traversal. The other was missing
from the graph because a field read was the only active use.

### 2. Execute scalar initialization

[KernelStorage](../compiler/src/main/java/dev/goldberry/compiler/llvm/module/KernelStorage.java)
allocates fields and guards per independent invocation or per managed
application. The class-file API reads
constant values. The generated code marks a class started before its
parents and executes the original initializer on demand. This lets a
helper observe the values already written on reentry. Managed state
preserves mutations and erroneous classes between calls. Final fields
remain writable only by the declaring initializer.

### 3. Compile the QR tables

The unchanged [GaloisField.multiply](../core/src/main/java/dev/goldberry/image/qr/encoding/GaloisField.java)
uses two zero-filled tables of 512 and 256 ints. Their storage belongs to
the invocation, so it survives return from the initializer. The compiler
checks allocation sizes and loop membership and follows SSA aliases
before allowing stores. Every index must pass an unsigned comparison
against the length. The [native comparison](verification.md#qr-and-managed-arrays)
covers all products, short circuits and failures.

## First managed call

[KeepAlive.run](../compiler/src/test/java/dev/goldberry/compiler/runtime/KeepAlive.java)
retains the first array across a helper that allocates a second.
[Generated root frames](compiler-runtime-plan.md#r1-first-allocation-from-llvm)
keep both Java and native callers visible to the collector. The
[forced collection test](../compiler/runtime/test/keep_alive_test.c) checks
the result, failure statuses and reclaimed objects. A separate loop
keeps its first array through repeated allocation at one site.
[Execution results](verification.md#qr-and-managed-arrays)

[Reference lifetime checks](verification.md#managed-reference-lifetimes)
extend this to array results, static tables and replacement after the
last use. [Handler tests](verification.md#throwables-and-application-state)
cover protected reads and writes, custom exception hierarchies and
rethrowing a failure from a previous worker.

## Expansion after the QR kernel

4. **Library calls and numeric types.** [Static JDK calls](verification.md#static-jdk-calls)
   cover `Example.library`, `Integer.rotateLeft` and its declaring class
   initializer. Extend the same graph to additional library bodies as
   their dependencies become available. [Narrow integers and booleans](verification.md#narrow-primitive-values)
   retain int computation width. [Floating-point checks](verification.md#floating-point-values)
   cover signed zero, NaN and conversion limits.
5. **Objects and dispatch.** Start with bounded, non-escaping instances.
   Use WALA declarations for inherited layouts and
   [receiver analysis](https://github.com/wala/WALA/wiki/Pointer-Analysis)
   for call targets. Test two implementations selected by a branch, overrides,
   aliases, null receivers and rejection of escaping objects.
6. **Enums through ordinary Java.** Compile constructors, reference arrays,
   string literals, static fields and the required `java.lang.Enum` bodies.
   Turn `Example.level` into a positive test. Verify [QR Level](../core/src/main/java/dev/goldberry/image/qr/Level.java)
   bits independently of ordinal. Test that `values()` returns separate
   arrays and that declaring `$VALUES` and `$values()` in application code
   has no effect on the compiler.
7. **Application feasibility.** Run WALA from the original counter and
   Showcase entry points. The [first survey](verification.md#semantic-inventory)
   missed the counter commands and the Showcase startup callbacks in
   the entry walks. Close these paths before sizing either application.
   For each missing service, record a concrete
   call path, target and diagnostic. Cover exceptions, memory management,
   threads, dynamic linkage, resources and FFM. Report graph coverage
   separately from code that has executed successfully.

## Boundary for standalone applications

Use the [runtime milestones](compiler-runtime-plan.md#implementation-sequence)
to decide which programs can run. Managed arrays need R1. References that
survive exceptions and shared class state need R2. Multiple mutators need
R3. Native callbacks, timers and cancellable I/O need R4. Add a service
only when its lifetime and failure tests pass. Keep self-contained
objects free of runtime dependencies.

First run a small Java `main(String[])` and compare arguments, output,
exit status and uncaught
failures with HotSpot. Then qualify the [counter smoke test](../native/gradle-plugin/src/test/fixtures/counter/README.md)
and [Showcase CPU smoke test](../example/src/main/java/dev/goldberry/example/Showcase.java)
on Linux x64. Keep the existing application plugin unchanged during these
experiments.

## Verification for every change

- Run graph tests with JDK 25 and the native comparisons with LLVM 21.
  Keep [Lottie scaling](verification.md#production-kernel-baseline), the
  current integer tests and failure cases in the regression suite. Compare
  equivalent programs with different local variables, helper boundaries and branches.
- Test the class, directory and JAR inputs. Verify failures leave no usable
  object and that compilation never overwrites an existing output directory.
- Check object emission for Linux x64 and ARM64 with GNU and musl, macOS
  ARM64 and Windows x64. Record object, link, emulation and hardware results
  separately in [Verification](verification.md#wala-compiler).
- Update the [supported subset](../compiler/README.md#supported-inputs),
  [status](status.md#current-development) and [TODO](TODO.md#wala-compiler)
  when a milestone passes. Measure performance only on matching outputs.
