# Java 25 and LLVM 21 implementation checklist

[Scope, totals and estimates](compiler-semantics.md) · [Opcode and metadata map](compiler-jvm.md) ·
[Evidence](verification.md#semantic-inventory)

The classifications describe the `ba85e1e29` baseline. Later work on
[static initialization, arrays and generated roots](verification.md#qr-and-managed-arrays)
covers a subset of those operations.

One ID represents a behavior with a distinct check. A row names its
primary owner. For example, **M02** publishes live references in the
generated code and **H03** traces them in the runtime. A backend can
combine several rows in a patch. Read **Keep** as implemented for the
stated case, **Extend** as partial and **Add** as absent. The sizes on
compiler rows are [planning assumptions](compiler-semantics.md#effort).
**Excluded** keeps a reference ID outside the implementation plan.
See the [target boundary](compiler-plan.md#target-boundary).
Checks describe what to prove, including negative cases. Only the
[verification log](verification.md#semantic-inventory) reports executions.

## F. Input and verification

[JVMS §4](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-4.html) and the [JAR specification](https://docs.oracle.com/en/java/javase/25/docs/specs/jar/jar.html)
govern the input. These are dependencies on the Java reader or execution
environment. Keep them outside post-analysis lowering. The LLVM verifier
only sees a module after Java validation would have taken place.

| ID | State | Java requirement | LLVM 21 and Goldberry | Acceptance check |
|---|---|---|---|---|
| F01 | Extend | Select classes from files, directories and JARs. | WALA reads ordinary inputs. Establish module paths, duplicate handling and multi-release selection. | A versioned class shadows the base entry only on the applicable release. |
| F02 | Add | Enforce class version and preview rules. | Reject invalid major/minor pairs before analysis. Host policy controls 69.65535. | Load 69.0 and gate the preview variant. |
| F03 | Add | Validate class structure and constant pool. | Ensure descriptors, modified UTF-8, tag references, two-slot entries, flags, limits and attribute placement are checked. | Malformed pool reference produces a format error. |
| F04 | Add | Verify bytecode structure. | Check branch destinations, switch alignment, local ranges, return category and handler regions. | Reject a jump into an operand. |
| F05 | Add | Verify types and uninitialized values. | Require valid stack-map transitions, stack depth and constructor rules. LLVM type checks cannot prove them. | Refuse a path that uses an uninitialized receiver illegally. |
| F06 | Excluded | Legacy verification formats | No legacy subroutine execution or verifier fallback. | Reference only. |
| F07 | Extend | Preserve class metadata. | Keep Code, handler ranges, bootstrap data, source mappings, nest, record, sealed, module and reflective metadata needed after WALA. | Round-trip a record with annotations and a nested member. |
| F08 | Extend | Establish all analysis roots. | Seed callbacks, initialization, native exports, service providers and dynamically named actions. Iterate until stable. | Discover both counter actions and both Showcase startup callbacks. |
| F09 | Extend | Supply JDK and dependency code. | The baseline excluded library bodies. [Static JDK calls](verification.md#static-jdk-calls) now use the compiler JDK's `java.base`. Extend image and dependency selection while distinguishing missing bodies, abstract methods and native declarations. | Trace an ordinary JDK call and a native leaf. |

## W. WALA values and control flow

[JVMS §§2.5–2.6](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-2.html#jvms-2.6),
[JLS §15.7](https://docs.oracle.com/javase/specs/jls/se25/html/jls-15.html#jls-15.7),
[WALA IR](https://github.com/wala/WALA/wiki/Intermediate-Representation-%28IR%29)
and [LLVM functions and terminators](https://releases.llvm.org/21.1.0/docs/LangRef.html#terminator-instructions).
SSA has already removed Java stack shuffling.

| ID | State | Java requirement | LLVM 21 and Goldberry | Acceptance check |
|---|---|---|---|---|
| W01 | Extend S | Select the actual exported entry. | Keep the requested method reference separate from extra WALA roots and synthetic methods. | Reorder roots without changing the export. |
| W02 | Extend M | Assign representation to every parameter, constant and definition. | Map declared and inferred types to integers, float, double, reference or void. A null reference needs context. | Join null and a subtype without inventing an integer zero. |
| W03 | Keep | Follow reachable normal successors. | Use blocks and br for fall-through, goto and integer predicates. | A loop with an early exit returns the right value. |
| W04 | Keep | Preserve integer switch keys and defaults. | Use switch with shared destinations. | Exercise negative labels and two labels targeting one block. |
| W05 | Extend M | Merge values by incoming edge. | Associate phi inputs with WALA predecessor order and the actual LLVM predecessor after edge splitting. | Loop-carried references and two switch edges into a join. |
| W06 | Add S | Handle optional Pi refinements. | Disable explicitly or reuse the edge's value. Pi inherits from unary but must never negate. | Enable a null refinement and compare identities. |
| W07 | Extend M | Preserve evaluation order and abrupt completion. | Separate effects and lazy arms with branches. A select cannot suppress an already executed side effect. | If the left operand throws, the right operand leaves no trace. |
| W08 | Add L | Resolve effects across calls and cycles. | Compute possible targets and may-throw, collect, block, callback and memory effects to a fixed point. Keep unknowns conservative. | An allocating helper inside mutual recursion is detected. |
| W09 | Extend M | Maintain meaningful refusal and failure locations. | Use the original method and bytecode index, with context for synthetic and inlined operations. | Identify a failing helper from a nested caller. |
| W10 | Extend M | Preserve the semantics of missing and unreachable values. | Reject missing live inputs. Never treat undef, poison, freeze or unreachable as Java default initialization or an exception. | A live unsupported arm fails compilation even under optimization. |
| W11 | Keep | Finalize and check target IR. | Use the target triple and data layout, verify before and after optimization and emit a fresh relocatable object. | An invalid module fails before publishing an object. |

## N. Numeric and boolean values

[JLS §4.2](https://docs.oracle.com/javase/specs/jls/se25/html/jls-4.html#jls-4.2) and
[§5](https://docs.oracle.com/javase/specs/jls/se25/html/jls-5.html),
[JVMS §2.8](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-2.html#jvms-2.8),
[LLVM arithmetic](https://releases.llvm.org/21.1.0/docs/LangRef.html#binary-operations),
[conversions](https://releases.llvm.org/21.1.0/docs/LangRef.html#conversion-operations) and
[undefined behavior](https://releases.llvm.org/21.1.0/docs/UndefinedBehavior.html).

| ID | State | Java requirement | LLVM 21 and Goldberry | Acceptance check |
|---|---|---|---|---|
| N01 | Keep | Represent int and long constants and computations. | Use i32 and i64 with full bit patterns. | Minimum and maximum signed values. |
| N02 | Keep | Wrap integer add, subtract, multiply and negation. | Omit nsw and nuw unless separately proved. | Negating the minimum returns the minimum. |
| N03 | Keep | Preserve bitwise and signed comparison results. | Use and, or, xor and signed icmp. Build the three lcmp outcomes. | Equal and opposite-sign longs. |
| N04 | Keep | Mask shift distances. | And with 31 or 63 before matching the operand width. Use ashr versus lshr. | Negative, width and width-plus-one shifts. |
| N05 | Keep | Handle signed overflow for division and remainder. | Select a safe divisor before sdiv or srem. Java minimum divided by −1 wraps and its remainder is zero. | Test minimum and −1 at both widths. |
| N06 | Keep | Guard integer zero divisors in scalar mode. | Branch before division and propagate status 2. D08 covers managed failures. | A failed helper leaves the result untouched. |
| N07 | Keep | Widen or narrow integer expressions. | Use sext, trunc and zero extension of char. Preserve int computational width. | Compare byte −1 and char 65535. |
| N08 | Add S | Separate narrow storage and call types from computation. | Truncate byte and short, zero-extend char and normalize boolean at stores, returns and boundaries. | Store 2 to boolean bytecode storage and read back the low bit. |
| N09 | Add S | Represent floating constants and signed zeros. | Use binary32 and binary64. Preserve raw constant bits, fneg and both zero signs. | Different reciprocals of positive and negative zero. |
| N10 | Add M | Preserve Java floating evaluation. | Use the correct precision, rounding and subnormal mode. No implicit contraction, reassociation or fast-math assumptions. Restore the environment across foreign code. | A separate multiply and add differs from explicit fma. |
| N11 | Add S | Distinguish floating division and remainder from integer traps. | Use fdiv and frem with Java edge cases. Verify any lowered math helper and its dependency. | Zero divisor, infinity and negative remainder. |
| N12 | Add S | Implement floating comparison bias. | Use ordered and unordered fcmp predicates. cmpl yields −1 on NaN and cmpg yields 1. | NaN on either side, both zero signs. |
| N13 | Add S | Convert integers to floating types and between precisions. | Use sitofp, fpext and fptrunc under the required rounding mode. | Halfway rounding and widening after precision loss. |
| N14 | Add S | Saturate floating to integer conversions. | Use llvm.fptosi.sat or equivalent guards. Plain out-of-range fptosi gives poison. Convert to int before smaller widths. | NaN to zero, infinities to endpoints, then narrow. |
| N15 | Add M | Preserve observable floating bit operations. | Implement raw versus canonical NaN conversion, sign operations and Java min/max zero and NaN rules. Bitcast alone only covers raw transport. | Check noncanonical quiet NaN and both zero orders. |

## A. Objects, fields and arrays

[JVMS §6.5](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-6.html#jvms-6.5), [JLS §10](https://docs.oracle.com/javase/specs/jls/se25/html/jls-10.html),
[LLVM pointer arithmetic](https://releases.llvm.org/21.1.0/docs/GetElementPtr.html) and
[the memory model](https://releases.llvm.org/21.1.0/docs/LangRef.html#pointer-aliasing-rules).
Resolve first where the instruction requires it. A computed address
alone establishes neither an object's type nor a valid array index.

| ID | State | Java requirement | LLVM 21 and Goldberry | Acceptance check |
|---|---|---|---|---|
| A01 | Add M | Choose layout from the target ABI. | Use target pointer size, alignment, padding and field offsets. Split traced references from untraced bytes. Avoid stronger alias promises than Java provides. | Check hidden fields in a padded subclass against runtime offsets. |
| A02 | Add S | Preserve identity, null and reference equality. | Compare stable references or handles, distinguish equality from equals, and branch before dereference. | Two equal objects remain distinct. |
| A03 | Add M | Read and write static storage. | Use the declaring class slot and emit first-use checks on the executed path. Enforce static/final write restrictions. | Read an inherited field and skip the access on a false arm. |
| A04 | Add M | Read and write instance fields. | Resolve by owner, name and descriptor. Enforce receiver, access and legal final writes before typed loads or stores. | A hidden field and its parent retain different values. |
| A05 | Add M | Allocate an instance. | Resolve and initialize the class, reject abstract/interface allocation, create a fresh zeroed instance and expose allocation failure. | A constructor sees default values. |
| A06 | Add M | Preserve the construction protocol. | Use the same receiver through constructor chaining. Keep pre-super assignments, dynamic dispatch during construction and abrupt exits in order. | An override observes a partly initialized child. |
| A07 | Add M | Check cast and instanceof. | Call a shared subtype test, handle null separately and preserve the original reference or fail. | Null cast succeeds, null test is false, unrelated cast throws. |
| A08 | Add M | Allocate primitive and reference arrays. | Resolve the component as required. Check negative size and byte overflow. Zero contents and store the signed int length. | Test zero, negative and exhausted storage. |
| A09 | Add M | Allocate multiple dimensions. | Check all requested counts including after a zero. Recursively allocate distinct inner arrays, keeping parent and partial results live. | A zero outer count followed by a negative count still fails. |
| A10 | Add S | Read length and validate an index. | Check null first. One unsigned comparison can reject negative and high indices before address formation. | Null, −1, length and last element. |
| A11 | Add M | Access primitive array elements. | Match width, sign, boolean low bit, byte order and alignment. Keep neighboring elements independent. | Read the same bits as char and short. |
| A12 | Add M | Access reference array elements. | Use traced slots. After null and bounds, test the actual runtime component before storing a non-null value. | A widened array rejects an incompatible element without modifying it. |
| A13 | Add M | Implement array copy and clone paths. | Honor overlap, null, ranges, primitive kinds, shallow copying and the exact copied prefix on type failure. Use memmove only when valid. | Mid-copy failure leaves the successful prefix. |
| A14 | Add L | Prove when storage can be local. | Follow aliases, captures, identity, exceptions and escapes across returns, fields, loops and calls. Use managed allocation if the proof fails. | Reject or retain an escaping closure and its array. |

## D. Invocation, return and exceptional control flow

[JVMS §5.4.6](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-5.html#jvms-5.4.6) and
[§6.5](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-6.html#jvms-6.5),
[JVMS §2.10](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-2.html#jvms-2.10),
[JLS §11](https://docs.oracle.com/javase/specs/jls/se25/html/jls-11.html) and
[§14](https://docs.oracle.com/javase/specs/jls/se25/html/jls-14.html),
[LLVM calling conventions](https://releases.llvm.org/21.1.0/docs/LangRef.html#calling-conventions)
and [exception handling](https://releases.llvm.org/21.1.0/docs/ExceptionHandling.html). LLVM **invoke**
describes a call with an unwind edge. It does not select a Java method.

| ID | State | Java requirement | LLVM 21 and Goldberry | Acceptance check |
|---|---|---|---|---|
| D01 | Extend M | Build complete method signatures. | Include receiver, void, primitives, references, result ownership and managed execution context. Match calling convention at declaration and call. | A void helper followed by a long-returning helper in a loop. |
| D02 | Extend M | Invoke static methods. | Preserve declaring-class access and initialization including entry. Allow resolved JDK targets where available. | Only the declaring parent initializes. |
| D03 | Add M | Invoke constructors, private methods and super methods. | Apply invokespecial lookup and direct call rules including interface super. Preserve receiver checks. | A super call bypasses an override. |
| D04 | Add L | Dispatch virtual methods. | Respect overriding and actual receiver. Devirtualize only with proof. Null check after argument effects. | A branch selects two implementations and a null case. |
| D05 | Add L | Dispatch interface methods. | Handle implementations, maximally specific defaults, conflicts, Object methods and missing targets. | A binary-incompatible diamond fails as specified. |
| D06 | Add L | Call signature-polymorphic and dynamic sites. | Use the call-site descriptor, type adapters, bootstrap linkage and possibly changing target. Keep ordinary static calls separate. | An invokeExact mismatch fails before entering the body. |
| D07 | Add M | Handle recursive calls and stack limits. | Declare strongly connected methods before emission. Check stack availability and preserve frame visibility. | Mutual recursion returns or reports stack exhaustion. |
| D08 | Extend M | Route implicit exceptions. | Translate null, arithmetic, array, cast, monitor, allocation and linkage errors to the precise failing instruction. Keep scalar status at its boundary. | A caller catches a helper's divide failure. |
| D09 | Add M | Throw, catch and rethrow. | Preserve identity, convert a null throw to a null-pointer failure and bind the caught value. | Rethrow the original object after a collecting call. |
| D10 | Add L | Select handlers from protected ranges. | Search in class-file order by original offset and assignability. Restore locals and phi inputs from each throw edge. | An inner catch wins and a sibling throw sees its own locals. |
| D11 | Add M | Preserve cleanup and suppression. | Execute bytecode handlers and calls exactly once on each exit. Preserve finally overriding earlier completion and try-with-resources suppression. | A close failure follows a body failure. |
| D12 | Extend M | Complete frames and return. | Transfer the correct value only on success. Root returned objects until acquired, pop frames and propagate pending failure. | A returned alias survives collection, failure leaves output untouched. |
| D13 | Add M | Implement implicit method synchronization. | Acquire the receiver or class mirror and release on normal and abrupt exits, separate from explicit monitor instructions. | An exceptional synchronized static call releases its class lock. |

## M. GC, concurrency and foreign code generation

[JLS §17](https://docs.oracle.com/javase/specs/jls/se25/html/jls-17.html), [VarHandle](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/invoke/VarHandle.html),
[LLVM atomics](https://releases.llvm.org/21.1.0/docs/Atomics.html), [GC](https://releases.llvm.org/21.1.0/docs/GarbageCollection.html)
and [statepoints](https://releases.llvm.org/21.1.0/docs/Statepoints.html). These rows cover generated
operations. The H and T groups supply the corresponding runtime behavior.

| ID | State | Java requirement | LLVM 21 and Goldberry | Acceptance check |
|---|---|---|---|---|
| M01 | Add M | Enter managed code through a checked ABI. | Pass heap, frame chain and result through a versioned entry. Match data layout, argument extension and imported effects. | Fail a mismatched link. Keep scalar kernels independent. |
| M02 | Add L | Publish live reference roots. | Zero slots and expose header references before a possible collection, including parameters, handler state and phi inputs. Retire dead slots. | Force collection in a callee and bound retention across a loop. |
| M03 | Add M | Respect the collector's address and store contract. | Keep bases live across derived addresses and emit required barriers. Recompute or relocate addresses if a future collector moves them. | A field reference survives when the parent is its only root. |
| M04 | Add L | Generate safepoint and transition paths. | Poll loops and calls as required. Publish stable roots before blocking or entering foreign code and restore on reentry. | Stop a long loop and a blocked thread for collection. |
| M05 | Add M | Preserve Java plain shared accesses. | Do not compile possible races as unrestricted plain LLVM loads and stores. Use proven confinement or suitable atomic operations such as unordered where valid. | Racing reference writes never fabricate a pointer. |
| M06 | Add M | Preserve volatile synchronization order. | LLVM volatile alone supplies no Java happens-before relation. Use a validated atomic scheme, initially sequentially consistent for Java volatile accesses. | Message passing and store-buffering tests on two architectures. |
| M07 | Add L | Implement atomic operations and fences. | Map plain, opaque, acquire, release and volatile modes, strong and weak CAS, exchange and updates. Check alignment and failure ordering. | Failed CAS returns the witness without a write. |
| M08 | Add M | Protect final-field publication. | Preserve constructor freeze and dependent reads, including exceptional constructor exit and early escape rules. Avoid premature invariant-load promises. | A properly constructed object publishes its final reachable state. |
| M09 | Add M | Emit monitor boundaries. | Preserve null and ownership errors, lock ordering and memory effects at explicit enter/exit and D13. | A reentrant block exits by throwing. |
| M10 | Add L | Marshal native calls and callbacks. | Generate direct or typed indirect calls and callback entries ahead of time. Honor target ABI, aggregates, variadic promotions, return buffers and captured state. | Round-trip a padded struct through a callback on each ABI. |
| M11 | Add M | Preserve foreign-memory checks. | Check scope, thread, offset overflow, bounds, alignment, mutability and byte order before native access. | Closed arena, wrong thread and unaligned view. |
| M12 | Add M | Protect optimizer assumptions at runtime calls. | Use only truthful memory, unwind, capture, progress and return attributes. Keep observable roots and cleanup live through optimization. | An optimized call that collects or never returns retains its effects. |

## L. Loading, linking and initialization

[JVMS §5](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-5.html),
[JLS §12](https://docs.oracle.com/javase/specs/jls/se25/html/jls-12.html),
[§13](https://docs.oracle.com/javase/specs/jls/se25/html/jls-13.html)
and [ClassLoader](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/ClassLoader.html). LLVM symbols and global
constructors lack Java's loader identity, access checks and first-use
protocol. An image may precompute facts only if visible timing survives.

| ID | State | Java requirement | LLVM 21 and Goldberry | Acceptance check |
|---|---|---|---|---|
| L01 | Add | Load and define classes. | Model bootstrap and user loaders, delegation, runtime packages, circularity and loading constraints. | Same binary name under two defining loaders gives two types. |
| L02 | Add | Enforce module and package access. | Maintain layers, reads, exports and qualified access. Distinguish opens for reflection. | A non-exported package remains inaccessible. |
| L03 | Add | Maintain type relationships. | Include interfaces, primitive mirrors, array covariance, Object, Cloneable and Serializable. Check permitted subclasses. | An interface array and a forbidden sealed subclass. |
| L04 | Add | Resolve and cache symbolic references. | Keep constant pools scoped to their classes. Preserve linkage-error timing and repeated resolution failures. | An unexecuted bad reference stays unobserved until its specified use. |
| L05 | Add | Resolve fields. | Use the specified owner, superinterface and superclass search with name and descriptor. Detect absent or incompatible members. | An old caller reads a changed field. |
| L06 | Add | Resolve methods and interface methods. | Preserve inheritance, defaults, signature polymorphism and exact linkage errors before selection. | Changing static to instance fails even if a symbol exists. |
| L07 | Add | Check access and overriding. | Distinguish private nestmates, protected receiver, package access, final restrictions and module checks. | An invalid nest fails and a permitted private access succeeds. |
| L08 | Add | Prepare class state. | Allocate default-zero static storage per class identity. Apply ConstantValue entries at the specified initialization step. | Observe the prepared default during recursive use. |
| L09 | Add | Run initialization on active use. | Order superclass and qualifying superinterfaces before the class body, with special rules for interfaces. Include reflective and method-handle triggers. | Reading an inlined constant or class literal skips initialization. |
| L10 | Add | Serialize initialization and handle recursion. | Track the initializing thread, block competitors, allow recursive use by that thread and publish completion. | Two racing callers see one completed initialization. |
| L11 | Add | Cache initialization failure. | Wrap a non-Error as required, mark erroneous and propagate dependent failure. Handle wrapper allocation failure. | First and subsequent uses observe the specified different errors. |
| L12 | Add | Accept dynamically supplied code. | Provide an execution path for new bytecode, custom loaders, generated proxies and hidden classes. Invalidate closed-world assumptions where necessary. | A newly loaded subtype overrides an already linked call. |
| L13 | Add | Manage class lifetime. | Tie caches, mirrors, native libraries and statics to loader reachability. Unloading itself is optional. | No stale state crosses isolated applications. |

## H. Heap, references and exception services

[JVMS §§2.5–2.10](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-2.html#jvms-2.5), [JLS §12.6](https://docs.oracle.com/javase/specs/jls/se25/html/jls-12.html#jls-12.6),
[reference objects](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/ref/package-summary.html) and
[LLVM GC support](https://releases.llvm.org/21.1.0/docs/GarbageCollection.html). The
[current C heap](../compiler/runtime/include/gb_runtime.h) is precise
for the slots a single worker publishes.

| ID | State | Java requirement | LLVM 21 and Goldberry | Acceptance check |
|---|---|---|---|---|
| H01 | Extend | Allocate managed Java storage. | Extend checked, zeroed C allocations with type, size and reference maps for objects and arrays. | Overflow and exhaustion do not expose a partial object. |
| H02 | Add | Implement identity and clone services. | Supply stable identity hashes and fieldwise shallow copies, including Cloneable and exceptional paths. | Clone has new identity and shares referenced children. |
| H03 | Extend | Trace all Java roots. | Extend iterative tracing to class state, pending errors, thread and native handles as well as explicit frames and object slots. | A static cycle survives until the last root disappears. |
| H04 | Extend | Collect on a shared heap. | Replace the single-mutator lifetime limit with registration, stop coordination, blocked and foreign thread accounting and safe teardown. | A collection during thread handoff loses no object. |
| H05 | Add | Implement soft, weak and phantom processing. | Define reachability transitions, clearing and queue delivery distinct from ordinary strong slots. | Queued references clear in the required order. |
| H06 | Add | Support cleaners and reachability fences. | Keep a resource owner reachable to the specified point. Deliver explicit or automatic cleanup once. | A live native access cannot race premature cleanup. |
| H07 | Excluded | Legacy finalizers | No finalizer execution. Explicit close, cleaners and reachability fences remain separate. | Reference only. |
| H08 | Add | Construct and retain pending exceptions. | Create the specified error, cause and suppressed data, survive allocation failure and preserve a pending throwable across frames. | Low memory during exception construction. |
| H09 | Add | Supply frame and stack services. | Track depth, guards, logical Java frames, callers, source locations and hidden-frame filtering independently of native unwinding. | StackWalker and Throwable identify the correct caller after optimization. |
| H10 | Add | Implement async and uncaught termination paths. | Deliver supported asynchronous failures at permitted points and invoke uncaught handlers on the correct thread. | An unhandled child failure does not silently kill another thread. |

## Y. Dynamic linkage, metadata and reflection

[JVMS §5.4.3](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-5.html#jvms-5.4.3),
[java.lang.invoke](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/invoke/package-summary.html) and
[Class](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/Class.html). A code pointer alone cannot model a
caller-sensitive lookup, an adaptable handle or a rebindable call site.

| ID | State | Java requirement | LLVM 21 and Goldberry | Acceptance check |
|---|---|---|---|---|
| Y01 | Add | Represent runtime types. | Canonicalize Class mirrors including arrays, primitives and void, with defining loader, module and names. | Class identity survives repeated literals and reflection. |
| Y02 | Add | Provide string constants and interned identity. | Conserve UTF-16 code units, modified UTF-8 decoding, literal interning and reference equality. | Two classes share a literal containing NUL and a surrogate pair. |
| Y03 | Add | Link method types, lookups and direct handles. | Use lookup privileges, type identities and field, constructor, virtual and special reference kinds. | A privileged lookup succeeds where a public one fails. |
| Y04 | Add | Adapt method handles. | Implement exact and adapting invocation, conversions, varargs, combinators, bound receivers and typed failure. | A bound method reference adapts boxing and rejects an invalid cast. |
| Y05 | Add | Link dynamic constants. | Resolve nested bootstrap arguments and cache the chosen value or error per symbolic constant. | Two loads observe one chosen reference. |
| Y06 | Add | Link invokedynamic sites. | Preserve per-instruction linkage, bootstrap races, method type checks and BootstrapMethodError behavior. | Two instructions sharing a pool entry have independent sites. |
| Y07 | Add | Maintain call-site mutability. | Respect constant, mutable and volatile targets, syncAll and switch-point invalidation. | An already compiled caller observes a retargeted site. |
| Y08 | Add | Supply standard bootstrap targets. | Execute or faithfully support lambda factories, string recipes, record methods, constant bootstraps and pattern switches. | Captured lambda, null concatenation, record equality and exhaustive switch. |
| Y09 | Add | Expose reflection metadata. | Support fields, signatures, parameters, annotations, enclosing declarations, nests, records, sealed types and enum members. | Read a generic annotated record and its accessors. |
| Y10 | Add | Implement reflective invocation and access. | Check access and initialization, conversions, constructors, reflective arrays and InvocationTargetException wrapping. | Target failure is wrapped, argument failure is not. |
| Y11 | Add | Provide VarHandle objects. | Retain coordinate and value types, supported access modes and final-field restrictions. M07 handles the atomic operation. | An unsupported write and a mismatched coordinate fail correctly. |
| Y12 | Add | Discover services and resources. | Respect loader and module resource visibility, service ordering, lazy creation and failure. Include runtime metadata for generated bindings. | Load a named provider and distinguish a missing resource. |

## T. Threads, memory model and process lifetime

[JLS §17](https://docs.oracle.com/javase/specs/jls/se25/html/jls-17.html), [Thread](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/Thread.html),
[ScopedValue](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/ScopedValue.html), [Runtime](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/Runtime.html)
and [LLVM coroutines](https://releases.llvm.org/21.1.0/docs/Coroutines.html). The latter can transform
suspension points. Java scheduling and memory semantics still need an owner.

| ID | State | Java requirement | LLVM 21 and Goldberry | Acceptance check |
|---|---|---|---|---|
| T01 | Extend | Create and attach platform threads. | Extend the C worker into Java thread identity, groups, priorities, daemon policy and lifecycle. Attach foreign threads safely. | currentThread is stable and a second start fails. |
| T02 | Add | Implement start and termination visibility. | Publish actions across start, join and detection of termination. Include thread-local roots. | A child sees initialization and a joining parent sees its result. |
| T03 | Add | Provide reentrant monitors. | Maintain ownership, recursion count, contention and acquire/release effects on object and class locks. | Nested entry and non-owner exit. |
| T04 | Add | Maintain wait sets. | Release and regain full recursion depth, implement notify and notifyAll, timeouts, spurious wakeups and interaction with interruption. | A notified waiter returns only after reacquisition. |
| T05 | Add | Deliver interrupts and parking. | Handle interrupt state, test-and-clear, blocking I/O, sleep, park permits and timed waits. | Interrupt before and during blocking. |
| T06 | Add | Provide logical thread state. | Maintain thread locals, inheritable values, context loader and scoped bindings across nesting and failure. | Nested bindings restore on exceptional exit. |
| T07 | Add | Provide virtual thread semantics. | Support independent logical identity, suspension, resumption, thread-local state and interruptible blocking. Carrier strategy is implementation-specific. | Many blocked virtual threads resume with their own values. |
| T08 | Add | Validate the whole memory model. | Combine compiler and runtime ordering, default initialization, synchronization order, causality, final freeze and no word tearing. Keep C accesses compatible. | Publication and adjacent-element litmus cases on weak memory hardware. |
| T09 | Add | Start a Java SE 25 application. | Select eligible static or instance main, prefer the argument form, construct a receiver if needed, initialize the entry class and supply arguments. | An inherited no-arg method and an argument-taking alternative. |
| T10 | Extend | Terminate the process and isolate launches. | Coordinate non-daemon completion, hooks, exit versus halt, cancellation, worker join and remaining roots. | Hooks run according to the termination path and teardown releases handles. |

## P. Java SE library and operating system integration

The [Java SE module](https://docs.oracle.com/en/java/javase/25/docs/api/java.se/module-summary.html) defines
the platform boundary. See the [module census](compiler-jvm.md#java-se-modules),
[foreign API](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/foreign/package-summary.html),
[serialization specification](https://docs.oracle.com/en/java/javase/25/docs/specs/serialization/index.html) and
[JVMS §5.6](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-5.html#jvms-5.6). LLVM emits calls to linked functions.
Every imported service needs an implementation or an explicit capability
decision. Each row below is an integration area, potentially many patches.

| ID | State | Java requirement | LLVM 21 and Goldberry | Acceptance check |
|---|---|---|---|---|
| P01 | Add | Bootstrap core Java classes. | Establish Object, Class, System, String, Thread, boxed primitives and library initialization dependencies without running user code on the build JVM. | Start from a fresh image with different runtime properties. |
| P02 | Add | Supply reachable VM operations. | Lower to LLVM, a Goldberry runtime service or a target provider. No JDK native library linkage. | An unmapped reachable operation identifies the caller and target. |
| P03 | Add | Run ordinary Java library code. | Include dependency bodies, collections, streams, time, regex, math, text and class-file APIs. Validate Math and StrictMath separately where required. | Compare library results, exceptions and floating corner cases. |
| P04 | Add | Support low-level library primitives. | Identify implementation-specific operations such as internal Unsafe, direct buffers, native allocation and parking. Substitute by contract only where needed. | A direct buffer remains live and is released correctly. |
| P05 | Add | Implement the foreign-memory API. | Own native segments, shared and confined arenas, lifetime, slicing, mapped files, cleanup and access policy. M11 emits checks. | Closing an arena invalidates outstanding views. |
| P06 | Add | Bind known foreign signatures. | Resolve runtime addresses once per library lifetime. Support precompiled call shapes and callbacks. Diagnose unknown shapes before invoking them. | A callback survives collection and no longer runs after teardown. |
| P07 | Add | Expose the host environment. | Supply process and standard streams, properties, time sources, locale, charset and time zone data, subprocesses and signals where applicable. | A fresh process observes the target clock and environment. |
| P08 | Add | Provide files, NIO and archives. | Handle paths, descriptors, channels, selectors, mappings, locking, compression, JAR and asynchronous completion. | Cancellation and close race without double completion. |
| P09 | Add | Provide networking and HTTP. | Resolve addresses, socket readiness, interruption, TLS provider access, HTTP clients and WebSockets. | Loopback timeout and orderly close. |
| P10 | Add | Integrate platform security providers. | Respect provider selection, randomness sources, certificates, GSS, SASL and XML signature services through established implementations. | A configured provider is found and unavailable services fail correctly. |
| P11 | Excluded | Legacy Java object serialization and RMI | No compatibility layer for serialized object streams or remote objects. | Reference only. |
| P12 | Excluded | Java desktop and data transfer | No `java.desktop`, AWT, Swing or Java desktop peers. | Reference only. |
| P13 | Add | Supply observability and preferences. | Provide logging, preferences, management, thread and memory counters and the management interfaces supported by the runtime. | Read a thread count, persist a preference and emit a log record. |
| P14 | Add | Integrate Java instrumentation. | Expose agent entry points, class transformation, capabilities, optional redefinition and retransformation behavior. | Transform before use and report unsupported capabilities. |
| P15 | Add | Integrate language tools and scripting APIs. | Handle provider discovery and any dynamically generated classes. Compiler and scripting engine implementations are separate choices. | Discover a supplied provider and handle an absent one. |
| P16 | Add | Cover SQL and transactions. | Support JDBC drivers, RowSet, naming and transaction interfaces via available providers. | Load an external test driver and close the result. |
| P17 | Add | Cover XML processing. | Include XML parsing, validation, transforms, provider factories and required resources. | Validate a document and check provider lookup. |

## X. Separate optional platform interfaces

[Java SE 25 lists these three interfaces as optional](https://docs.oracle.com/en/java/javase/25/docs/api/java.se/module-summary.html).
Their specifications are [JNI](https://docs.oracle.com/en/java/javase/25/docs/specs/jni/index.html), [JVM TI](https://docs.oracle.com/en/java/javase/25/docs/specs/jvmti.html)
and [JDWP](https://docs.oracle.com/en/java/javase/25/docs/specs/jdwp/jdwp-spec.html). They are outside the main total.

| ID | State | Java requirement | LLVM 21 and Goldberry | Acceptance check |
|---|---|---|---|---|
| X01 | Add | JNI compatibility. | Implement native registration, environments, local, global and weak handles, pinning, exceptions and thread attachment. | Load a JNI library that calls back into Java. |
| X02 | Add | JVM TI agent compatibility. | Provide capabilities, events, inspection, suspension and supported class changes. | An agent observes a class prepare event. |
| X03 | Add | JDWP compatibility. | Provide transport, object and frame IDs, requests, suspension and stepping. LLVM debug metadata alone is insufficient. | A debugger sets a breakpoint and resumes. |
