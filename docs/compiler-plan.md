# WALA to LLVM compiler plan

**Goal.** Compile trusted JDK 25 bytecode to native libraries and executables.
WALA owns the frontend. Keep Java-specific code small by reusing the graph
and emitting LLVM directly. The [QR kernel](#3-compile-the-qr-tables) links directly
or with the [C17 host](../compiler/runtime/README.md). The first
[managed program](#first-managed-call) allocates arrays from LLVM and
keeps references alive across a collecting call. Both passed on
[all six targets](verification.md#qr-and-managed-arrays).

The worker also supports [application state and custom exceptions](verification.md#throwables-and-application-state).
Next, extend the application graph to [selected JDK methods](#expansion-after-the-qr-kernel)
and generalize the object model.

[Build and ABI](../compiler/README.md) ·
[Java SE 25 versus LLVM 21](compiler-semantics.md) ·
[Independent compiler reuse](compiler-reuse.md) ·
[Native runtime plan](compiler-runtime-plan.md) ·
[Architecture decision](snapshot/adr/0893-emit-llvm-directly-from-wala-ssa.md) ·
[Baseline and checks](verification.md#production-kernel-baseline)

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

| Responsibility | Implementation boundary |
|---|---|
| Discover code and resolve members | [WalaMain](../compiler/src/main/java/dev/goldberry/compiler/wala/WalaMain.java) uses WALA's hierarchy and graph. Keep the selected entry separate from methods needed for analysis. |
| Preserve Java behavior | Use [WALA SSA and DefUse](https://github.com/wala/WALA/wiki/Intermediate-Representation-%28IR%29) for operand origins and uses. Apply rules such as shift widths, failure propagation and initialization order once per operation family. [JavaIntegers](../compiler/src/main/java/dev/goldberry/compiler/llvm/JavaIntegers.java) is the current example. |
| Emit machine code | [WalaLlvm](../compiler/src/main/java/dev/goldberry/compiler/llvm/WalaLlvm.java) maps WALA values and blocks directly to LLVM. [Llvm](../compiler/src/main/java/dev/goldberry/compiler/llvm/Llvm.java) owns the LLVM 21 FFM calls. Leave optimization and target instruction selection to LLVM. |
| Link and run | Keep `kernel.o` independently linkable. Preserve the two int inputs and caller-owned result slot. Status 0 writes a result. Status 2 reports division or remainder by zero. Every failure leaves the slot untouched. |
| Supply managed services | [C17 runtime](../compiler/runtime/include/gb_runtime.h) owns heap storage, collection and worker lifetimes. A managed object imports the versioned symbols it needs. |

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
| A resolved static access | Identify the declaring type, first active use and storage lifetime. | Call the initializer on the required edge. Use isolated storage when proven safe, otherwise require managed class state. |
| Allocation, array length, loads and stores | Establish element type, checked size, lifetime, null and bounds behavior. | Use bounded local storage when proven safe. Otherwise call `gb_rt_v1_alloc` with the live root chain and use the object's scalar or reference area. |
| A call site and its possible targets | Establish dispatch, access, failure and whether the call may collect or block. | Use a direct helper when unambiguous. Preserve a dynamic receiver check otherwise. Publish live references before an allocating call. Reject unknown targets. |
| A throw or exceptional edge | Resolve catch order and the values visible at the throwing instruction. | Keep the pending throwable rooted. Branch to the matching handler or propagate failure without writing a result. |
| A native or foreign operation | Establish the exact signature, ownership and effects in the target ABI. | Use a tested service binding. Reject missing symbols or an incompatible ABI before execution. |

Keep the direct ABI for self-contained kernels. Every program uses the
same [worker entry](compiler-runtime-plan.md#ownership-and-abi).

## First three changes

### 1. Find the required initializers

[Program](../compiler/src/main/java/dev/goldberry/compiler/wala/Program.java)
retains the selected method independently of WALA's analysis roots. It
walks the entry and resolved initializers, reuses available nodes and
adds a root only for a missing method. Each new walk checks helper
recursion. The [graph tests](../compiler/src/test/java/dev/goldberry/compiler/wala/ProgramTest.java)
cover both gaps from the [baseline](verification.md#production-kernel-baseline).
One initializer was outside the entry traversal. The other was missing
from the graph because a field read was the only active use.

### 2. Execute scalar initialization

[KernelStorage](../compiler/src/main/java/dev/goldberry/compiler/llvm/KernelStorage.java)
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

4. **Library calls and numeric types.** Extend the application-only graph
   to reachable Java bodies from the selected JDK. Trace `Example.library`
   through `Integer.rotateLeft`, including class initialization. Keep the
   negative test until those dependencies are covered. Avoid a table of
   replacement methods. Add primitive widths and floating point as callers
   require them, testing shift distances, signed zero, NaN and conversion limits.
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
