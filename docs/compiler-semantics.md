# Java SE 25 versus LLVM 21

**I count 55 open compiler changes between WALA and LLVM** for Goldberry.
Ten extend existing behavior and 45 add behavior. Beyond the compiler
there are 44 runtime items, 8 input and analysis items and 15 Java SE
library integration areas. That gives **122 open items** for the
[selected target](compiler-plan.md#target-boundary). The full specification
comparison retains four excluded items and three optional interfaces.

[All changes and acceptance checks](compiler-changes.md) ·
[All JVM instructions, metadata and modules](compiler-jvm.md) ·
[Reuse options](#reuse-options) ·
[Measurements](verification.md#semantic-inventory)

## How to read the count

The specifications define observable behavior. They prescribe no number
of patches. I counted a rule once when it needs a distinct implementation
decision and a test. One bounds check serves many instructions. One
call instruction can require dispatch, initialization, exception handling
and GC support. The same rule can be implemented in a shared helper.
The count assumes the current [WALA frontend](../compiler/src/main/java/dev/goldberry/compiler/wala/WalaMain.java),
[direct emitter](../compiler/src/main/java/dev/goldberry/compiler/llvm/WalaLlvm.java)
and [C17 runtime](../compiler/runtime/include/gb_runtime.h) at `ba85e1e29`.

| Primary owner | Keep | Extend | Add | Open |
|---|---:|---:|---:|---:|
| Input and analysis | 0 | 4 | 4 | 8 |
| **Compiler after WALA** | **10** | **10** | **45** | **55** |
| Runtime | 0 | 5 | 39 | 44 |
| Java SE library and OS integration | 0 | 0 | 15 | 15 |
| **Total** | **10** | **19** | **103** | **122** |

**Keep** means the stated case already has an implementation.
**Extend** and **Add** are the open items. The first three rows count
specific behaviors. The library row counts subsystems, each of which
can require many adapters and tests. JNI, JVM TI and JDWP appear
[separately](compiler-changes.md#x-separate-optional-platform-interfaces)
because [Java SE 25 makes them optional](https://docs.oracle.com/en/java/javase/25/docs/api/java.se/module-summary.html).

### Changes by area

| ID | Checklist | Keep | Extend | Add | Open |
|---|---|---:|---:|---:|---:|
| F | [Input and verification](compiler-changes.md#f-input-and-verification) | 0 | 4 | 4 | 8 |
| W | [WALA values and control flow](compiler-changes.md#w-wala-values-and-control-flow) | 3 | 6 | 2 | 8 |
| N | [Numeric and boolean values](compiler-changes.md#n-numeric-and-boolean-values) | 7 | 0 | 8 | 8 |
| A | [Objects, fields and arrays](compiler-changes.md#a-objects-fields-and-arrays) | 0 | 0 | 14 | 14 |
| D | [Invocation, return and exceptional control flow](compiler-changes.md#d-invocation-return-and-exceptional-control-flow) | 0 | 4 | 9 | 13 |
| M | [GC, concurrency and foreign code generation](compiler-changes.md#m-gc-concurrency-and-foreign-code-generation) | 0 | 0 | 12 | 12 |
| L | [Loading, linking and initialization](compiler-changes.md#l-loading-linking-and-initialization) | 0 | 0 | 13 | 13 |
| H | [Heap, references and exception services](compiler-changes.md#h-heap-references-and-exception-services) | 0 | 3 | 6 | 9 |
| Y | [Dynamic linkage, metadata and reflection](compiler-changes.md#y-dynamic-linkage-metadata-and-reflection) | 0 | 0 | 12 | 12 |
| T | [Threads, memory model and process lifetime](compiler-changes.md#t-threads-memory-model-and-process-lifetime) | 0 | 2 | 8 | 10 |
| P | [Java SE library and operating system integration](compiler-changes.md#p-java-se-library-and-operating-system-integration) | 0 | 0 | 15 | 15 |

The post-WALA work is **W, N, A, D and M**. Objects and arrays, calls
and exceptions, and coordination with the runtime account for **39 of
the 55**. I found no need to patch LLVM itself. Goldberry needs additional
bindings in [Llvm](../compiler/src/main/java/dev/goldberry/compiler/llvm/Llvm.java)
to express these decisions through existing LLVM facilities.

Three compiler items are specific to this project. W06 guards WALA's
optional Pi nodes, W09 improves compilation diagnostics and A14 proves
an allocation can stay local for a standalone kernel. A backend that
leaves Pi disabled, retains current diagnostics and always allocates on
the managed heap can omit those three. That leaves **52** compiler items
under the same grouping. The JVM specification does not require any
particular internal representation, allocation strategy or collector.

## Effort

For one engineer familiar with both IRs, the following is a **low-confidence
sizing model** for the 55 compiler items. It includes lowering and focused
tests on one 64-bit target with the required runtime interfaces available.
Each open compiler row carries a size so the rates can be changed.

| Size | Work included | Items | Days each | Engineer-days |
|---|---|---:|---:|---:|
| S | Local rule or instruction selection with edge cases | 10 | 1–3 | 10–30 |
| M | Several instruction forms, control-flow changes or a service call | 35 | 4–10 | 140–350 |
| L | Interprocedural reasoning, dynamic dispatch, GC, atomics or ABI coordination | 10 | 11–30 | 110–300 |
| **Compiler only** | | **55** | | **260–680** |

That is **52–136 engineer-weeks** at five days per week. This is an
assumption-based range. It covers all the compiler rows, including
calls whose set of possible targets can grow after the program starts.
It excludes building the runtime and porting the class libraries.
There is no measured team velocity for these changes. Recalculate after
one representative item of each size. Changing the medium estimate by
one day moves the total by 35 days.

A standalone implementation of all Java SE services is a larger project.
Sizing the runtime and library rows needs the actual reachable native
providers and test results for each application. For instance, accepting a new
subclass after linking requires a way to run unseen code and preserve
dispatch assumptions. A fixed native image that rejects that class
has a smaller scope than Java SE. The [JDK census](compiler-jvm.md#java-se-modules)
found 1,425 native declarations in 259 classes. That figure is specific
to this JDK build and includes out-of-scope modules. Only reachable
operations require a binding.

## Where the specifications differ

The [Java Language Specification](https://docs.oracle.com/javase/specs/jls/se25/html/index.html)
defines source behavior. The [JVM Specification](https://docs.oracle.com/javase/specs/jvms/se25/html/index.html)
defines the class-file contract after Java compilation.
[WALA](https://github.com/wala/WALA/wiki/Intermediate-Representation-%28IR%29)
supplies analysis facts. The [LLVM 21.1 Language Reference](https://releases.llvm.org/21.1.0/docs/LangRef.html)
defines the program the optimizer is allowed to transform. A valid LLVM
module can still compute the wrong Java result.

| Java obligation | What LLVM provides | Required decision |
|---|---|---|
| [Types, frames and values](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-2.html) | Typed SSA, opaque pointers and target data layout | Retain Java types, loader identities, signedness at uses, stack categories, nullability and declared field owners beyond the LLVM type. |
| [Left-to-right evaluation and abrupt completion](https://docs.oracle.com/javase/specs/jls/se25/html/jls-15.html#jls-15.7) | Branch, phi and select with [undefined and poison cases](https://releases.llvm.org/21.1.0/docs/UndefinedBehavior.html) | Guard side effects and invalid operations before executing them. A select cannot undo a call or an invalid load. |
| [Primitive conversions](https://docs.oracle.com/javase/specs/jls/se25/html/jls-5.html#jls-5.1.3) and [floating rules](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-2.html#jvms-2.8) | Precision-specific operations, optional fast-math flags and saturating intrinsics | Preserve signed zero, subnormals, NaN comparisons, conversion limits and separate rounding. Use `llvm.fptosi.sat` or checked conversion for out-of-range inputs. |
| [Object and array operations](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-6.html#jvms-6.5) | [GEP](https://releases.llvm.org/21.1.0/docs/GetElementPtr.html), load, store and atomics | Establish lifetime, target layout and type. Perform the right checks in order. Use `inbounds`, alignment and alias attributes only with proof. |
| [Loading and initialization](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-5.html#jvms-5.5) | Linkage, globals and constructors | Keep class state per defining loader. Trigger initialization at the specified use, preserve dependency order, thread ownership, reentry and failure. |
| [Member resolution and method choice](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-5.html#jvms-5.4) | Direct and indirect calls with an ABI | Separate symbolic resolution from target selection. Preserve access failures, overrides, interface ambiguity and receiver checks, even after devirtualization. |
| [Dynamic constants and call sites](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-5.html#jvms-5.4.3.6) | Constants and function pointers | Resolve bootstrap arguments, types and caller privileges. Cache a dynamic constant by symbolic reference and an invokedynamic linkage by instruction, including failure. |
| [Exceptions](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-2.html#jvms-2.10) | [Unwind edges and platform exception handling](https://releases.llvm.org/21.1.0/docs/ExceptionHandling.html) | Preserve the throwable, original offset, handler order and visible state. A pending exception plus explicit branches is also possible. Status alone loses object identity. |
| [Heap and reachability](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/ref/package-summary.html) | [GC integration mechanisms](https://releases.llvm.org/21.1.0/docs/GarbageCollection.html) | Publish live references, scan objects, coordinate safepoints and process reference queues. The current non-moving collector can start with explicit frames. |
| [Java memory model](https://docs.oracle.com/javase/specs/jls/se25/html/jls-17.html) | [Atomic orderings](https://releases.llvm.org/21.1.0/docs/Atomics.html), fences and a separate volatile flag | Account for racy plain reads, atomicity, volatile synchronization order, final-field freeze, no word tearing and transitive visibility. Check the C side too. |
| [Monitors](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/Object.html) and [threads](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/Thread.html) | Calls, atomics, thread-local storage and optional coroutine transforms | Implement monitor ownership, wait sets, lifecycle, interruption and logical thread state. OS thread-local storage alone breaks virtual-thread identity across carriers. |
| [Foreign calls and memory](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/foreign/package-summary.html) | Target calling conventions, pointers and native symbols | Enforce arena scope and access rules, map descriptors to ABI details, maintain handles and attach callbacks to the runtime. |
| [Libraries and process lifecycle](https://docs.oracle.com/javase/specs/jls/se25/html/jls-12.html) | Linked code and object files | Supply class libraries and VM services, entry selection, metadata, providers, resource lookup, host services and shutdown. |

### Four cases a verifier alone would miss

1. **A failed array store.** At `aastore`, the operands have already
   been evaluated. With a null array, bad index and incompatible value,
   the null failure wins. With a live array and bad index, bounds wins.
   Only a compatible in-range store reaches memory. A speculative load
   or store can invalidate the program before its error branch.
2. **An initializer that throws.** A non-`Error` failure normally becomes
   `ExceptionInInitializerError`. A later active use of the erroneous
   class fails with `NoClassDefFoundError`. Retrying a global initializer
   loses that state. [JVMS §5.5](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-5.html#jvms-5.5)
3. **A call through an interface.** One possible implementation in the
   graph does not remove argument side effects, a null receiver failure
   or future changes to the class universe. A direct call needs a valid
   closed-world proof or a guard and a correct fallback.
4. **Publication through a flag.** A writer stores a payload and then
   sets a Java volatile flag. A reader observing the flag must see the
   payload. LLVM's `volatile` controls accesses without providing that
   inter-thread guarantee. Validate the chosen atomic scheme against
   [JLS §17.4](https://docs.oracle.com/javase/specs/jls/se25/html/jls-17.html#jls-17.4).

## Coverage and dependencies

| Specification | Treatment in a bytecode compiler |
|---|---|
| JLS 1–3, 16, 18–19 | Grammar, lexical processing, definite assignment and inference belong to the source compiler. Preserve the resulting binary and its version. |
| JLS 4–10 | Type erasure and overload selection have already happened. Retain runtime conversions, boxing identity, array types, access, reflection, modules, enums, records and interface behavior. |
| JLS 11–13 | Preserve exceptions, binary compatibility, startup, loading, initialization, construction and termination. Link old callers against changed definitions in tests. |
| JLS 14–15 | Preserve branches, assertions, patterns, expression order, method references, lambdas and cleanup in the emitted control flow and bootstrap calls. |
| JLS 17 | Test the memory model across generated code, runtime and foreign transitions together. |
| JVMS 1–3 | Match the abstract machine's observable behavior. Locals, stack manipulation and example bytecode sequences need no second interpreter after SSA construction. |
| JVMS 4–5 | Validate inputs, account for [17 constant tags and 30 attributes](compiler-jvm.md#constants-and-attributes), and implement linking and initialization. |
| JVMS 6–7 | [All 202 defined bytes](compiler-jvm.md#all-jvm-instructions) are mapped. Of those, 61 reduce to SSA or encoding details, 54 have the primary operation, 10 have partial support, 74 need new behavior and 3 are legacy. |
| Java SE API | [All 20 required modules](compiler-jvm.md#java-se-modules) are inventoried by class, method body and native declaration. This is a subsystem review, without exhaustive per-method conformance testing. |

The [WALA survey](verification.md#semantic-inventory) found 22 of 23
visitor families in both application walks. It also missed actual
callbacks. Neither a visitor count nor a graph traversal certifies a
working application. The [current ABI](../compiler/README.md) handles
a static scalar entry. Its worker and heap have [separate C evidence](verification.md#native-runtime-kernel).

## Reuse options

**Selected approach.** Goldberry owns Java execution. Reuse the JDK 25
class libraries as input, WALA analysis, LLVM code generation and the
C17 runtime. See [ADR-0895](snapshot/adr/0895-goldberry-owns-java-execution.md)
and the [reuse assessment for all 122 active items](compiler-reuse.md).
Of the 55 compiler items, 11 have a direct mechanism, 18 need adaptation
and 26 need Goldberry rules. All still require integration and tests.

The [earlier host experiments](verification.md#compiler-host-reuse)
established interoperability for the scalar ABI. The independent
compiler has no host fallback. Its [separate experiments](verification.md#independent-compiler-reuse)
test JDK bodies and the native runtime without handing Java execution
to a second compiler.

### Implementation order for an independent Java runtime

1. **Set the execution boundary.** Start with a fixed class universe,
   validate the complete root set and diagnose unsupported late loading.
   Keep L12 open until the runtime can accept new bodies and update
   dispatch without a host JVM.
2. **Make contracts explicit.** Establish typed values, effect order,
   precise error edges, target layout and managed calling conventions
   (W, D01, D08, M01). Work on N can proceed independently.
3. **Bring up managed execution.** Integrate class state, objects,
   arrays, dispatch, exception identity and live roots together
   (A, D, L, H, M02–M04). Force collection at every possible allocation.
4. **Exercise dynamic and concurrent behavior.** Qualify bootstrap
   linkage, metadata, monitors, thread transitions and atomic orderings
   (Y, T, M05–M12). Compare optimized and unoptimized executions.
5. **Qualify libraries and targets.** Trace actual JDK calls and
   callbacks, match each native requirement to a provider, then test
   each supported ABI. Keep [runtime milestones](compiler-runtime-plan.md)
   and [compiler milestones](compiler-plan.md) as delivery steps.

For every item compare observable results, side effects and failure order
with JDK 25. For concurrency check allowed outcomes against the memory
model. A single HotSpot run is insufficient. Record compilation, linking
and target execution separately. Preserve the scalar ABI and reject
unimplemented cases with a location whenever available.
