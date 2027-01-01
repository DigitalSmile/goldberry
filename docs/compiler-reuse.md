# Reuse in the independent Java compiler

**Keep WALA for analysis, LLVM 21 for native code and Goldberry's C17
runtime for managed execution.** Use JDK 25 tools at build time and compile
the reachable Java library methods from the target JDK. An executable
must work without HotSpot, GraalVM Native Image or a shared JVM library.
[Decision](snapshot/adr/0895-goldberry-owns-java-execution.md) ·
[Reproduce the research](verification.md#independent-compiler-reuse)

## Results

Each of the [122 active items](compiler-changes.md) has one primary
recommendation. **Use** means a supported operation already does the main
job, with binding and tests left. **Adapt** means an existing implementation
can supply a substantial part but needs Java-specific integration.
**Own** means Goldberry must specify and implement the rule. An item can
still use library primitives in that category.

| Work | Use | Adapt | Own | Open |
|---|---:|---:|---:|---:|
| Input and analysis | 2 | 4 | 2 | 8 |
| **Between WALA and LLVM** | **11** | **18** | **26** | **55** |
| Runtime | 0 | 15 | 29 | 44 |
| Java SE library and OS integration | 0 | 11 | 4 | 15 |
| **Total** | **13** | **48** | **61** | **122** |

These are engineering judgments for the independent compiler. The 15
library rows are whole subsystems. The [original estimate](compiler-semantics.md#effort)
already assumes WALA and LLVM, so subtracting 29 compiler items would
count the benefit twice. The [target boundary](compiler-plan.md#target-boundary)
excludes F06, H07, P11 and P12. The ten existing cases and optional
JNI, JVM TI and JDWP interfaces stay outside the open count.

### Effort between WALA and LLVM

Applying the [same size assumptions](compiler-semantics.md#effort) to the
55 compiler rows shows where the uncertainty lies. Eight of the ten large
items require Goldberry to define the behavior. They include effect
analysis, escape proofs, dispatch, exception routing and GC coordination.

| Choice | Small | Medium | Large | Estimated engineer-days |
|---|---:|---:|---:|---:|
| Use | 9 | 2 | 0 | 17–47 |
| Adapt | 1 | 15 | 2 | 83–213 |
| Own | 0 | 18 | 8 | 160–420 |
| **Total** | **10** | **35** | **10** | **260–680** |

This is a low-confidence estimate for one target with runtime interfaces
available. It excludes implementing those services. The first useful
calibration is to measure N14 (direct conversion), A08 (managed array
allocation) and M02 (live roots) through executable tests. Count actual
compiler time separately from runtime and test infrastructure work.

### What the experiments settled

| Question | Evidence on Linux x64 | Implication |
|---|---|---|
| Can WALA consume the target JDK? | Across the 20 modules required by `java.se`, WALA 1.9.0 produced IR, def-use information and type-inference results for all 147,268 methods with Code attributes. | Reuse WALA. This tests one method at a time. Type precision, complete call graphs and successful lowering are separate questions. |
| Can the existing emitter reuse actual JDK bodies? | Four unmodified JDK methods emitted through a temporary primordial-root graph. All 164,736 successful cases matched Java. Three zero divisors preserved the output. The C17 host ran one object without a JVM. | Retain the original bytecode. Extend root selection and initialization before admitting JDK calls in the CLI. These four methods were deliberately selected leaves. |
| Can we link the JDK's native libraries unchanged? | The local `libjava.so` declares a dependency on `libjvm.so` and imports 153 `JVM_*` symbols. Even `libnio.so`, with zero such direct imports, needs `libjava.so`. | Resolve the full dependency chain before accepting an implementation. Bind required VM services explicitly. |
| Can optimized LLVM use the current collector? | A handwritten IR probe published a parent root, collected inside a helper, recovered 42, dropped the root and reclaimed the object. A zero budget preserved the output sentinel. | Keep the existing collector through the first managed call. The Java emitter now [publishes roots](verification.md#qr-and-managed-arrays). Exception paths and liveness remain open. |
| Can LLVM implement the numerical primitives? | Saturation, checked byte counts, overlapping copies and floating remainder passed optimized execution. The object imported `memmove` and `fmod`. | Check the actual imports. An intrinsic can introduce an external dependency even in a small method. |
| Does a dynamic address require libffi? | The [native call probe](verification.md#native-call-options) passed with a cached function pointer, a callback with context and two concrete variadic shapes. | Generate typed calls ahead of time. Reject unknown signatures. Keep libffi as a benchmark comparison only. |

### Which services to implement first

Restricting the [survey](../compiler/src/test/java/dev/goldberry/compiler/wala/JdkSurvey.java)
to callers in `java.base` gives 5,090 ordinary sites resolving to 632
distinct native declarations. This is a starting point for prioritization.
The full Java SE census includes excluded modules. A receiver may change the selected method.
Reflection, implicit VM operations and native callbacks can also add work.

| Declared operation | Sites | First shared dependency |
|---|---:|---|
| `System.arraycopy` | 770 | Array kinds, bounds, overlap and checked reference copies |
| `Object.clone` | 753 | Array copy, instance field maps, identity and Cloneable |
| `Object.getClass` | 549 | Per-type metadata and canonical class mirrors |
| `Thread.currentThread` | 333 | Worker attachment and logical Java thread identity |
| `Class.isAssignableFrom` | 164 | Class, interface and array relationships |

The first three cover **40.7%** of those sites. The same module contains
2,347 dynamic sites in this build, including 1,763 lambda factories,
515 record methods and 69 switches. Count application bootstraps
separately, especially string concatenation. These are static sites,
without execution weighting. [Reproduction](verification.md#native-call-options)

1. **Establish the execution contract.** Extend the [initializer walk](compiler-plan.md#1-find-the-required-initializers)
   to target libraries. Define a single type descriptor shared by allocation,
   class mirrors, assignability, dispatch and GC. Keep the scalar ABI intact.
2. **Prove managed arrays and exceptional exits.** Build on the
   [forced collection test](verification.md#qr-and-managed-arrays). Implement
   primitive copy, checked reference copy, array clone and class queries.
3. **Expand library reachability.** Compile an ordinary library call with
   its initialization dependencies. Bring up strings and captured lambdas.
   Require a method, call path and target contract for each missing service.
4. **Measure an application before estimating the port.** Include woven
   actions, resources and callbacks. Run the counter, then Showcase. Record
   the reachable subset, unresolved imports, result comparisons and memory
   behavior before setting an application delivery date.

## Candidate selection

| Component | Recommendation | Reason and limit |
|---|---|---|
| [JDK Class-File API](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/classfile/ClassFile.html), [hierarchy resolver](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/classfile/ClassHierarchyResolver.html) | Use on the build JVM | Read attributes and verify class models. The resolver has to represent the target. Keep version policy, linkage errors and runtime access control separate. |
| [WALA IR](https://github.com/wala/WALA/wiki/Intermediate-Representation-%28IR%29), [type inference](https://wala.github.io/javadoc/com/ibm/wala/analysis/typeInference/TypeInference.html), [pointer analysis](https://github.com/wala/WALA/wiki/Pointer-Analysis) | Reuse the installed 1.9.0 | Start with hierarchy and def-use. Use a pointer-analysis call graph where receiver precision matters. Neither analysis supplies the application's external roots. |
| [LLVM 21 IR](https://releases.llvm.org/21.1.0/docs/LangRef.html), [atomics](https://releases.llvm.org/21.1.0/docs/Atomics.html) and [GC interfaces](https://releases.llvm.org/21.1.0/docs/GarbageCollection.html) | Extend the current C API bindings | Use existing operations, target layouts and optimization passes. Maintain Java evaluation order, exceptions, memory model and root safety in Goldberry. |
| [OpenJDK 25](https://openjdk.org/projects/jdk/25/) | Prefer original Java library methods from the selected image | Pin the JDK build when comparing results. Review the exact [distribution terms](https://github.com/openjdk/jdk25u/blob/master/LICENSE), per-file notices and dependencies before redistributing derived artifacts. No JDK code was vendored by this research. |
| [qbicc class library](https://github.com/qbicc/qbicc-class-library/blob/17.x/pom.xml) and [TeaVM](https://teavm.org/docs/intro/overview.html) | Design references only | The reviewed qbicc branch targets 17 and pins qbicc and OpenJDK versions. TeaVM targets a different execution environment. Neither was demonstrated to provide a compatible Java 25 runtime ABI. |
| [rpmalloc](https://github.com/mjansson/rpmalloc), [libuv threading](https://docs.libuv.org/en/v1.x/threading.html), [files](https://docs.libuv.org/en/v1.x/fs.html) and [TCP](https://docs.libuv.org/en/v1.x/tcp.html) | Keep the pinned 2.0.1 and 1.53.0 dependencies | Continue to allocate through the current runtime. Reuse OS primitives where contracts fit. Java ownership, interruption and synchronization stay explicit. |
| [MMTk](https://docs.mmtk.io/api/mmtk/vm/trait.VMBinding.html), [BDWGC](https://github.com/bdwgc/bdwgc) and [Eclipse OMR](https://github.com/eclipse-omr/omr) | Defer a collector or framework replacement | MMTk needs object, scanning and collection bindings. Conservative tracing changes retention. OMR would introduce a second runtime integration. Revisit only if the existing collector fails measured requirements. |
| [LLVM calls](https://releases.llvm.org/21.1.0/docs/LangRef.html#call-instruction) and [JDK foreign calls](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/foreign/Linker.html) | Generate direct calls or typed indirect calls with known signatures | The build tool uses the JDK linker. The target handles segment checks, calling conventions and callback ownership. [Native call plan](compiler-runtime-plan.md#native-calls) |
| [LLVM ORC](https://releases.llvm.org/21.1.0/docs/ORCv2.html) and [coroutines](https://releases.llvm.org/21.1.0/docs/Coroutines.html) | Investigate only for late bytecode and suspended execution | ORC can materialize code. It needs a verified path from new class bytes to IR, dispatch updates and a runtime compiler. Coroutine transforms do not supply a Java scheduler. Neither is included in the native probe. |

For the first standalone image, resolve a fixed class universe and
diagnose unsupported late definitions. General class loading remains
open under L12. For native libraries prefer narrow, tested bindings to
underlying providers such as [zlib](https://zlib.net/manual.html) where
appropriate. A native JDK library without direct VM imports may still
load another one that has them.

## Ownership by checklist ID

See the [acceptance test for each ID](compiler-changes.md) and the
[opcode map](compiler-jvm.md). Multiple IDs on one line share a reuse
decision. The survey counts and the recommendations are distinct.

### Input and analysis

| IDs | Choice | Reuse candidate | Goldberry work |
|---|---|---|---|
| F01 | Use | JarFile, ModuleFinder and ModuleReader | Choose the target release, loader and module path. Reject duplicates consistently. |
| F02 | Own | JDK version constants | Define supported class versions, preview and target-image policy. |
| F03 F04 F05 | Adapt | ClassFile.parse and verify | Supply a hierarchy resolver for the target, force required lazy reads and test format, stack and uninitialized-value errors separately. |
| F07 | Use | JDK class models and attribute accessors | Read the attributes lost in SSA. Keep them keyed by the original declaration. |
| F08 | Own | WALA call graph and existing model weaver | Supply service, resource, callback and generated binding roots. No solver discovers all external entry points. |
| F09 | Adapt | ModuleReader plus WALA primordial scope | Keep the application root while admitting reachable JDK bodies and identifying native leaves. |

### WALA values and control flow

| IDs | Choice | Reuse candidate | Goldberry work |
|---|---|---|---|
| W01 | Use | CallGraph.getNodes with the requested MethodReference | Select the exported method independently of analysis roots and validate uniqueness. |
| W02 | Adapt | WALA TypeInference, descriptors and LLVM types | Handle top, null, signedness, primitive storage and reference joins. An inferred type alone cannot choose a layout. |
| W05 | Adapt | WALA CFG, predecessor order and LLVM phi | Map the actual predecessor after checks, exceptional edges and root publication split the block. |
| W06 | Use | WALA SSAOptions | Leave Pi disabled in the current pipeline. Guard against mistaking future refinements for negation. |
| W07 | Own | SSA control flow and LLVM branches | Keep operands, side effects and the first observable failure ordered. |
| W08 | Own | WALA call graph, SCC traversal and data-flow solvers | Define and propagate the effects of unknown, recursive, native and collecting calls. |
| W09 | Use | WALA bytecode indices, source tables and method references | Preserve context for synthetic methods and failed resolution. |
| W10 | Own | LLVM verifier plus diagnostics | Reject missing live values before emission. LLVM cannot decide whether an unreachable path is legal in Java. |

### Primitive semantics

| IDs | Choice | Reuse candidate | Goldberry work |
|---|---|---|---|
| N08 | Use | LLVM trunc, sext, zext and and | Select the declared Java width and normalize boolean stores and returns. |
| N09 | Use | LLVM float/double constants, bitcast and fneg | Preserve signed zero and raw constant bits. |
| N10 | Adapt | LLVM strict or constrained floating operations | Validate the floating environment, subnormals and contraction rules across native transitions. |
| N11 | Adapt | LLVM fdiv and frem | Check exceptional floating inputs and provide any target math symbols. The Linux probe imported fmod. |
| N12 | Use | Ordered and unordered fcmp plus select | Choose the required NaN bias for cmpl and cmpg. |
| N13 | Use | LLVM sitofp, fpext and fptrunc | Use the correct precision and rounding environment. |
| N14 | Use | llvm.fptosi.sat | Cast to int before further narrowing. Test both widths and endpoint rounding. |
| N15 | Adapt | OpenJDK Float, Double and Math bytecode plus LLVM bit operations | Implement raw conversion primitives and verify NaN canonicalization, min/max and sign. |

### Objects and arrays

| IDs | Choice | Reuse candidate | Goldberry work |
|---|---|---|---|
| A01 | Adapt | LLVM target data layout and the C header | Define object headers, inherited offsets, traced slots, array layout and per-target alignment. |
| A02 | Use | LLVM pointer equality and conditional branches | Compare stable references. Emit null guards before invalid memory access. |
| A03 A04 | Own | WALA field resolution and LLVM loads/stores | Select declaring storage, first use, legal writes, widths, reference handling and ordering. |
| A05 | Adapt | gb_rt_v1_alloc | Add class initialization, instance metadata, allocation failure and publication to roots. |
| A06 A07 | Own | Hierarchy facts, constructor calls and runtime type tables | Preserve receiver identity during construction and share assignability across tests, casts and array stores. |
| A08 | Adapt | Checked LLVM multiply/add and zeroed C allocations | Reject negative dimensions before widening, store length and preserve the distinction between size and allocation errors. |
| A09 | Own | A08 for each requested dimension | Validate even inner dimensions following zero and root partial arrays. |
| A10 | Use | Unsigned icmp against a nonnegative length | Check null first, route failures and form element addresses only on success. |
| A11 | Use | LLVM typed element loads, stores and integer casts | Use the actual component type, boolean masks and proven alignment. |
| A12 | Adapt | gb_rt_v1_slot | Add covariance, null and bounds behavior and maintain traced references. |
| A13 | Adapt | llvm.memmove for compatible primitive regions | Supply overlap-safe fallback, shallow clone and checked reference copies with visible partial failure. |
| A14 | Own | WALA DefUse and optional pointer analysis | Prove escape, aliases, identity and lifetime before local placement. Use the managed heap when proof fails. |

### Calls and exceptions

| IDs | Choice | Reuse candidate | Goldberry work |
|---|---|---|---|
| D01 | Adapt | LLVM function types, target ABI and scalar status protocol | Define hidden receiver, heap, roots, void, return-slot and failure conventions. |
| D02 | Adapt | Current direct call path and WALA member lookup | Support the declaring class initialization rule and JDK body admission. |
| D03 D04 D05 | Own | WALA hierarchy and possible targets | Implement special, virtual and interface selection, access, override, default conflicts, guards and linkage errors. |
| D06 | Own | WALA bootstrap descriptors and typed indirect calls | Link the site and honor method-handle adaptations and changing targets. |
| D07 | Adapt | LLVM forward declarations and ordinary calls | Retain checks for unsupported cycles until frame growth and stack overflow are controlled. |
| D08 D09 D10 | Own | WALA exceptional edges and class-file handler ranges | Build precise implicit throws, identity, handler order, pending roots and propagation. A native unwinder cannot choose a Java catch. |
| D11 | Adapt | Original cleanup bytecode and Throwable library methods | Preserve the actual handlers, finally and suppressed failures on all exits. |
| D12 | Adapt | Existing success-only result protocol | Support all widths, void and live reference handoff, including abrupt completion. |
| D13 | Own | Runtime monitor operations | Acquire the right receiver or class lock and release on every exit. |

### Runtime operations in generated code

| IDs | Choice | Reuse candidate | Goldberry work |
|---|---|---|---|
| M01 | Adapt | C17 gb_entry, gb_frame and LLVM data layout | Define the generated managed entry, cross-check fields and reject layout or provider mismatches. |
| M02 M03 M04 | Own | WALA def-use and the non-moving collector's frame ABI | Compute liveness, retain object bases, publish before collection and perform handshakes at blocking calls and polls. |
| M05 M06 M08 | Own | LLVM atomic loads, stores and fences | Specify plain race safety, volatile ordering and final-field freezes, including C code and weak memory hardware. |
| M07 | Adapt | LLVM cmpxchg, atomicrmw and fence | Implement Java modes, witnesses, failure ordering, alignment and fallbacks. |
| M09 | Own | Runtime monitor ABI | Keep ownership, reentry, null and memory effects aligned with D13 and T03. |
| M10 | Adapt | LLVM calls and generated callback entries for known signatures | Implement ABI classification, handles, thread transitions, callback ownership and failure containment. |
| M11 M12 | Own | Typed segment access and LLVM attributes | Check scope, owner, offsets and liveness. Prove memory, unwind, alias and progress promises per call. |

### Loading, linking and initialization

| IDs | Choice | Reuse candidate | Goldberry work |
|---|---|---|---|
| L01 L02 | Own | JDK module descriptors and class metadata | Implement runtime defining loaders, constraints, module visibility and access. Build-time scope is insufficient. |
| L03 | Adapt | WALA hierarchy and precomputed relationships | Add array covariance, interfaces, primitive mirrors and a policy for classes loaded later. |
| L04 | Own | Constant pool descriptors | Store resolution results and errors with correct timing per defining class. |
| L05 L06 | Adapt | WALA resolveField and resolveMethod | Check JVM lookup order, descriptor and kind, signature polymorphism and the actual linkage error. |
| L07 L08 L09 L10 L11 | Own | JDK attributes and WALA declarations | Implement access, static preparation, first use, dependency order, locking, reentry, failure wrapping and subsequent erroneous use. |
| L12 | Own | Possible future LLVM ORC code service | An AOT image cannot execute arbitrary new classes by itself. Re-enter verification, WALA and lowering, publish code and maintain dispatch validity, or reject this capability explicitly. |
| L13 | Own | Runtime loader and mirror tables | Tie statics, symbols and caches to the right application and defining loader. Unloading is optional. |

### Heap and exception services

| IDs | Choice | Reuse candidate | Goldberry work |
|---|---|---|---|
| H01 | Adapt | Existing non-moving collector and rpmalloc | Add type maps, arrays and headers. Only the runtime allocates managed memory. |
| H02 | Own | Goldberry object metadata and A13 | Preserve identity hashes independently of equality. Copy fields and slots, never copy lock or collector state. |
| H03 | Adapt | gb_rt_v1_collect and explicit slot chains | Register static, native, exception and thread roots in addition to generated frames. |
| H04 H05 | Own | Existing marker and libuv synchronization | Implement mutator coordination and special reference processing. Testing rooted cycles does not cover either. |
| H06 | Adapt | JDK Cleaner and ReferenceQueue bodies | Wire reachability fences, phantom processing and exactly-once delivery to the collector. |
| H08 H09 H10 | Own | JDK Throwable bodies, method locations, native unwind information | Supply low-memory errors, live logical Java frames, stack limits, caller identity and uncaught delivery. |

### Dynamic linkage and metadata

| IDs | Choice | Reuse candidate | Goldberry work |
|---|---|---|---|
| Y01 | Own | Per-type metadata from L03 | Build canonical Class objects tied to the declaring loader, including arrays and primitive types. |
| Y02 | Adapt | JDK String code and class-file modified UTF-8 decoding | Bootstrap literal construction, layout, interning and lifetime. Do not depend on host String addresses. |
| Y03 Y04 Y05 Y06 Y07 | Own | JDK descriptors and compatible handle utilities | Own method type identity, caller privileges, adapters, per-constant versus per-site caches, failure, concurrent linkage and retargeting. |
| Y08 | Adapt | JDK factory semantics and WALA bootstrap data | Begin with concatenation recipes and captured lambdas. Replace VM-only generation where necessary. Check records and switches independently. |
| Y09 | Adapt | JDK class-file attributes | Retain required metadata in the target image and expose it with correct runtime visibility. |
| Y10 Y11 | Own | Reflection declarations, typed adapters and M07 | Check access, dispatch, conversions, wrapping and VarHandle coordinates and modes. |
| Y12 | Adapt | JDK ServiceLoader bodies, module provides/uses and Goldberry's woven catalogues | Supply target resources, service roots, loader order, lazy instantiation and error paths. |

### Threads and lifecycle

| IDs | Choice | Reuse candidate | Goldberry work |
|---|---|---|---|
| T01 | Adapt | Existing libuv worker and per-thread rpmalloc attachment | Add Java Thread identity, registration, concurrent lifecycle and foreign attachment. |
| T02 | Adapt | libuv thread creation, join and synchronization | Establish Java publication, termination visibility and root ownership. |
| T03 T04 T05 | Own | libuv mutexes, conditions, timers and async notifications | Implement monitor recursion, wait sets, interrupt flags, park permits, reacquisition, races and Java errors. |
| T06 | Adapt | JDK ThreadLocal and scoped-value code | Keep per-logical-thread state in Goldberry and restore bindings on exceptional exit. |
| T07 T08 | Own | Platform threads initially, LLVM coroutine primitives only if useful | Provide logical virtual-thread semantics and prove the entire memory model. Native TLS or an event loop alone cannot do this. |
| T09 | Adapt | JDK method descriptors and existing C launcher | Select a Java 25 main, create the receiver and arguments, initialize classes and map process failures. |
| T10 | Adapt | libuv loop cleanup and current worker shutdown | Account for hooks, non-daemon threads, cancellation, handles and final releases. |

### Java SE and platform integration

| IDs | Choice | Reuse candidate | Goldberry work |
|---|---|---|---|
| P01 P02 | Own | Target module image and the native declaration report | Bootstrap core classes and define the exact ABI and side effects of every required VM service. No dependency on libjvm. |
| P03 | Adapt | Original JDK 25 class bodies | Select reachable bodies and their initializers. Check intrinsics, native leaves, resources and target behavior before enabling each group. |
| P04 | Own | Typed runtime services, LLVM atomics and platform memory utilities | Define supported low-level operations explicitly. JDK-internal offsets and VM object formats are not portable contracts. |
| P05 | Adapt | JDK arena, layout and segment bodies | Implement ownership, scopes, closing, mapping, lifetime and supported memory access modes. |
| P06 | Adapt | Generated call signatures and the platform's dynamic loader | Cache typed addresses for the lifetime of the library. Validate descriptors and contain callback failures. |
| P07 P08 P09 | Adapt | libuv clock, processes, files, sockets, DNS and timers, zlib for compression | Match Java streams, paths, charset, cancellation and provider semantics. File locks, mappings, HTTP and TLS need separate coverage. |
| P10 | Adapt | Established Java SE providers and supported target providers | Qualify provider loading, resources, platform trust and randomness. Track native dependencies separately. |
| P13 | Adapt | JDK logging, preferences and management APIs | Supply host persistence, metric sources, thread accounting and the supported management features. |
| P14 | Own | Class-file transforms and runtime metadata | Define instrumentation capabilities and support replacement or report unsupported operations. |
| P15 P16 P17 | Adapt | JDK tool, scripting, JDBC and XML APIs, Java implementations and selected providers | Resolve actual compiler, engine, driver, XML factories and resource requirements. Include providers in the target graph. |
