# WALA to LLVM compiler plan

**Goal.** Compile trusted JDK 25 bytecode to native libraries and executables.
WALA owns the frontend. Keep Java-specific code small by reusing the graph
and emitting LLVM directly. The current compiler produces linkable
integer kernels. An [optional C17 host](../compiler/runtime/README.md)
can run one on a native worker. Managed Java code generation is the
next [runtime integration](#first-managed-call).

**Next deliverable.** Compile the unchanged QR encoder method
[`GaloisField.multiply(int, int)`](../core/src/main/java/dev/goldberry/image/qr/encoding/GaloisField.java)
and call it both directly and from the native worker without a JVM.
Match all 65,536 pairs of byte values. The method already fits the
`(II)I` entry signature. Its two lookup tables exercise static fields, initialization,
loops and array access in one small program.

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
| Supply managed services | [C17 runtime](../compiler/runtime/include/gb_runtime.h) owns heap storage, collection and worker lifetimes. A managed object will import the versioned symbols it needs. |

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

Keep the scalar ABI stable. A proposed managed build will export
`gb_managed_v1` separately and link the services required by reachable
operations. The current host calls the scalar ABI. No Java object yet
enters the C heap. [Native ownership and ABI](compiler-runtime-plan.md#ownership-and-abi)

## First three changes

### 1. Find the required initializers

Start in [WalaMainTest](../compiler/src/test/java/dev/goldberry/compiler/wala/WalaMainTest.java)
with graph tests that run without LLVM. Include a field whose declaring
class is reached only by reading the field.

```java
class Read {
    static int run(int x, int y) { return y == 0 ? x : x + Bias.VALUE; }
}
class Bias {
    static final int VALUE = twice(7);
    static int twice(int n) { return n + n; }
}
```

The [graph probe](verification.md#production-kernel-baseline) found two
different gaps. WALA had the QR initializer outside the entry traversal.
For `Read`, it resolved the field but had no graph node for `Bias.<clinit>`.

1. Retain the requested entry by method reference. Stop selecting the first
   element of `getEntrypointNodes()` in both the graph builder and emitter.
2. Resolve static field and call targets through WALA. For each active use,
   collect the declaring class's initializer and required parent and interface
   initializers under [JVMS §5.5](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-5.html#jvms-5.5).
3. Reuse initializer nodes already in the graph. For missing ones, rebuild
   the WALA graph with the resolved methods as additional analysis roots.
   Walk from the nodes for all required references. Repeat until the set
   stops growing. Check recursion in newly discovered helpers too.

**Pass when** both examples expose their initializer IR, `Bias.twice` is
reachable, and an unrelated initializer stays out. Only the requested
entry can become `kernel`. Keep the existing rejection at emission until
the next change can execute the initializer correctly.

### 2. Execute scalar initialization

Lower void helpers and `<clinit>` through the existing SSA emitter.
Resolve field storage by declaration. Prepare default and constant values.
Run the original initializer on the target at first active use, including
entry to a static method. Never run application code on the build JVM to
obtain field values.

Start with deterministic initialization where repeated calls cannot observe
whether storage was reused. Keep the state private to each invocation and
pass it to internal helpers. Initialize each required class at most once
per invocation. On reentry, use the values already written. Reject observable
cross-call mutation, synchronization and unsupported initialization failures.

**Pass when** `Read.run(5, 0)` returns 5 and `Read.run(5, 1)` returns 19.
Test parent ordering, inherited fields, a skipped branch, two reads and
reentry through a helper. Check that the property-dependent parent in
`WalaMainTest.Child` still prevents emission.

### 3. Compile the QR tables

Support fixed-size `int[]` allocations with bounded storage, zero filling,
length, loads and stores. Use SSA to prove the lifetime and follow aliases.
Reject escapes and unbounded allocation. A final array reference alone
does not establish immutable contents. Check bounds before memory access.
Document a distinct bounds failure status before enabling invalid inputs.

**Pass when** the original `GaloisField.class` produces a library that links
with `-nostdlib -Wl,-z,defs` on Linux x64. Compare all 256 × 256 inputs
with HotSpot and the [independent QR tests](../core/src/test/java/dev/goldberry/image/qr/encoding/GaloisFieldTest.java).
Check that `(0, 256)` returns zero through short-circuiting and that
`(1, 256)` and `(-1, 1)` fail without writing the result. Repeat calls
and run a separately linked native test executable with no JVM installed.
Use `gb_run` as the second caller. The direct library must still work
when the runtime archive is absent.

## First managed call

Develop this test alongside the bounded array work. It exercises the
opposite call direction from the native host. A compiled method must ask
the runtime for storage, then keep an array alive across a second allocation.

```java
class KeepAlive {
    static int run(int n, int x) {
        int[] first = new int[n];
        first[0] = x;
        int other = helper(n, x);
        return first[0] + other;
    }

    static int helper(int n, int x) {
        int[] second = new int[n];
        second[n - 1] = x;
        return second[0];
    }
}
```

1. In `dev.goldberry.compiler.wala`, resolve both methods and their
   allocation sites. Record that the helper can collect. Use the control
   flow and definitions to keep `first` live across the call.
2. In `dev.goldberry.compiler.llvm`, emit a frame for each activation,
   publish `first` and pass the frame to the helper. Use the checked
   [managed allocation protocol](compiler-runtime-plan.md#r1-first-allocation-from-llvm).
3. In the C test, force collection during the second allocation. Check
   that `run(1, 7)` gives 14 and `run(2, 7)` gives 7. Test negative and
   zero lengths, overflow and allocation failure with a sentinel result.
   Verify the heap releases both arrays on return.

This is a proposed test. Allocation and collection currently have C
coverage only. Cross-check the Java reference, the optimized native
program and the same program under forced collection before enabling
managed arrays.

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
