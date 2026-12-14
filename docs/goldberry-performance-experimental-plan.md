# Goldberry Performance Experimental Plan

**Status:** Proposed experiments; source review and screenshot analysis completed; no optimization benchmarks or implementation completed by this document.  
**Prepared:** 13 December 2026.  
**Scope:** AOT compilation of KDL/CSS, reusable UI plans, adaptive specialization, JVM and Native Image JIT options, FFM boundaries, native-library execution/builds, and rendering investigations.
**Source baseline inspected:** Goldberry commit `0d880dbd0ea9895d105a01d807cb96a3fbe2c079`. The screenshot's exact binary revision and execution environment are unknown.  
**Native/FFM extension baseline:** Goldberry commit `1b645898d92177f93eabfa8d326aa132e4512c25`, inspected separately on 13 December 2026.
**Suggested repository destination if adopted:** `docs/performance-experimental-plan.md`. This document does not imply that the repository has been changed.

**Reading map:** [decision](#0-executive-decision) · [screenshot analysis](#3-supplied-showcase-evidence) · [compiler design](#4-compiler-architecture) · [runtime backends](#6-runtime-compilation-backends) · [measurement protocol](#8-measurement-and-reproducibility-protocol) · [experiments](#10-experiment-register) · [acceptance gates](#12-acceptance-gates-and-stop-rules) · [milestones](#14-execution-milestones-and-backlog) · [result template](#15-experiment-record-and-result-publication).

**Native workstream:** [baseline and priorities](#17-native-and-ffm-performance-workstream) · [FFM](#18-ffm-boundary-design) · [data movement and batching](#19-reduce-data-movement-and-repeated-native-operations) · [native execution and builds](#20-native-execution-builds-and-presentation) · [native experiments](#22-native-experiment-register).

## 0. Executive decision

Build one compiler representation that can support both ahead-of-time compilation and runtime execution. Use AOT for bundled resources. Preserve a lightweight execution path for runtime-loaded resources. Add machine-code JIT execution only for operations whose measured reuse repays compilation, guards, and footprint.

The first investigation should explain the supplied showcase profile. Its mean paint duration is 9.60 ms; the reported raster stage is 4.69 ms; the unlisted portion of paint is approximately 2.59 ms; style is 1.45 ms; layout is 0.86 ms; and build is 0.01 ms. Raster work and completion may account for more of the total than the raster row alone shows. The style row includes box construction, while a container-triggered second style pass can be charged to layout. The screenshot is useful evidence for prioritization, but is not a controlled benchmark.

Recommended sequence:

1. Verify timer boundaries and collect reproducible, aligned frame data.
2. Explain raster completion, damage effectiveness, presentation, and the unlisted paint time.
3. Compare current resource loading with simple caching of immutable parsed resources.
4. Prototype AOT resource preparation and Native Image heap embedding.
5. Introduce typed declarations and reusable construction/style plans where measurements justify them.
6. Add a JVM selector bytecode compiler as the smallest real JIT experiment.
7. Extend specialization to whole style plans and repeated dynamic KDL templates only after positive evidence.
8. Prototype Crema/Ristretto as an optional native backend.
9. Evaluate Truffle or a custom native emitter only if the smaller approaches leave a consequential bottleneck.

Success may mean shipping AOT and improved plans while deciding that a general JIT is unnecessary for ordinary applications. The default product should retain fast startup, predictable memory use, correct dynamic styling, and its normal native build.

The native extension in Sections 17–23 adds a parallel workstream before investing in a general UI JIT: count boundary traffic and copies, preserve existing fast bindings, test prepared glyph data and Yoga result/callback paths, then investigate worker scheduling, native build optimization, and GPU acquisition/transfer. These experiments can improve a different portion of the frame than KDL/CSS preparation.

### Evidence labels used throughout

| Label | Meaning |
| --- | --- |
| **Observed** | Read from the user's screenshot; environment and reproducibility are incomplete. |
| **Verified source behavior** | Established by the inspected source revision or linked primary documentation. |
| **Proposed** | Architecture, API, task, format, measurement, or policy to be implemented or evaluated. |
| **Hypothetical** | Arithmetic assuming a specified improvement; not a forecast or a measurement. |
| **Unverified** | Requires a compatibility probe, measurement, or further source verification. |

All proposed class names, task names, file extensions, configuration keys, and experiment IDs in this document are design examples unless explicitly identified as existing.

## 1. Questions the experiments must answer

### 1.1 Loading and startup

- How much launch time is spent reading, parsing, validating, and preparing KDL/CSS?
- Which resources are loaded before the first usable, successfully presented frame?
- Does simple runtime caching remove most repeated work?
- Does moving preparation to the application build improve cold startup beyond caching?
- Which representation gives the best startup, binary size, resident memory, and build-time tradeoff?

### 1.2 Repeated UI construction

- Does the application repeatedly inflate KDL templates, or construct its frequently rebuilt widgets directly in Java?
- How much inflation time is factory lookup, property interpretation, validation, wiring, and actual allocation?
- Can a reusable unbound construction plan or generated factory remove meaningful work?
- Are the same plans used often enough to justify runtime compilation?

### 1.3 Styles and frame consistency

- How much of STYLE is cascade matching, value conversion, identity maintenance, motion, and box creation?
- How often do computed-style caches miss, and why?
- Do similar elements repeat the same expensive work despite existing per-element caches?
- Can typed declarations and prepared candidate/cascade plans solve the issue before machine-code generation?
- Does a JIT improve actual interactions and tail latency after including its own CPU and memory costs?

### 1.4 Rendering and presentation

- How much PAINT time is raster submission, actual drawing, worker completion, buffer/context setup, hit-test capture, and other work?
- Are damage, culling, and cached layers effective in the measured scene?
- Does presentation dominate frame intervals even when PAINT improves?
- Which optimization changes the user-visible result on a paced, presenting window?

## 2. Current implementation baseline

The following describes the inspected revision, not a promise about every Goldberry release.

| Area | Verified behavior | Consequence for this plan |
| --- | --- | --- |
| KDL loading | `KdlParser.resource` reads UTF-8 and parses a document. [S01] | Parsing can move to a build step. |
| KDL representation | `KdlNode` holds node data and copied collections. [S03] | Suitable starting point for a reusable description. |
| KDL inflation | `KdlInflater` resolves factories, recursively builds children, and tracks unread properties. [S02] | A pre-parsed tree still pays inflation costs. |
| Widget registration | The existing weaver generates catalogues and model binding machinery. [S13] | Reuse the build lifecycle and metadata; it is not yet a per-document UI compiler. |
| Bound factories | `Inflatable.Catalog` registers factories that capture a particular `Wiring`. [S11] | Shared compiled templates must use unbound factories or have an explicitly limited lifetime. |
| CSS loading | `Stylesheet.resource` parses rules, resolves imports, and anchors relative resources. [S04] | Compilation must preserve import order, provenance, and resource identities. |
| Built-in sheets | `Controls.baseStylesheet` and `Theme.load` parse on demand. [S09][S10] | Compare simple immutable caching before developing a binary format. |
| Selector preparation | `StyleResolver` already has type buckets and dependency indexes. [S05] | Do not present existing indexes as a new optimization. |
| Style caching | `Element` caches computed styles and custom properties; inherited-style identity is preserved. [S08] | Target measured misses and reuse across equivalent elements. |
| Declaration representation | Values remain token lists until cascade/variable handling and typed style conversion. [S06][S07] | Typed constant declarations are a concrete next experiment. |

### 2.1 KDL's language boundary

KDL describes structure and names Java-provided bindings, actions, icons, and other registered objects. General expressions, loops, and conditionals remain Java responsibilities. A KDL compiler should compile structure and wiring operations without introducing a new scripting language as a prerequisite. Dynamic regions can remain runtime slots. [S14]

### 2.2 The three UI trees

Goldberry distinguishes immutable widget descriptions, persistent elements holding state/subscriptions, and render objects owning layout/render state. [S15]

The default build-time target is an immutable template or construction program. A pure, unbound widget subtree may also be eligible when its complete reachable graph is proven portable. An immutable record that references a live observable, bound action, controller, or native-backed icon is not automatically eligible.

### 2.3 Existing work on a style-cache miss

The current cascade obtains candidates, checks conditions and selectors, constructs declaration matches, sorts by precedence, creates ordered winners, and substitutes custom properties. Typed style conversion follows. This is the baseline against which a compiled matcher or style plan must compete. [S05][S07]

Do not compare a JIT only with an artificially reparsed stylesheet or a cache-disabled renderer.

## 3. Supplied showcase evidence

### 3.1 Screenshot transcription

**Observed:** a cropped showcase HUD showing GPU backend text “Vulkan,” 92 FPS, display refresh 100 Hz, and late 0. The footer identifies minimum / mean / maximum values over the last 60 frames.

| HUD row | Minimum, ms | Mean, ms | Maximum, ms |
| --- | ---: | ---: | ---: |
| Paint | 6.80 | 9.60 | 12.20 |
| Build | 0.01 | 0.01 | 0.01 |
| Style | 1.33 | 1.45 | 1.88 |
| Layout | 0.57 | 0.86 | 1.10 |
| Raster | 3.16 | 4.69 | 6.59 |

[Original supplied screenshot][S43].

The CPU, GPU model, OS, window size, scale factor, selected screen, activity, Java/native execution mode, compiler options, worker count, exact revision, and warmup state were not established by the screenshot. These fields must be collected before treating it as a benchmark baseline.

### 3.2 Timer semantics

**PAINT is inclusive elapsed time.** In the inspected `Window` implementation it begins before acquiring the paint buffer and ends after `frame.end()`. It includes the named pipeline stages, setup, other painter work, and completion waiting. Presentation follows that measurement. It is not a sum of CPU time across threads. [S16]

**STYLE includes the cascade and building boxes.** It is not a pure CSS parser or selector timer. [S17][S18]

**LAYOUT can include another style pass.** `FrameSequence.layOut` records the first style endpoint, then performs layout and container settlement. If settlement requires another render/layout pass, both operations occur before the layout endpoint. Therefore, some CSS and box-building work can be reported under LAYOUT. [S17]

**RASTER is not necessarily the entire wall time associated with raster completion.** Waiting in `frame.end()` is included in PAINT and outside the four named sub-stage timers. [S16]

**The Vulkan label is not a complete rendering profile.** It does not establish that all UI drawing occurs on the GPU. Verify CPU drawing, upload/compositing, GPU work, and presentation separately when interpreting this run. [S15][S25]

**FPS uses intervals between painter-completion timestamps.** It includes work and idle time between those completions, including presentation and event-loop/platform activity. A ring with 60 frames has up to 59 completion intervals. A displayed 92 FPS corresponds approximately to 10.87 ms between those timestamps; it does not contradict a 9.60 ms PAINT mean and does not prove a saturated ceiling. [S19]

**LATE is not a count of PAINT values exceeding 10 ms.** It includes the pacer's count of whole extra refresh intervals after a requested frame was due, plus refused frames recorded by the window. A small overrun can leave this counter at zero. It is not proof that every display deadline or physical scanout was satisfied. [S16][S20]

**HUD colors use allocated subbudgets.** At 100 Hz without a slower cap, the targets are PAINT 5.00 ms, BUILD 0.625 ms, STYLE 1.25 ms, LAYOUT 1.25 ms, and RASTER 2.50 ms. The colors compare means against these shares rather than giving every row a 10 ms target. [S21]

### 3.3 Mean-time allocation

Using the rounded displayed means:

| Portion | Mean, ms | Approximate share of PAINT |
| --- | ---: | ---: |
| Build | 0.01 | 0.1% |
| Style | 1.45 | 15.1% |
| Layout | 0.86 | 9.0% |
| Raster | 4.69 | 48.9% |
| Unattributed PAINT | 2.59 | 27.0% |
| Total PAINT | 9.60 | 100% |

The residual is:

```text
9.60 - (0.01 + 1.45 + 0.86 + 4.69) = 2.59 ms
```

It may include meaningful worker waiting, buffer/context work, hit-test capture, and other tasks. Do not label it all removable overhead. Do not add PAINT to the four sub-stages. Do not sum independent maxima or subtract one stage's maximum from PAINT's maximum: those extrema may belong to different frames.

### 3.4 Conditional savings, not forecasts

Assuming only the displayed STYLE bucket changes and all other durations remain unchanged:

```text
new_paint = 9.60 - 1.45 + 1.45 / style_speedup
```

| Hypothetical change | New STYLE mean, ms | New PAINT mean, ms | Saved, ms | PAINT reduction |
| --- | ---: | ---: | ---: | ---: |
| Baseline observation | 1.450 | 9.600 | 0 | 0% |
| Entire STYLE bucket 2× faster | 0.725 | 8.875 | 0.725 | 7.55% |
| Entire STYLE bucket 3× faster | 0.483 | 8.633 | 0.967 | 10.07% |
| Entire STYLE bucket 5× faster | 0.290 | 8.440 | 1.160 | 12.08% |
| Entire STYLE bucket eliminated | 0 | 8.150 | 1.450 | 15.10% |
| Entire STYLE and BUILD buckets eliminated | 0 | 8.140 | 1.460 | 15.21% |

These are bookkeeping scenarios. They are not measured improvements, and the elimination rows are not implementation targets. The 15.1% figure is a bound for that bucket under those assumptions, not a universal ceiling for every possible CSS optimization: the current layout bucket may contain a second style pass, and downstream effects may change other timings.

If CSS evaluation were half of STYLE and that part became 2× faster, the saving would be 0.3625 ms, about 3.8% of PAINT. The actual fraction is unknown.

As another scale comparison, a 25% reduction in the reported RASTER bucket would save 1.1725 ms if everything else stayed constant. This is close to the whole-STYLE 5× scenario and motivates investigating rendering before investing in a general JIT. Neither reduction has been demonstrated.

### 3.5 Refresh budgets

| Refresh rate | Interval |
| --- | ---: |
| 100 Hz | 10.000 ms |
| 120 Hz | 8.333 ms |
| 144 Hz | 6.944 ms |

At 100 Hz the observed mean PAINT leaves only 0.40 ms within one interval, before presentation and other external work. A sub-millisecond saving could therefore improve consistency. Do not translate the scenario table directly into FPS or assume the same costs at another refresh rate; pacing and presentation change the workload.

## 4. Compiler architecture

### 4.1 Separate representation, packaging, and execution

- **Representation:** what the compiled UI describes.
- **Packaging:** how that description is distributed.
- **Execution:** how it creates a view or computes a style against current runtime inputs.

“Binary” and “tree” are compatible choices. A tree or compact instruction plan can be stored as a binary resource, generated class constants, or Native Image heap data.

Proposed intermediate representation:

| Component | Contains |
| --- | --- |
| View plan | Node/template structure, typed literal properties, factory references or stable factory IDs, child relationships |
| Binding plan | Schema identities, binding/action slots, conversion requirements; no captured model values |
| Style program | Selector operations, typed constant declarations, unresolved value expressions, cascade metadata |
| Dependency data | Which states, classes, relationships, inherited values, environment inputs, and resources affect a result |
| Source map | Source name, line/column ranges, import provenance, generated operation identifiers |
| Compatibility header | Compiler/IR version, schema/catalogue digest, resource content digests, relevant semantic options |

```mermaid
flowchart TD
    K["KDL resources"] --> C["Shared UI compiler"]
    S["CSS resources"] --> C
    M["Widget and binding metadata"] --> C
    C --> I["Typed UI representation"]
    I --> A["AOT classes or image heap"]
    I --> B["Portable resource and baseline executor"]
    I --> J["Optional runtime code generator"]
    A --> R["Runtime view and style execution"]
    B --> R
    J --> R
```

The same semantics and compiler lowering should feed all backends. Avoid maintaining unrelated AOT and JIT interpreters that gradually disagree.

### 4.2 Packaging alternatives

| Backend | Removes | Still pays | Main evaluation questions |
| --- | --- | --- | --- |
| Binary resources | Source tokenization/parsing during loading | Binary decoding or plan interpretation, live view creation | Decode time, compactness, portability, format maintenance |
| Generated Java classes | Some or all generic interpretation for supported operations | Constructors, live wiring, dynamic style inputs | Code size, compilation time, inlining, access/module rules |
| Image-heap data | Recreating the retained template at native startup | Runtime instance/resource creation | Retained graph size, initialization safety, page/loading cost |
| Hybrid | Different costs in structure and styles | Backend-specific residual work | Whether the combination beats a simpler representation |

Binary encoding by itself does not guarantee a smaller artifact or faster execution. Java object serialization should not be the default format. If a custom format is introduced, version it, use explicit compatibility checks, and define stable identifiers and deterministic ordering.

A compact binary format is a later option, not a prerequisite for the first Native Image prototype.

### 4.3 Native Image boundary

Native Image can execute initialization during its build and retain reachable Java objects in its image heap. Its official guide demonstrates retaining parsed records and potentially excluding parser implementation code when no runtime path needs it. [S26][S27]

Eligible default data:

- Immutable node/template descriptions.
- Literal values and symbolic units.
- Selector and value-expression representations.
- Static indexes and dependency tables.
- Resource identifiers and source maps.

Runtime-owned data:

- Model instances and mutable application state.
- Bound actions, subscriptions, listeners, focus, caret, selection, and scrolling state.
- Element/render trees that own live resources.
- Native allocations, library addresses, arenas, handles to live resources, and native callback registrations.
- Window state, current display scale, available fonts, runtime locale/theme decisions, and scheduling state.

This is a default separation, not a claim that every Java object of a given type is always unsafe. Existing supported constant downcall machinery has its own carefully configured initialization policy. Preserve that policy while keeping actual native resource ownership at runtime. [S36][S41]

Use narrow dedicated holders and compatible data classes. Do not apply build-time initialization to all Goldberry packages. Native Image initialization constraints and graph reachability must be checked explicitly. [S28]

Parser and source-resource removal are conditional. A reachable hot-reload path, external-text loader, generic fallback, or source-viewing feature can retain them. Inspect build reports rather than assuming they disappear.

### 4.4 KDL schema and factory contract

A pre-parsed `KdlNode` retains the existing inflater semantics, but still incurs factory lookup, property access, unread-property validation, wiring, and construction.

Direct factory generation requires a declared compiler contract:

- Node name and factory identity.
- Accepted properties, types, defaults, and required values.
- Positional-argument and child constraints.
- Parent access to child properties where supported.
- Binding/action requirements and conversions.
- Whether the widget supports compilation and which fallback remains.
- Source locations and equivalent diagnostics.

Preserve diagnostic meaning and source locations. AOT validation intentionally changes when some errors are found: an invalid bundled view may fail the build even if the runtime previously never opened it. Document that earlier rejection as an accepted behavior change, rather than requiring identical error timing.

Reuse this metadata for the planned IDE schema/completion support. Do not create a second independent widget definition for the compiler.

Custom factories are arbitrary Java code. Their behavior cannot generally be inferred by parsing a KDL document, and invoking them during image generation may capture resources or application state. Start with supported built-ins or explicit compiler participants; use generic inflation for the rest.

### 4.5 Reusable plan lifetime

Proposed contract:

```java
// Proposed internal API, not an existing Goldberry interface.
interface CompiledView {
    Widget instantiate(Wiring runtimeWiring);
}
```

The compiled plan holds unbound factories and schema data. Every instance receives current models, actions, icons, and named objects through its runtime wiring. A plan scoped to one inflater can retain bound factories only if that narrower lifetime is deliberate.

Require registry identity/version guards when pre-resolving names because the current inflater supports registration and replacement. [S02][S11]

## 5. CSS compilation semantics

### 5.1 Compile stable work

Candidates for early preparation:

- Syntax, selector structure, static specificity components, and source order.
- Bundled imports with their original ordering and resource bases.
- Literal colors, numbers, keywords, and parsed length expressions.
- Rule indexes and selector-dependency information.
- Safe constant expression folding.
- Reusable declaration application operations.

Keep context-dependent work explicit:

- Current selector matches and highest specificity among selectors that match.
- Custom-property token substitution, fallback, and invalid-value behavior.
- Inheritance and `currentColor`.
- Parent and own font contexts; root-relative units; face-dependent units.
- Logical properties and direction.
- Current classes, IDs, pseudo-states, siblings, ancestors, and `:has()`.
- Media/container conditions and relative units.
- Runtime resource availability.
- Transition/keyframe progress and animation state.

Custom properties can expand to multiple tokens and be used in different property grammars. Do not convert every custom property into one assumed typed value. A logical `px` literal must not capture the build machine's physical scale. [S06][S07]

### 5.2 Preserve existing Goldberry semantics

The generic implementation remains the semantic reference.

The compiler must preserve:

1. Goldberry's actual cascade order, including layers, scopes, important declarations, and source order.
2. The most specific selector that currently matches a selector list.
3. Ordered shorthand and longhand application.
4. `revert` and `revert-layer` behavior.
5. Font/direction/color resolution order used by `ComputedStyle`.
6. Popup own-tree versus opener traversal.
7. Existing invalidation dependencies and animation behavior.

A rule whose effective specificity depends on which selector matched cannot simply be assigned one unconditional rank. Pre-ranking is valid only where the relevant rank components are known or represented correctly at runtime. [S05][S07][S12]

### 5.3 Separate reusable style data from runtime context

Proposed split:

- **Compiled style data:** immutable rules, indexes, typed constants, expression plans, and dependency descriptions.
- **Runtime style context:** current environment, per-element cached results, warning deduplication, animation state, and other instance-specific data.

Sharing immutable plans does not justify sharing a window's mutable caches or resource owners.

### 5.4 Distinguish two forms of specialization

**Selector-specific compilation** specializes the selector logic. It continues reading the current element, current parent chain, and current pseudo-state. A hover change requires style reevaluation, not new machine code.

**Context-specific compilation** also assumes facts about a recurring element/tree/scope configuration. It may remove checks, but those assumptions require guards or invalidation.

Start with the former. Add the latter only after the dependency model is explicit and measurements justify the additional complexity.

## 6. Runtime compilation backends

| Backend | Capability | Plan status |
| --- | --- | --- |
| JVM bytecode generation | Class-File API emits classes; JVM loading and JIT provide execution | First real code-generation prototype |
| Ordinary Native Image | AOT implementation plus prepared/interpreted runtime data | Required compatibility baseline |
| Crema + Ristretto | Experimental runtime Java class loading and JIT for loaded bytecode | Optional native experiment |
| Truffle optimizing runtime | Guest programs can be specialized/compiled while the Java host is AOT | Separate alternative |
| Custom native emitter through FFM | ABI-compatible generated functions can be called | Deferred feasibility track |

### 6.1 JVM

Pipeline: typed IR → generated class bytes → class definition → JVM profiling and machine-code compilation.

The Class-File API generates bytecode; it is not itself a machine-code JIT. Hidden classes may be appropriate for temporary helpers, but unloading depends on releasing references. Evaluate code cache, metaspace, generated-class lifetime, and sustained hot reload. [S29][S30]

Prefer a small explicit execution API. Keep source positions in diagnostics. Start with ordinary supported access rather than relying on incidental reflective access.

### 6.2 Native Image with Crema/Ristretto

Verified primary documentation distinguishes two options:

```text
-H:+RuntimeClassLoading
-H:+GraalJITCompileAtRuntime
```

Crema supplies experimental runtime loading. Ristretto supplies the runtime compiler for loaded bytecode. They were introduced in the innovation release line; a normal native executable does not automatically include either. [S31][S32][S33]

A supported experimental build may require unlocking experimental VM options. Check the exact selected distribution's available options before constructing the build configuration.

Requirements:

- Pin exact GraalVM distribution/version and every tested OS/CPU.
- Demonstrate runtime bytecode generation, definition, invocation, and actual machine-code compilation separately.
- Do not assume JVM hidden-class support transfers unchanged; test the documented loading APIs.
- Preserve a narrow API called by generated classes. Native Image may otherwise remove its methods or fields.
- Respect documented class-loading limitations, including lack of parallel class loading.
- Measure compiler/runtime footprint, startup, warmup, compilation work, and fallback behavior.
- Keep a working native configuration without this feature.
- Do not infer Ristretto platform coverage from ordinary Native Image or FFM support.

Hot replacement must use a new generated class name or an appropriate new defining loader; it must not assume that one loader can define the same binary name twice. Verify reclamation in the selected native configuration rather than assuming JVM-equivalent class unloading. [S30][S31][S32]

Testing Truffle and Ristretto together, if ever needed, is a separate compatibility experiment. Neither individual feature establishes that every combination works.

### 6.3 Truffle

Truffle distinguishes host compilation of the Java interpreter from guest compilation of runtime ASTs or bytecodes. In a native deployment, the host may be AOT while the guest programs are compiled at runtime. [S34]

It is technically applicable to selector or view-plan execution. Evaluate a genuinely optimizing runtime, not an interpreter-only fallback. Record dependency versions, deployment requirements, interoperation cost, warmup, and memory. [S35]

Do not expand KDL into a general scripting language merely to create a workload for Truffle.

### 6.4 Custom native emitter

FFM handles foreign interaction, not register allocation, Java object semantics, or a general code-installation runtime. An emitter would need executable-memory handling, CPU/ABI implementations, code lifetime, diagnostics, and safe boundaries around Java objects and GC. Native Image foreign-call descriptors/stubs also need appropriate build-time support. [S36]

If pursued, start with a small primitive-data kernel. Do not assume a generated native predicate can safely traverse arbitrary Java object addresses. This track remains deferred until simpler backends demonstrate an unmet need.

### 6.5 Prior art

WebKit has an actual CSS selector machine-code JIT, with an implementation gated by platform/build configuration. Its design supports compiling selector logic while reading live element state. Its historical performance numbers are not Goldberry forecasts. [S37][S38]

Qt separates QML structure compilation from executable bindings/functions and supports compiled-unit validation/fallback. This supports a shared representation with several execution backends, while Goldberry's own language boundary remains unchanged. [S39][S40]

## 7. Adaptive policy and invalidation

### 7.1 Tiered execution

1. Execute the baseline prepared plan immediately.
2. Sample cost, reuse, and cache behavior with low overhead.
3. Specialize stable choices in data where useful.
4. Schedule runtime generation/compilation only for plans with a positive expected payoff; verify when the chosen runtime actually produces machine code.
5. Install a result after checking that the source/schema/environment assumptions still hold.
6. Fall back when a supported assumption fails.

```mermaid
flowchart TD
    P["Prepared plan"] --> B["Baseline execution"]
    B --> H{"Enough expected benefit?"}
    H -->|No| B
    H -->|Yes| C["Compile immutable snapshot"]
    C --> V{"Versions still match?"}
    V -->|No| B
    V -->|Yes| I["Install compiled implementation"]
    I --> E["Execute with required guards"]
    E -->|Invalid assumption| B
    E -->|Valid| E
```

Compile away from the UI thread. A background compiler still competes for CPU and memory, so use explicit budgets and evaluate contention. Reject stale results after edits or schema changes. Bound generated code, variants, queued work, and retained plans.

Goldberry decides when to generate and load a specialized class. JVM or Ristretto compilation policy determines when its methods reach an optimized machine-code tier. Measure these events separately; defining a class is not evidence that its methods have already been JIT-compiled.

### 7.2 Dependency behavior

| Change | Default treatment |
| --- | --- |
| Ordinary model value | Read fresh value through existing binding machinery |
| Hover/focus/checked/disabled | Reevaluate affected styles; compiled predicates read current state |
| Template source or imported source | Replace affected plan and source map |
| Factory registry/schema | Rebind, invalidate, or use guarded fallback |
| Stylesheet/scope structure | Replace affected style program |
| Theme or custom-property value | Reevaluate dependent expressions; invalidate code only if a value was folded |
| Type/ID/classes | Re-select candidate plan or invalidate specialized assumptions |
| Parent/sibling/ancestor relationships | Read current structure or guard the relevant structural assumptions |
| `:has()` dependencies | Preserve affected ancestor/sibling invalidation |
| Font face/metrics and scale | Reevaluate dependent values |
| Viewport/container | Reevaluate relevant conditions/units; account for settlement passes |
| Animation time | Keep time-dependent values in the runtime animation path |

A single global theme version cannot describe every local inherited/custom-property environment. Start with coarse correct guards; narrow them only when their cost is measured.

### 7.3 Break-even calculation

```text
expected_future_uses ×
    (baseline_time - specialized_time_including_guards)
>
    generation_time + loading_time + machine_compilation_time
    + expected_invalidation_and_recompilation_cost
```

If the measured per-use saving is nonpositive, no reuse count makes the JIT worthwhile.

Use a consistent cost basis. Compare compiler CPU work with saved execution CPU work. Evaluate user-visible delay on the actual frame/session critical path; background compilation duration is not automatically UI blocking time. The formula is a screening model, and complete-session measurements remain the decision evidence.

Illustrative arithmetic only: 10 ms of compilation and 1 microsecond saved per use require 10,000 uses to recover compilation cost. The actual Goldberry figures must be measured.

Use runtime observations to decide whether a plan is hot enough; do not prescribe one universal invocation threshold. Prefer specialization on stable structure over rapidly changing values to avoid repeated compilation.


## 8. Measurement and reproducibility protocol

### 8.1 Required environment manifest

Record this once per run configuration:

| Field | Required detail |
| --- | --- |
| Source | Commit, dirty-tree status, compiler/schema revision |
| Execution | JVM or native; exact vendor/version; all relevant flags |
| Compilation | Native Image optimization mode, PGO profile identity, build options |
| Host | OS/kernel, CPU, available cores, RAM |
| Graphics | GPU, driver, rendering/presentation backend, monitor/refresh |
| Surface | Logical size, physical pixel size, scale factor |
| Painting | Worker count, partial repaint/retention state, compositing mode |
| Resources | Fonts, images, CSS/KDL digests, data size, random seed |
| Interaction | Scene and deterministic input/replay identity |
| Machine state | Power mode, thermal observations, background load |
| Compiler policy | Enabled backend, thresholds, budgets, cache limits |
| Diagnostics | HUD, trace, counters, sampling profiler configuration |

Do not compare an old baseline compiler against a newer experimental compiler and attribute the entire difference to JIT. Build both the baseline and experimental variant with the same selected toolchain where possible.

### 8.2 Existing diagnostics

For a short attribution run, the current showcase supports:

```text
-Dgoldberry.trace.frames=all
-Dgoldberry.log.level=TRACE
```

Place system properties according to the launcher being used. On a JVM they precede the Java entry point or `-jar`. A native executable receives its supported system-property options directly.

The stage trace exposes counts and style sub-stages; the window trace exposes buffer, begin/draw/end, and present. Use these to identify the work before adding new instrumentation. [S24]

Capture diagnostic traces separately from primary performance runs. Printing one or more lines per frame changes the workload. Compare HUD-on with HUD-off and telemetry-enabled with telemetry-disabled to quantify observation cost.

### 8.3 Instrumentation extension proposal

Associate all measurements with one frame ID and explicit nesting relationships.

| Measurement | Reason |
| --- | --- |
| Process start, main/runtime entry, first visible frame, first usable frame | Separate startup stages and user-visible readiness |
| Resource read/parse/validate/prepare | Quantify AOT's actual target |
| Binding/schema resolution and inflation | Distinguish KDL work from generic widget rebuilds |
| Style pass 1, layout pass 1 | Preserve original stage accounting |
| Container settlement, style pass 2, layout pass 2 | Expose work currently grouped into LAYOUT |
| Style cache hits/misses, resolved/invalidated elements | Distinguish excessive work from expensive work |
| Cascade/matching/value conversion, identity, motion, boxes | Attribute STYLE |
| Buffer acquire/allocate, frame/context begin | Explain PAINT setup |
| Hit-test capture and region updates | Explain painter work outside the four rows |
| Draw/submission, frame end/completion wait | Explain raster critical path |
| Upload, acquire, submit, GPU layers, present duration | Separate presentation from PAINT |
| Frame interval and input-to-present measurement where available | Connect stage changes to the user-visible result |
| Compiler queue, generation/loading/compilation/publication | Account for optimization cost |
| Guards, fallbacks, invalidations, variant/cache counts | Account for stability and reuse |

Use coarse phase clocks and low-overhead counters. Sample fine-grained operations instead of taking a timestamp for every selector/property in realistic runs.

Wall time, thread CPU time, aggregate worker CPU time, and GPU timestamps are different quantities. Record their clock domain and semantics. Never add overlapping CPU/worker/GPU durations to claim a frame's elapsed latency.

### 8.4 Instrumentation correctness checks

- Confirm that component intervals are correctly nested in PAINT and that the residual is explicitly retained.
- Correlate all stage values by frame ID.
- Verify which timers and counters include the second container-settlement pass.
- Verify text-cache counts across passes. At the inspected source, `WidgetRenderer.render` reports text deltas each pass while `FrameTrace.text` assigns its values rather than accumulating them. Add per-pass counters or deliberate accumulation so a two-pass frame is not silently summarized as only the last pass. Recheck this behavior before changing a later revision. [S22][S23]
- Exercise a frame with no rebuild, a frame with a rebuild, a full restyle, a small-damage paint, and a container-induced second pass.
- Measure instrumentation overhead with the same workload.
- If the counter audit fails, fix measurement before drawing performance conclusions.

### 8.5 Sampling plan

The following sample sizes are proposed starting points, not universal statistical guarantees.

**Startup screening:** use several fresh-process runs to find gross regressions. For a candidate worth evaluating, start with approximately 30 launches per configuration. Separate fresh-process/warm-filesystem launches from controlled cold-filesystem tests. A first run is not proof of a cold OS cache.

**Interactive screening:** use short repeated, deterministic runs. For candidates surviving screening, start with at least five runs of roughly 60 seconds per important condition. Extend only to resolve material uncertainty or rare stalls.

**Warmup:** report initial use, warm steady state, and the full session including compilation. Excluding all compilation from a JIT result would hide its cost.

**Order:** alternate or randomize configurations in blocks such as ABBA. Record thermal/background variation.

**Statistics:** report per-run p50/p95/p99, worst observed stalls, deadline/late measures, and between-run variation. Frames within a run are correlated; use run/block-aware analysis rather than treating every frame as an independent experiment. A short 60-frame HUD window is not enough to establish stable tail behavior.

**Relationships:** calculate stage relationships on aligned samples. Do not add phase percentiles or subtract independently aggregated percentiles to reconstruct a total.

**Stopping:** once an experiment is sufficiently resolved, record the result and move on. Do not expand the matrix merely to seek a favorable configuration.

### 8.6 Microbenchmarks and real frames

Use existing benchmark seams where they fit parsing, matching, construction, and guards, adding a dedicated microbenchmark harness when necessary. Consume output and check result structure so the compiler cannot remove unused work.

Microbenchmarks explain local costs. Promotion requires a real window that presents, because presentation, memory traffic, and cache state affect the next frame. Goldberry's measuring documentation explicitly distinguishes benchmark-loop paint costs from live-frame costs. [S24]

When benchmarking generated factories, count nodes and verify the produced structure. When benchmarking selectors, consume match results and include varied positive/negative matches. When benchmarking style plans, include cache misses and changing dependencies as well as hot stable cases.

## 9. Workload suite

Screen on one reference host, then validate surviving changes on the supported deployment targets. Do not run the full cross-product of every scene, backend, resolution, worker count, and compiler mode.

| ID | Workload | Main question |
| --- | --- | --- |
| W01 | Fresh process to first usable showcase screen | Startup and AOT benefit |
| W02 | First and repeated opening of another screen | Lazy resource preparation and cache reuse |
| W03 | Settled unchanged screen | Overhead when existing caches already work |
| W04 | Deterministic hover/focus/checked/disabled changes | Invalidation and selector work |
| W05 | Scrolling a realistic list/table/tree | Culling, virtualization, damage, recurring styles |
| W06 | Continuous resize across media/container conditions | Layout/style passes, surface changes, presentation |
| W07 | Theme/token/density changes | Cascade and environment invalidation |
| W08 | Repeated construction/disposal of the same KDL template | Factory reuse and model lifetime |
| W09 | Two simultaneous instances bound to different models | Wiring isolation and shared-plan safety |
| W10 | KDL/CSS editing and hot reload | Stale results, plan replacement, compiler churn |
| W11 | Dense IDE/dashboard-style scene with real text/assets | Representative integrated cost |
| W12 | Short-lived dynamic views and many one-off shapes | Unfavorable case for JIT |
| W13 | Selector diagnostic scene | Ancestors, siblings, structural selectors, `:has()`, scopes |
| W14 | Text-heavy versus geometry/effects-heavy drawing | Raster attribution |
| W15 | Controlled small, medium, and full damage | Partial repaint effectiveness |
| W16 | Font/scale/direction and resource changes | Context-dependent value correctness |

W13–W16 explain mechanisms and edge cases. They must not replace application workloads as the sole evidence for shipping an optimization.

Use the same visual output, dataset, interaction sequence, dimensions, and presentation policy when comparing implementations. Record deviations that are the intended experimental variable.

## 10. Experiment register

All experiments below are **planned**. Source review and arithmetic do not mean an experiment has run.

| ID | Experiment | Dependency | Default priority |
| --- | --- | --- | --- |
| E00 | Attribution and instrumentation audit | None | Immediate |
| E01 | Raster, completion, damage, and presentation | E00 | Immediate |
| E02 | Cached immutable resource baseline | E00 | Early |
| E03 | AOT prepared resources and image heap | E02 | Early |
| E04 | Packaging comparison and incremental build | E03 | Conditional |
| E05 | Typed CSS declarations | E00, E02 | Early if style cost warrants |
| E06 | Shared candidate/cascade plans | E05 | Conditional |
| E07 | JVM selector bytecode backend | E06 baseline | Conditional |
| E08 | Specialized complete style execution | E07 or equivalent evidence | Later |
| E09 | KDL unbound construction plans/factories | E02, schema contract | Conditional on repeated inflation |
| E10 | Native Crema/Ristretto backend | E07/E09, native compatibility probe | Experimental |
| E11 | Truffle alternative | Demonstrated residual execution need | Deferred |
| E12 | Custom FFM native kernel/emitter | Simpler approaches insufficient | Deferred |

E01 and E02 can proceed independently after E00. Optional later work should not block a useful AOT-only release.

The native and FFM extension adds E13–E25 in Section 22, using the same evidence, correctness, and decision rules.

### E00 — Attribute the existing cost

**Hypothesis:** the visible cost is dominated by drawing/completion and box work rather than KDL parsing or generic CSS matching.

**Procedure:**

1. Record the environment manifest and reproduce the screenshot's scene/activity as closely as possible.
2. Capture short diagnostic traces.
3. Split STYLE and the unlisted PAINT residual.
4. Record container second-pass frequency and per-pass counters.
5. Collect aligned frame data with tracing disabled.
6. Compare HUD-on/off and instrumentation-on/off.
7. Record whether the application is continuously requesting frames or intermittently idle.

**Deliverables:** baseline manifest, trace examples, per-frame dataset, phase definitions, instrumentation overhead, and a ranked cost attribution.

**Advance gate:** labels and counts are trustworthy enough to distinguish CSS, box work, native drawing, waits, and present.

**Stop condition:** if the observed workload cannot be reproduced, retain the screenshot only as an observation and establish a new named baseline rather than silently treating a different run as equivalent.

### E01 — Raster, completion, damage, and presentation

**Hypothesis:** damage effectiveness, drawing cost, worker completion, or presentation offers more end-to-end benefit than a compiler in this scene.

**Variants:** baseline; supported worker settings; controlled damage patterns; existing CPU/GPU presentation paths; any single profiler-identified rendering change.

Start with supported settings such as synchronous painting and a small worker-count sweep appropriate to the host. Keep other variables fixed. Use an unpaced run only as a diagnostic; the main comparison should use the intended display pacing. Existing flags include `goldberry.paint.threads`, `goldberry.frame.rate`, `goldberry.backend.vsync`, `goldberry.gpu`, and `goldberry.gpu.composite`; confirm supported values on the tested revision. [S24]

**Measure:**

- PAINT, draw, end wait, present, frame interval, and deadline behavior.
- Damage/clip area in physical pixels and number of regions.
- Buffer retention and full repaint fallback frequency.
- Visited/culled render objects and reused/repainted layers.
- Text cache activity and relevant native work.
- Worker utilization, queueing, and critical-path completion where measurable.

**Correctness:** identical visible output, valid retained pixels after resize, correct hit testing, and no stale layers.

**Advance gate:** a repeatable user-workload improvement or a meaningful reduction in tail/deadline misses.

**Stop condition:** do not replace the raster architecture based solely on one aggregate row. If presentation dominates, document it and focus that experiment accordingly.

### E02 — Cached parsed resources as the control

**Hypothesis:** ordinary reuse removes repeated parse cost with little machinery.

**Variants:**

- Current resource loading behavior.
- Cached immutable KDL nodes.
- Cached immutable bundled stylesheets.
- Both caches, with existing inflation/style execution unchanged.

Key caches by relevant source identity and semantic options, including owner/module resource origin, content revision, parse mode, and imported dependencies as appropriate. Preserve resource-relative URL handling and diagnostics.

**Measure:** cold launch, first/second screen opening, parse count/time, temporary allocations, retained memory, and reload behavior.

**Correctness:** changes produce new versions; caches do not cross incompatible registries/resource origins; instances remain independent.

**Advance gate:** a clean baseline that prevents the AOT/JIT experiments from taking credit for simple repeated-work elimination.

**Stop condition:** if cache reuse solves the practical problem, record that result. AOT can still proceed for startup/validation reasons, but a full JIT needs separate evidence.

### E03 — AOT prepared resources and image heap

**Hypothesis:** bundled resource preparation at build time improves loading beyond E02.

**Prototype scope:** built-in control styles, shipped themes, and a small set of application KDL views. Retain only audited portable data. Begin from existing representations where practical, but split out runtime-specific references if needed.

**Variants:**

- Runtime parsing with E02 caching.
- Generated immutable data/classes.
- Native Image heap embedding.
- A minimal compact-data alternative only if needed to explain graph overhead.

**Implementation tasks:**

1. Add a deterministic preprocessing entry point.
2. Preserve parse mode, imports, source order, and error positions.
3. Produce a resource manifest and compatibility metadata.
4. Keep live models and resources outside the generated graph.
5. Configure narrow build-time initialization where required.
6. Inspect image contents for duplicated source/compiled data and retained parser code.
7. Verify normal JVM and ordinary native semantics.

**Measure:** process-to-first-usable-frame, resource preparation, first-view opening, allocations, RSS, retained/image heap, package size, and application build time.

**Correctness:** output equality, no build-host environment capture, working theme switching, accurate missing-resource errors, and behavior on every intended target.

Preserve diagnostic meaning and location while recording intentionally earlier build-time validation, as described in Section 4.4.

**Advance gate:** demonstrated loading benefit or a separately accepted validation benefit, with explicitly acceptable footprint/build costs.

**Stop condition:** if graph size or initialization complexity outweighs the gain, retain generated data/factories or runtime caching. Image-heap embedding is one backend, not a mandatory destination.

### E04 — Packaging and build integration comparison

**Hypothesis:** one packaging form is materially better for the application's deployment needs.

Compare equivalent semantics and resource sets across binary resources, generated classes, image-heap data, and a limited hybrid. Do not simultaneously change the evaluator and packaging when estimating decode/loading benefit.

**Build integration proposal:**

- Compile application classes and obtain widget/model catalogue metadata.
- Run resource compilation before packaging and Native Image analysis.
- Generate classes directly if that avoids an unnecessary source-compilation cycle.
- Make inputs explicit: KDL/CSS, imports, relevant resources, catalogue/schema digest, compiler options/version.
- Rebuild only affected plans and dependents.
- Produce deterministic output and a source-to-artifact map.
- Preserve the development text/hot-reload path.

A proposed `compileUi` task can integrate with the existing weaver lifecycle, but its exact dependency graph must be designed against the actual plugin. Do not invent a task name in public documentation before implementation.

Resolve whether application source references generated view classes directly or uses a stable runtime loader/registry API. Direct references can create a task cycle if the compiler first needs application classes to obtain schema metadata. Choose the build dependency direction explicitly before implementing the task.

**Binary-format questions:** versioning; string/value tables; node/selector IDs; endianness; numeric representation; compatible schema/runtime; source map strategy; validation of lengths/indices; resource identities. Avoid serializing implementation-specific Java object layouts.

**Measure:** decode/read costs, package size, retained data, incremental build behavior, and generated code size.

**Gate:** choose the simplest representation meeting measured needs. A custom binary format can remain deferred.

### E05 — Typed CSS declarations

**Hypothesis:** repeated interpretation of context-independent declaration tokens costs enough to move earlier.

**Variants:** current token-based path versus typed constants plus explicit dynamic expression plans. Keep selector matching and invalidation unchanged initially.

Compile safe literals once. Preserve variable token substitution and fallbacks. Represent relative units and font-dependent values as runtime calculations. Keep font/direction/color application order compatible with the reference path.

**Workloads:** first style, repeated invalidation, theme swaps, and an unchanged-frame control.

**Measure:** value conversion time, allocation counts, total STYLE, p95/p99 frame time, and compiled-data footprint.

**Correctness:** differential computed-style tests for custom properties, invalid values, shorthands, inheritance, current color, logical properties, font contexts, and container/viewport units.

**Advance gate:** a repeatable relevant saving after existing cache hits are accounted for.

**Stop condition:** if value conversion is negligible, do not build a general expression compiler for it.

### E06 — Shared candidate and cascade plans

**Hypothesis:** equivalent elements and repeated invalidations repeat preparation that can be shared beyond the existing per-element caches.

**Prototype:** reusable candidate sets and test/application plans keyed by only the selector-relevant facts. Existing global type buckets and scoped rule indexes remain the baseline.

Potential work:

- Narrow candidates using relevant stable type/ID/class information.
- Reuse immutable rule/declaration metadata.
- Replace transient `Match` objects with a measured lower-allocation representation.
- Precompute ordering only where semantically valid.
- Reuse typed application sequences when their winning declarations are unchanged.
- Keep runtime inputs and explicit guards for variable structure/state.

**Measure:** candidates considered, selector tests, matches/allocations, sorting time, guard checks/failures, plan hit rate, distinct variants, memory, and end-to-end time.

**Correctness:** effective matching specificity, scopes/layers, shorthand order, popup traversal, dynamic selectors, and precise fallback.

**Advance gate:** demonstrated repeated work remains large enough that machine-code generation could plausibly add value.

**Stop condition:** if plan execution already captures nearly all useful savings, ship the plan optimization and defer JIT.

### E07 — JVM selector bytecode backend

**Hypothesis:** direct generated predicates improve frequently repeated selector tests beyond E06's prepared representation.

**Initial subset:** type, ID/class checks, compound selectors, selected pseudo-states, and straightforward child/ancestor relationships. Unsupported cases call the existing matcher. Partial coverage must not change accepted CSS.

Proposed generated shape:

```java
// Illustrative internal implementation; names are proposed.
boolean matches(ElementView e) {
    if (e.typeId() != BUTTON || !e.hasClass(PRIMARY)) {
        return false;
    }
    if (!e.hasState(HOVER)) {
        return false;
    }
    var parent = e.parent();
    return parent != null && parent.hasClass(TOOLBAR);
}
```

The code reads current state. It does not compile again for every hover event.

**Comparisons:** generic matcher; optimized data-plan matcher; equivalent AOT-generated predicates; runtime-generated predicates with cold/warm and full-session costs.

**Measure:** generation, class definition, JVM compilation, guard/fallback cost, code-cache/metaspace growth, warmup, selector time, and frame/session results.

**Correctness:** differential results across random and structured trees/mutations; unsupported-selector fallback; source-revision replacement; no stale plan use.

**Advance gate:** measured repayment within observed plan lifetime and a useful application-level effect.

**Stop condition:** tiny predicates or rarely executed selectors may not repay compilation. Keep them on the baseline path.

### E08 — Specialized complete style execution

**Hypothesis:** integrating matching and declaration application removes more overhead than independent predicate compilation.

**Scope:** a bounded family of recurring style configurations, without precomputing every combination of classes, states, ancestors, themes, and scopes.

**Comparisons:** best E06/E07 implementation; equivalent AOT-generated code; runtime-specialized style execution.

**Measure:** complete style-cache miss cost, allocation reduction, number of generated variants, invalidation frequency, compile time, memory, and p95/p99 interactions.

**Correctness:** all cascade semantics from Section 5; runtime custom-property environment; style mutation ordering; safe fallback when assumptions fail.

**Stop condition:** if variant count grows rapidly or plans invalidate before repayment, reduce specialization scope or retain data plans.

### E09 — KDL construction plans and factories

**Hypothesis:** repeated runtime inflation is frequent and expensive enough to specialize.

**Variants:**

1. Text parse plus inflation, as a loading reference.
2. Cached parsed nodes plus generic inflation, as the meaningful execution baseline.
3. Unbound-factory construction plan.
4. Equivalent AOT-generated direct factory.
5. Runtime-generated direct factory.

Only compare the relevant variants for each loading/instantiation question.

**Required contracts:** widget/schema compiler SPI; custom-widget fallback; unread-property parity; registry versioning; fresh runtime wiring.

**Workloads:** repeated dialog/card/view instances, two simultaneous models, close/dispose/reopen, registry replacement, and short-lived one-off views.

**Measure:** parsing separately; factory lookup; property interpretation; wiring; construction; allocations; retained model references; compile/repayment cost.

**Correctness:** structure, keys/IDs, child order, actions, bindings, diagnostics, independent state, subscription cleanup, and no shared-cache model retention.

**Advance gate:** a meaningful repeated-construction benefit that AOT cannot already provide for bundled templates.

**Stop condition:** if real applications rarely re-inflate KDL, retain AOT for loading and defer the JIT factory backend.

### E10 — Crema/Ristretto native backend

**Hypothesis:** the same generated bytecode can provide worthwhile runtime specialization in a deliberately configured native executable.

**Probe before performance work:**

1. Pin the exact experimental toolchain and target.
2. Confirm the build options are recognized.
3. Generate and define a small class at runtime.
4. Call the preserved Goldberry execution API.
5. Verify actual optimized compilation separately from successful interpretation.
6. Exercise hot replacement through fresh names/loaders, verify actual reclamation behavior, and test failure/fallback behavior.
7. Run with required native/FFM modules without changing their initialization contracts.

**Comparison conditions:**

- Ordinary native build with optimized data plans.
- Same selected toolchain with equivalent AOT-generated helpers.
- Runtime class-loading configuration.
- Runtime class-loading plus Ristretto.
- Full session including first generation and recompilation.

Measure startup, package/image size, RSS, generated-code lifetime, compiler CPU/memory, warmup, and interactive latency. Do not hide compiler cost by reporting only a fully warmed kernel.

**Advance gate:** all claimed targets verified, semantic parity, worthwhile observed repayment, and acceptable explicitly recorded footprint.

**Stop condition:** unsupported configuration, incomplete class lifecycle, excessive footprint, UI stalls, or insufficient benefit. Retain opt-in status when only specialized applications benefit.

### E11 — Truffle alternative

Build a small isolated selector or plan evaluator only after identifying a residual workload worth compiling. Compare its optimized runtime with the best simpler backend under the same inputs.

Record host/guest execution mode, dependency versions, warmup, interoperation boundaries, package/RSS cost, and actual compilation support. Keep the experiment independent from adopting an expression language.

Promote only if its execution/lifecycle advantages justify the integration and deployment costs. Do not assume an interpreter-only fallback demonstrates JIT behavior.

### E12 — Custom FFM emitter

This is a feasibility experiment, not a committed product feature.

Start with a small kernel using primitive or deliberately flattened data and a fixed foreign signature. Verify ABI, executable-memory handling, code lifetime, diagnostics, and target support. Measure boundary/copy costs as part of the result.

Include deployment requirements in the capability check. For example, a macOS app using `MAP_JIT` under the Hardened Runtime needs the appropriate JIT entitlement; validate the signed application's execution path, not just an unsigned development run. [S42]

Do not use arbitrary Java object addresses as a shortcut around GC/runtime integration. Do not implement a general register allocator and object-model bridge without a measured need that simpler execution paths cannot meet.

The normal outcome may be to close this track without implementation.


## 11. Correctness and lifecycle validation

Performance results are eligible for comparison only after the candidate produces equivalent behavior. The current implementation is the differential reference at the pinned revision. If that reference contains a bug, handle the semantic correction explicitly; do not let an optimization silently change the language.

### 11.1 Differential comparison matrix

| Area | Compare between baseline and candidate | Required cases |
| --- | --- | --- |
| KDL parsing and preparation | Node names, typed properties, child order, resource locations, diagnostics | Valid documents, malformed input, missing/unknown/unread properties, strictness modes |
| View construction | Widget structure, values, registered factory choices, action/binding behavior | Built-in and custom widgets, factory replacement, nested templates, fresh instances |
| Binding ownership | Observable updates, action targets, subscription disposal | Two models using one plan; destroy/recreate; view and model garbage collection |
| Selector matching | Match result and relevant dependency registration | Positive/negative matches, ancestors, siblings, structural selectors, scope boundaries, popup/opener semantics |
| Cascade | Winning declaration and application order | Selector lists with different matching specificities, origin/scope/layer/order rules, importance, shorthand/longhand interaction, revert behavior supported by Goldberry |
| Computed values | Final typed values and inherited results | Variables and fallbacks, cycles/errors, inheritance, `currentColor`, font-relative units, root-relative units, direction |
| Environmental styles | Results and invalidation scope | Theme, viewport, container, scale, font/resource, and stylesheet changes |
| Layout/render output | Geometry, text placement, clipping, draw output | Settled and animated frames, resize, multiple style/layout passes, resource readiness |
| Compilation lifecycle | Plan identity, publication, fallback, disposal | Compilation racing with reload, stale assumptions, eviction, unsupported instructions, compiler failure |
| Deployment | Equivalent resources and supported behavior | JVM, ordinary Native Image, each explicitly supported experimental native configuration |

Use deterministic structures and computed values as primary checks. Add targeted image comparisons for changes that can affect pixels. Establish any tolerance for numeric or rendering differences before evaluating results, and explain why it is acceptable. A broad screenshot tolerance must not conceal a wrong selector or binding.

### 11.2 Small adversarial cases that must exist

The following cases directly protect the proposed optimizations:

1. A selector list whose highest-specificity selector stops matching while a lower-specificity selector still matches.
2. A class/pseudo-state change that alters matches without changing the element's type.
3. An ancestor or sibling change that changes a descendant's result.
4. A variable/theme change that leaves selector matches unchanged but changes computed values.
5. A font or direction change that changes context-dependent conversion and layout.
6. A container condition that requires a second style/layout pass.
7. Two views built from one plan with different models; an action in one view must never target the other.
8. A factory registry replacement after a plan has been prepared.
9. A stylesheet or KDL reload while background compilation is still running.
10. A plan that is executed too few times to recover its compilation cost.
11. A long session with many distinct dynamic plans, followed by eviction and disposal.
12. A custom widget or selector construct unsupported by the compiled subset, using the baseline fallback.

Generate additional small cases only for semantics the backend actually optimizes. Avoid a large test suite that merely repeats implementation details.

### 11.3 Failure and fallback contract

A failed or unsupported optimization should leave a valid baseline execution path available. Record why the candidate was rejected, but keep compiler diagnostics out of the ordinary application flow.

An artifact that is corrupt, incompatible with the schema, or semantically invalid must not be silently accepted. Depending on the distribution mode, either reprepare it from retained source or fail with a clear resource diagnostic. A release that intentionally omits source cannot rely on reparsing as its recovery strategy.

Publish compiled code only when its dependency snapshot still matches the current program. Let existing calls finish safely before reclaiming their code or resources. Eviction policy must account for active use, class-loader/class lifetime where applicable, and all native code/resource owners.

## 12. Acceptance gates and stop rules

### 12.1 Define the decision before measuring

For each experiment, record:

- The actual user outcome to improve: startup, first screen, repeated construction, interaction latency, deadline behavior, or resource footprint.
- The primary metric and representative workloads.
- The smallest practically valuable improvement for this application.
- Acceptable regressions in startup, build time, binary size, RSS, allocations, and worst-case interaction stalls.
- The deployment targets for which a conclusion is intended.
- The comparison baseline, including relevant existing caches.
- The sampling and stopping rule.

These are project policy values, not facts that can be inferred from the screenshot. Set them before examining the final candidate results. Keep confidence and practical importance separate: a repeatable improvement can still be too small to justify the maintenance cost.

### 12.2 Gate matrix

| Gate | Required evidence | Outcome if unmet |
| --- | --- | --- |
| G0 — Trustworthy measurement | Known timer boundaries, correlated samples, reproducible environment, acceptable telemetry cost | Repair measurement; do not rank optimizations yet |
| G1 — Semantic parity | Differential cases, lifecycle isolation, fallback/reload behavior | Correct the candidate or reject it |
| G2 — Local mechanism | Reduced measured work in the intended operation with the same inputs | Revisit the hypothesis; do not infer a win from architecture alone |
| G3 — Application benefit | Useful startup/interaction/resource improvement on representative workloads and repeatable runs | Keep as an experiment or close it |
| G4 — Complete cost | Compilation, warmup, guards, invalidation, code retention, packaging, and build cost included | Do not promote the backend |
| G5 — Deployment capability | Claimed modes verified on named toolchain/platform combinations | Narrow support or retain opt-in experimental status |
| G6 — Maintainable product | Bounded policies, comprehensible diagnostics, stable fallback, manageable API and dependencies | Reduce scope or keep the simpler approach |

An AOT optimization does not need to improve steady-state FPS to pass. It needs to improve its declared loading/startup objective without unacceptable regressions. A JIT optimization does need evidence that its actual runtime reuse repays its additional costs.

### 12.3 Budget record

Do not embed guessed limits in the initial compiler API. Use an explicit experiment record:

| Budget | Value to select before promotion |
| --- | --- |
| Background compiler concurrency | Application/device-specific limit |
| Compiler CPU share or scheduling policy | Limit compatible with interactive work |
| Maximum compilation time for one plan | Deadline/cancellation policy |
| Resident compiled-plan/code budget | Bytes or defensible bounded proxy |
| Maximum variants per plan | Limit preventing unbounded specialization |
| Plan retention/eviction policy | Lifetime and disposal criteria |
| Permitted startup regression | Absolute and relative allowance |
| Permitted package/RSS growth | Absolute and relative allowance |
| Permitted interactive stall regression | Metric and allowance |
| Recompilation after invalidation | Backoff and stability requirement |

Start conservatively and measure. A budget exhausted during interaction should route work through an existing plan, not force synchronous compilation on the UI thread.

### 12.4 Explicit stopping conditions

Stop or narrow a branch when:

- Caching or prepared data captures essentially all practically useful benefit.
- Parsing or inflation is absent from the workload being optimized.
- Generated code speeds up a microbenchmark but does not improve representative sessions.
- Compilation cannot repay within realistic view/session lifetimes.
- Existing per-element caches make the proposed fast path rarely execute.
- Invalidation churn repeatedly destroys the compiled work.
- Footprint or deployment complexity exceeds the agreed allowance.
- Raster/presentation remains limiting and a style optimization does not meet its stated user objective.
- A required experimental runtime capability is unavailable on a target.

Record negative results. “No JIT required for this workload” is a valid engineering conclusion.

## 13. Proposed implementation boundaries

This section proposes implementation seams. It does not claim that these modules or APIs already exist.

### 13.1 Separate responsibilities

| Responsibility | Proposed contents | Dependency/lifetime rule |
| --- | --- | --- |
| Resource front end | KDL/CSS parsing, imports, source locations, validation | Runs at build time or when source changes |
| Shared plan model | Versioned immutable view/style IR and dependency metadata | Independent from live models and graphics handles |
| Compiler preparation | Schema resolution, constant decoding, candidate/cascade preparation | Must not instantiate a live application |
| Baseline runtime | Plan interpreter/executor, runtime slots, guards, fallback | Available in every supported execution mode |
| AOT integration | Generated resources/classes or selected image-heap data | Runs before Native Image reachability analysis when generating classes |
| JVM specialization | Bytecode generation, loading, profiling, publication, lifetime | Optional runtime component |
| Native JIT integration | Capability probing and backend-specific execution | Separate experimental dependency/configuration |
| Diagnostics | Plan IDs, reasons for misses/fallback, phase counters | Bounded and inexpensive when disabled |

These may initially be packages within existing modules. Split artifacts only when dependency weight, optional runtime support, or build isolation warrants it. Do not create many public modules before experiments establish which backends survive.

### 13.2 Compatibility identities

A reusable prepared artifact needs enough identity to determine whether it can still be executed:

- Resource content digest, including transitive imports and other compile-time dependencies.
- IR/format version and compiler semantic version.
- Widget schema and factory-registry contract.
- Feature/strictness options that affect interpretation.
- Any folded environment assumptions.
- Backend/toolchain/target identity when generated executable code requires it.

Classify each field as an artifact dependency, a runtime input, or an explicit specialization guard. Avoid invalidating every plan for a change that can safely be supplied as a runtime value.

For portable binary IR, specify a deterministic format, bounds checks, version handling, resource provenance, and a recovery policy. Do this only if E04 shows that a separate binary format is preferable to simpler packaging.

### 13.3 Build integration behavior

The proposed `compileUi` task should:

1. Consume declared KDL/CSS resources, transitive imports, schema metadata, and compiler options.
2. Produce deterministic prepared resources or generated classes, plus useful source mappings.
3. Report source diagnostics during the application build.
4. Declare its inputs/outputs accurately so unchanged resources are reused.
5. Invalidate affected dependants when imported resources or schema contracts change.
6. Feed generated classes/resources into ordinary JVM packaging and Native Image analysis.
7. Keep development source/hot-reload behavior independently selectable.
8. Avoid loading models, subscribing observers, opening windows, or creating native resources.

Measure clean builds, unchanged incremental builds, one-resource changes, shared-import changes, and schema changes. An application startup improvement that causes a large unnecessary rebuild on every edit has a different development tradeoff.

### 13.4 Policy surface

Keep policy conceptually small until evidence justifies more controls:

| Concept | Initial proposed behavior |
| --- | --- |
| Bundled-resource preparation | Explicit AOT experiment; candidate default after validation |
| Runtime-loaded resources | Cached baseline plans |
| Runtime specialization | Disabled unless an available backend and application policy enable it |
| Unsupported operations | Baseline execution |
| Compilation scheduling | Off the UI thread with bounded concurrency |
| Plan/code retention | Bounded and observable |
| Reload | Versioned replacement with stale-publication rejection |
| Native capability | Explicitly detected and reported |

A product-facing configuration should express useful application choices. Internal compiler tuning belongs in experimental/diagnostic controls until it proves necessary for users.

## 14. Execution milestones and backlog

### M0 — Establish trusted evidence

- [ ] Identify the screenshot run's commit, runtime mode, hardware, surface size/scale, backend, and active interaction where recoverable.
- [ ] Pin a new reference build and deterministic showcase workload.
- [ ] Audit stage boundaries, second-pass accounting, and text counters.
- [ ] Record startup, frame interval, stage, allocation, and footprint baselines.
- [ ] Establish paired-run methodology and telemetry overhead.
- [ ] Publish E00's trace interpretation and remaining uncertainty.

**Exit:** G0 passes; a new contributor can reproduce the baseline.

### M1 — Resolve the largest current costs and the simplest loading baseline

Two work streams can run independently after M0:

- [ ] E01: explain raster submission/completion, damage, workers, and presentation.
- [ ] E02: measure immutable resource caching and actual parse/inflation frequency.

**Exit:** known raster opportunities and a fair cached-resource control. Choose changes according to their declared objectives; startup and interactive rendering may need different work.

### M2 — Prepared-resource prototype

- [ ] Define the minimal shared IR and schema/factory contract.
- [ ] E03: prepare bundled resources and test selected Native Image heap data.
- [ ] E09 baseline: reuse unbound KDL plans without runtime code generation.
- [ ] Validate model isolation, source diagnostics, custom factories, and runtime values.
- [ ] E04 if necessary: compare image-heap data, generated classes, and binary IR packaging.
- [ ] Measure startup, first screen, allocation, image/RSS size, and incremental builds.

**Exit:** a measured AOT/baseline-plan decision. This milestone can produce a useful release without any JIT dependency.

### M3 — CSS data and plan improvements

- [ ] E05: typed constants and explicit dynamic value operations.
- [ ] E06: shared candidate/cascade plans with complete dependency handling.
- [ ] Preserve selector-list specificity, cascade ordering, variables, and context-dependent conversion.
- [ ] Re-run real interactions and cache-hit controls.
- [ ] Determine the remaining execution cost after these improvements.

**Exit:** an evidence-based decision on whether selector or whole-style code generation has enough remaining work to target.

### M4 — Optional JVM JIT

- [ ] E07: a small selector subset and baseline fallback.
- [ ] Measure generation, loading, JVM warmup, guards, code lifetime, and full-session repayment.
- [ ] Add adverse cases: one-off plans, reload churn, memory pressure, rapid state changes.
- [ ] E08 only if the whole-style execution path remains consequential.
- [ ] Add E09 generated KDL factories only for workloads with demonstrated repeated inflation.

**Exit:** promote, keep opt-in, or close each backend separately. A successful selector experiment does not automatically approve whole-style or KDL JIT work.

### M5 — Experimental native compilation capability

- [ ] E10: pin and probe a Crema/Ristretto toolchain on each intended target.
- [ ] Demonstrate runtime-loaded generated classes actually reach the intended compiled execution tier.
- [ ] Compare against both ordinary Native Image AOT plans and the same experimental runtime with specialization disabled.
- [ ] Measure package size, startup, RSS, compiler work, and interactive behavior.
- [ ] Publish a supported/unsupported/untested capability matrix.
- [ ] Keep ordinary native builds operational.

**Exit:** a narrowly supported optional backend or a recorded no-go decision.

### M6 — Conditional alternatives and product decision

- [ ] Consider E11 only if a Truffle route has a specific advantage to test.
- [ ] Consider E12 only if a small native kernel has a measured unresolved need.
- [ ] Select the smallest set of implementations that meets application objectives.
- [ ] Remove or quarantine unsuccessful prototypes.
- [ ] Document defaults, supported targets, limits, diagnostics, and reproducible evidence.

No calendar estimate is assigned before M0/M1 establish scope and before the team chooses owners and capacity.

## 15. Experiment record and result publication

### 15.1 One record per experiment/configuration

Use this template for each decision:

```markdown
# Experiment E__ — Title

Status: planned / running / complete / stopped
Owner:
Date:
Baseline commit:
Candidate commit:
Resource/workload identity:
Toolchain/platform:
Related experiment:

## Hypothesis and decision
What user outcome should improve?
What mechanism should change?
Primary metric:
Smallest practically useful benefit:
Regression and resource budgets:
Stopping rule:

## Variants
A: Best relevant baseline, including ordinary caching
B: Candidate
Other controls, if necessary:

## Method
Environment manifest:
Workloads and inputs:
Warmup / initial-use handling:
Run order and sample count:
Telemetry settings and measured overhead:
Correctness checks:
Known deviations:

## Results
Attach raw run data and summarize per-run variation.
Report startup, interactive, compilation, and footprint metrics
appropriate to the experiment.
Separate observed measurements from projections.

## Interpretation
Did the intended mechanism improve?
Did the application outcome improve?
Was compilation repaid within the observed session?
What remained limiting?
What uncertainty could change the decision?

## Decision
Promote / opt-in / revise / stop
Supported configurations:
Remaining risks or unanswered questions:
Follow-up only if it can change the decision:
```

### 15.2 Minimum data products

| Artifact | Contents |
| --- | --- |
| Environment manifest | Revision, toolchain, machine, graphics, workload, runtime/compiler settings |
| Per-run summary | Sample counts, elapsed duration, central/tail measures, variation, observed stalls |
| Correlated frame samples | Frame ID, clocks/units, stage nesting, first/second pass, residual, presentation and interval |
| Resource/plan summary | Read/parse/prepare/inflate counts and times, plan reuse, cache hits/misses |
| Compiler events | Queue/start/end/publication, reason, source version, cost, invalidation/fallback |
| Footprint snapshot | Package/image size, RSS, relevant heap/metaspace/code usage where supported |
| Correctness report | Semantic comparisons, model/lifetime checks, visual cases |
| Decision record | Hypothesis, practical threshold, results, tradeoffs, next decision |

Use null or an explicit “unavailable” field for unsupported measurements. Do not encode “not measured” as zero. Record timestamp clock domains and units in the schema.

### 15.3 How results should be presented

Show baseline and candidate together, with the same scope and environment. Include:

- Loading/startup results separately from steady-state frame results.
- Initial use and whole-session cost alongside warmed operation cost.
- CPU work and elapsed/presented-frame behavior with their distinct meanings.
- Distributions or per-run intervals where meaningful, rather than one favorable average.
- Footprint and build-time changes alongside latency changes.
- Representative and unfavorable workloads.
- An explicit decision for each backend.

A claim such as “selectors are 3× faster” should identify the exact operation and conditions. It must not become “the UI is 3× faster” unless integrated measurements actually show that result.

## 16. Open questions to resolve during baseline capture

1. Which exact revision, execution mode, OS, hardware, dimensions, scale, and interaction produced the supplied screenshot?
2. Is the showcase rebuilding KDL-defined views during the recorded interaction, or are those views already inflated?
3. What part of STYLE is cascade/matching, typed conversion, and box construction on the measured scene?
4. How often does container settlement trigger another style pass?
5. How much of the 2.59 ms mean residual is frame-end worker completion versus other paint work?
6. What fraction of raster work remains after effective damage/culling/retention?
7. What are the representative application/session lengths and resource reuse patterns?
8. Which applications need external KDL/CSS loading and hot reload in production?
9. Which custom widget/factory APIs must participate in schema preparation?
10. Which Native Image distributions, versions, operating systems, and architectures are required?
11. What limits on package size, RSS, build time, and compiler work are acceptable?
12. Is a separate binary format valuable enough to justify versioning and tooling?

None of these blocks writing this plan. They determine which experimental branches are worth implementing.

## 17. Native and FFM performance workstream

**Added:** 13 December 2026.  
**Native audit revision:** `1b645898d92177f93eabfa8d326aa132e4512c25`.  
**Evidence status:** source inspection and upstream documentation review; no new native benchmark or optimization implementation has been run.

This extends the KDL/CSS plan. The earlier compiler/profiler analysis remains pinned to its stated revision. The new native audit uses the newer revision above; neither revision is established as the binary in the screenshot.

The central question is how to reduce the total cost of preparing, crossing into, executing, and completing native work. A native function's elapsed duration includes its implementation and possible waits. That duration is not a measurement of FFM overhead alone.

### 17.1 Existing optimizations to preserve

| Area | Verified current implementation | Experimental consequence |
| --- | --- | --- |
| Core numeric downcalls | Static-final unbound handles, runtime symbol addresses, typed `invokeExact` call holders | Preserve and regression-check this design; do not claim it as a new optimization. [N01][N02] |
| Native metadata | Core metadata records downcall/upcall descriptors; generic upcall targets are listed separately | Options and direct static upcalls require explicit metadata work. [N03] |
| Draw scratch | `BlendContext` reuses rectangles, origin, and matrix storage throughout its lifetime | Do not model every primitive as creating an arena. [N04] |
| Text | Paragraph caching, reusable shaping buffers, and wrapped ranges over shaped results | Distinguish cache misses from repeated drawing of cached text. [N05][N06][N07] |
| Glyph staging | A reusable native glyph buffer receives Java writes; ordinary drawing submits a whole glyph run | The remaining per-glyph cost here is staging, not a native call for every glyph. [N08][N09] |
| Yoga | Retained nodes, guarded setters, stable callbacks, and subtree reuse | Measure residual getters, changed-node traffic, and callback dispatch. [N10][N11] |
| Raster | Per-frame path reuse, retained layers, damage culling, and automatic worker selection | Compare with these enabled. [N12][N13][N14] |
| GPU transfer | Damage uploads, aligned staging, and an in-place mapped path | Extend the existing upload probe rather than rediscovering zero-copy staging as a new feature. [N15][N16][N17] |
| Native packaging | Static upstream libraries combined into the core shared library, with controlled exports and optional static archives | Preserve export/layout/ABI and downstream-link checks. [N18] |
| Raster specialization | Blend2D already generates and caches CPU-specific pipelines through AsmJit | Measure its cold/warm behavior before considering another native JIT. [N19][N20] |

The current dependency catalog pins Blend2D to `58ca9460b4138af6e793184682e9324e0a8053b2`, AsmJit to `6a6cca88d6dccef4c5c1d258b9e12d8699dff842`, Yoga to `v3.2.1`, HarfBuzz to `15.2.0`, and SDL to `release-3.4.22`. Record these pins with every native result. [N21]

Historical source comments contain benchmark results and older dependency descriptions. Treat them as context for existing decisions. They are not measurements from this investigation, and current configuration/implementation takes precedence when comments disagree.

### 17.2 Cost model

Use the following conceptual breakdown:

```text
Java preparation and memory traffic
  + downcall/upcall dispatch
  + native computation on the relevant critical path
  + synchronization and resource acquisition
  + upload/presentation work on that critical path
```

This is a model for attribution, not permission to add overlapping timings. A layout downcall can contain Java measure upcalls, and a draw call can enqueue work that finishes later on native threads.

For a batch prototype, estimate the mechanism as:

```text
saved boundary calls × measured marginal crossing cost
  + eliminated Java/native preparation and allocation
  - command encoding, decoding, validation, and added synchronization
```

Then verify the full frame/session. Do not extrapolate the trivial ABI-getter benchmark into a large draw or text-shaping operation.

### 17.3 Initial priorities

1. Account for raster completion and GPU-buffer acquisition waits.
2. Measure crossings, upcalls, allocations, and copied bytes by operation family.
3. Test repeated glyph staging and uncached-text copies.
4. Test Yoga result collection and Native Image measurement callbacks.
5. Test an audited critical-call subset and a narrow draw/layout batch.
6. Tune workers and native resource reuse.
7. Compare native build variants and pipeline warmup.
8. Optimize platform-specific dynamic bridges only if their calls are important in the measured interaction.

The order is provisional. A baseline that finds one of these paths negligible should move it down the list.

## 18. FFM boundary design

### 18.1 Constant handles and call shape

Keep the current core holder arrangement: a constant method handle describes the ABI, while the function address is obtained at runtime. Dedicated holder initialization must not initialize library loaders or platform sessions in the Native Image builder. The call method should retain its typed invocation path. [N01][N02]

Use the existing `DowncallBenchmark` as a regression probe and extend it with representative argument/result shapes. Include scalar getters, pointer-plus-scalars, fixed output structures, and callbacks. Run the JVM and native executable separately; identify exact compiler/runtime versions. [N22]

An `invokeExact` call is not proof of zero allocation in its caller. Count temporary arrays, returned records, argument boxing, struct packing, symbol lookup, and layout conversion independently. Avoid a generic helper refactor that makes a previously constant handle opaque to the selected AOT compiler.

### 18.2 Critical calls: a deliberately narrow experiment

Java's critical-call contract requires extremely short execution in every case and no callback into Java. Heap access, when enabled, exposes a temporary address only for the duration of the call. [F01]

With `critical(true)`, native code must not retain that heap-derived address after return or submit asynchronous work that will access it.

Initial candidates are a trivial control function and exact fixed-work native getters whose implementations have been audited. An arbitrary-length batch is an ordinary downcall. Yoga layout, shaping, rendering, completion, driver interaction, allocation, and event processing remain outside the initial critical set.

Before including a setter, inspect its slow paths: dirty propagation, allocation, copy-on-write, locks, pipeline creation, and callbacks can invalidate the assumption that it is a tiny leaf. Average benchmark duration is insufficient.

The proposed registration identity is:

```text
function descriptor
+ critical mode / heap-access policy
+ captured call-state requirements
+ variadic boundary, if any
```

Core `Downcalls.link` and `ForeignMetadata` currently model descriptors without this full option identity. Extend the registry, emitted metadata, and agreement checks together. GraalVM's foreign registration includes linker options; changing only a Java handle is incomplete. [N01][N03][F02]

Test supported runtime/target combinations, worst permitted inputs, and concurrent GC pressure. The result may be a very small allowlist or no useful application-level benefit.

### 18.3 Direct static upcalls for Yoga measurement

The current measure callback binds an instance method, retains its result segment, catches callback failures, and creates a stub for that instance. Those are real lifecycle and error-handling semantics to preserve. [N23]

Proposed comparison:

| Variant | Purpose |
| --- | --- |
| Existing instance-bound callback | Current baseline |
| Static dispatcher with a normal upcall | Measures the dispatcher/registry redesign |
| Same static dispatcher with direct-upcall registration | Isolates Native Image's optimized static-target route |

GraalVM provides direct-upcall registration for static targets, with matching descriptors. A receiver-bound virtual target is a different case. Use the exact API/configuration supported by the selected release; current `ForeignAccess` registration uses the `afterRegistration` phase. [F02][F03]

Require a direct, unadapted static target and an exact descriptor match, including pointer target layouts. Verify that the direct registration is actually selected; a generic fallback must not be reported as the optimized variant.

The dispatcher could identify the callback through the supplied Yoga node address and a thread-owned registry. This is a proposal, not a requirement to introduce a global map. Measure lookup, boxing, and registry maintenance. Do not represent Java objects as unmanaged native addresses.

Verify that callbacks run on that owner thread in the supported execution path. If callback threading changes, use appropriate shared ownership and result storage instead of relying on thread confinement.

Preserve node/callback lifetime, cleanup on destruction, address reuse handling, result storage, reentrant calls where supported, and the catch-and-defer exception behavior. Separate lookup overhead from callback work: a faster transition is irrelevant if a new registry costs more.

Keep `YGNodeCalculateLayout` on the ordinary downcall path because it can invoke these Java callbacks.

### 18.4 Owned scratch and aggregate-return storage

Reuse storage at the owner that already defines its lifetime: a shaping buffer, renderer, or window. Give every pool a capacity limit and a point at which outstanding native use has completed.

A growable buffer should replace and release obsolete backing storage when safe. Repeatedly allocating larger buffers inside one long-lived arena retains earlier allocations until the arena closes. Do not turn short-lived storage into permanent global allocations to avoid close costs. Arena scope remains the ownership mechanism. [F04]

For aggregate results, compare immediate Java decoding with scoped output storage. If using an allocator that reuses the same prefix, consume each result before another call overwrites it; nested or reentrant operations need separate slots. [F05]

Keep existing reuse in mind: `BlendContext` already has primitive scratch, `MeasureCallback` already has its `YGSize` result, and `BlendGlyphBuffer` already grows reusable storage. The experiments target remaining allocation, not a wholesale arena replacement. [N04][N09][N23]

### 18.5 Platform-specific dynamic bridges

The macOS `ObjC` bridge still uses a runtime handle-shape map, varargs/argument lists, and `invokeWithArguments`. Its aggregate-return path can also allocate/copy storage before returning two Java doubles. [N24]

If profiling finds this hot during an interaction, compare a small set of typed constant-handle call shapes and direct decoding while the confined result arena is alive. Retain a general fallback for cold message shapes.

Treat this as a macOS-specific experiment. Do not infer that dialogs, clipboard access, or platform queries are dominant from their binding style alone.

## 19. Reduce data movement and repeated native operations

### 19.1 Text input and shaping output

`ShapingBuffer.addText` creates native UTF-16 input storage and copies the entire character sequence before adding the selected range to HarfBuzz. Surrounding text supplies shaping context. `Font.copyOut` then explicitly allocates another six arrays to copy a binding-level glyph result into the toolkit representation. This is changed/uncached-text work, not automatically a per-frame cost. [N06][N07]

Evaluate independently:

- Reusable bounded UTF-16 scratch owned by the shaping buffer.
- Prepared script/language/feature inputs where their semantics and lifetime allow it.
- An internal ownership-safe glyph result transfer that avoids the second array-copy pass.
- A narrowly fused native shaping helper only if the remaining call count matters.

Preserve prefix/suffix context, UTF-16 cluster positions, direction, script, language, features, variations, fallback decisions, caret/selection mapping, and error behavior. Copying only the requested substring is not an equivalent implementation.

Keep a durable result independent from the mutable HarfBuzz buffer. Pointers into that buffer are not a persistent cache after reset or subsequent shaping. Reuse/preallocation must follow the buffer's documented lifecycle. [F06]

### 19.2 Prepared native glyph runs

On an ordinary monochrome draw, `GlyphPen.draw` clears the reusable buffer, copies each selected glyph's ID and placement, and issues a run-level draw. A cached paragraph therefore avoids shaping but can still repeat staging. [N08][N09]

Proposed internal representation:

```text
cached shaped result
  -> owned native glyph IDs + placements
  -> lightweight range descriptor for each wrapped line
  -> draw with current origin, color, and font instance
```

Blend2D accepts externally shaped glyph data with configurable strides. This makes a prepared native run feasible; it does not prove a speedup. [F07]

Start with frequently redrawn monochrome runs. Keep the current path for short-lived text and unsupported color-glyph behavior. Preserve run slices, design-unit scaling, and resource lifetime through native consumption/completion.

Measure preparation cost, redraw count before repayment, staged bytes avoided, native retained bytes, eviction, and long-session behavior. A cache can replace a cheap copy with excessive native memory if every generated label is retained.

### 19.3 Yoga result collection and update batching

The current `Yoga.layout` performs four downcalls to read left/top/width/height. `RenderObject.settle` obtains that rectangle before it decides whether the subtree can be reused. [N10][N11]

Three variants answer different questions:

1. **Earlier valid reuse:** use Yoga's new-layout information together with Goldberry's paint/ink invalidation to avoid reading unchanged results.
2. **Fixed snapshot:** replace four getters with one shim that writes a rectangle to caller-owned storage.
3. **Changed-node batch:** gather the needed results into a compact buffer for a set of changed nodes.

Yoga documents dirty-subtree reuse and the `HasNewLayout` flag. A change to shadow, color, transform, or decoration can still require Goldberry work even when Yoga geometry is unchanged. [F08]

For style application, batch changed setters only after existing guards have filtered unchanged properties. Sending every field merely to fill a batch can increase work.

Use documented native accessors in the shim. Avoid depending on private C++ object offsets to save calls. Compare fixed output storage with aggregate-by-value return costs on each ABI.

### 19.4 Draw batches and a small C ABI

A batch can amortize crossings across many ordered operations. Begin with one profiler-identified sequence, such as simple fills/clips/transforms or repeated path construction. Compare it with direct calls for exactly the same operations.

Illustrative proposed ABI:

```c
/* Design sketch, not an implemented Goldberry API. */
int goldberry_paint_batch(
    void *context,
    const void *commands,
    size_t command_bytes,
    const void *resources,
    size_t resource_count);
```

Specify operation/version tags, alignment, fixed-width fields, resource identities, validation, failure reporting, and ownership. Runtime handles belong in a validated resource table, not persisted as machine addresses in AOT files.

Keep painter order, clipping, transforms, opacity-group semantics, and errors identical. Grouping primitives by color/type is not safe when overlap or blending makes order observable.

Measure Java traversal/encoding, native decode/dispatch, native preparation, and final raster completion separately. Replaying a command buffer still performs raster work; an existing retained raster layer can avoid more work when it remains valid.

Goldberry already demonstrates a coarse boundary with md4c events encoded into one native buffer, and has namespaced HarfBuzz wrappers. Reuse those architectural lessons without replacing every thin binding. New helpers must preserve symbol isolation and the existing ABI/export policy. [N25][N18]


## 20. Native execution, builds, and presentation

### 20.1 Raster workers and completion

The Java painter's return is not the completion boundary for asynchronous raster work. Goldberry ends the Blend2D context before releasing frame resources. Blend2D's synchronization contract makes completion a required part of latency measurement. [N04][N12][F09]

Compare synchronous painting, two/four workers, and the existing automatic policy on representative hardware. Larger counts are diagnostic variants when justified by the host and scene, not an assumed upgrade.

Test full repaint, small damage on a large surface, text-heavy scenes, paths/effects, multiple windows, and background application load. Record actual worker availability, CPU time, completion wait, and energy/power observations if available.

The current policy considers surface size and caps automatic selection. A future policy could consider estimated damaged work and recent completion cost, with hysteresis to prevent oscillation. Measure whether it beats the current policy before adding that complexity. [N13]

### 20.2 Context, image-view, and path reuse

`Frame` creates a context/image view for each borrowed target and closes its path pool at frame end. It already reuses paths within a frame. [N12]

Count context begin/end/destroy calls, image views, paths, native allocations, temporary layers, and copy-on-write events where observable. Then test renderer-owned reusable scratch/path storage or compatible context reuse.

A borrowed surface or mapped upload address can change after resize, present, or unmap. Reuse must rebind to the current valid target, reset context state, and respect completion. Persistent resources must not retain a stale framebuffer address.

Native refcounted resources can incur copy-on-write when modified while still referenced by queued work. A pool that reduces object allocation can therefore introduce copies. Include both effects in the result. [F09]

### 20.3 Blend2D pipeline specialization and first-use behavior

The pinned Blend2D build supports JIT paths on its supported architectures and uses host CPU features in pipeline generation. Its runtime caches compiled pipelines by signature. The existing default is therefore already a specialized raster engine. [N19][N20]

Extend diagnostics to record:

- Effective build baseline and supported CPU features.
- Detected host CPU features and selected runtime paths.
- Whether JIT is enabled/available in the distributed binary.
- Pipeline count and executable-memory use.
- First-use pipeline creation versus repeated use.
- Resource/cache statistics appropriate to the pinned runtime layouts.

The current Java runtime wrapper exposes BUILD version/compiler information. SYSTEM and RESOURCE queries need their own correctly sized layouts; do not reuse a BUILD-sized buffer. [N27][N28]

Evaluate targeted prewarming only for common operations with an observed first-use stall. Include its startup time, memory, and invalidated/unneeded work. Record signed application behavior on macOS when executable-memory policy affects JIT availability. [S42]

Build-time C/C++ optimizations can improve the surrounding native code and pipeline generator. They do not automatically optimize machine instructions subsequently emitted by AsmJit.

### 20.4 Native compiler variants

Goldberry requests a Release build. Its inspected core configuration does not explicitly turn on LTO/IPO or native PGO. Upstream Blend2D already supplies optimization and SIMD-related flags, including its own Release optimization setting. Capture actual compiler/linker commands rather than treating “Release” as one universal flag set. [N18][N19][N26]

Proposed order:

1. Capture the unchanged release artifact and effective commands.
2. Test supported LTO/IPO for the relevant dependency targets and final library.
3. Compare optimization levels for measured C/C++ hotspots.
4. Test native compiler PGO with representative training and held-out scenes.
5. Consider CPU-baseline variants only when portability and measured value justify them.

ThinLTO must be enabled across the participating compile/link flow; setting a property only on the small final shim does not retroactively optimize prebuilt dependencies. [F10]

Native PGO has its own instrument/train/merge/rebuild process. Train by exercising the instrumented native libraries through real Goldberry workloads, then measure the final uninstrumented build. Include first-use, text, scrolling, resize, damage, and effects according to the intended applications. [F11]

Preserve the explicit export list, HarfBuzz symbol isolation, ABI/layout probes, and static-archive link/run checks. LTO object formats and archiver/linker requirements must match the downstream distribution contract. [N18][N25][N29][N30]

Do not apply `-march=native` to a portable distribution by default. Do not enable broad fast-math transformations without verifying native layout/raster semantics; Yoga uses NaN as an undefined-size sentinel, and geometry/validation depends on meaningful floating-point behavior. [N33][N19]

### 20.5 Java and C/C++ optimization are separate axes

| Java/GraalVM build | Native library build | Question |
| --- | --- | --- |
| Baseline | Baseline | Reference |
| Optimized/PGO where available | Baseline | Java and interop-side contribution |
| Baseline | Native LTO/PGO candidate | Native-library contribution |
| Optimized/PGO where available | Native candidate | Combined effect and interactions |

A Native Image profile does not rebuild the precompiled native shared library. Native compiler profiles do not train the Java compiler. Static linking alone does not establish cross-language inlining through FFM.

Verify the selected GraalVM distribution: the current PGO documentation excludes Community Edition. The current FFM documentation also excludes its LLVM backend, so switching the Native Image backend to LLVM is not a routine FFM optimization experiment. [F12][F02]

Separate packaging effects—extraction, loading, relocation, symbol resolution—from steady-state execution. Compare supported packaging modes using identical native code when isolating startup effects.

### 20.6 GPU transfer, buffer ownership, and hidden waits

The optional compositor already supports damage uploads and painting into mapped transfer memory. `MappedRaster.lend` completes pending copies before returning the pixels for another paint; a previous frame's GPU wait can therefore appear during acquisition of the next frame's target. [N15][N16]

Compare the current staged and in-place paths before implementing a ring. Extend `UploadPathProbe`, which already reports paint/upload distributions and transferred bytes. Its existing gates are policy, not proof that every driver passes. [N17]

For a double/triple-buffer experiment, account for:

- Fence wait removed or moved.
- Extra native/GPU memory.
- CPU painting speed in the chosen memory.
- Age of the retained pixels in each buffer.
- Copying unchanged pixels or replaying accumulated damage.
- Queue depth and input-to-present latency.
- Resize, scale, device loss, and fallback behavior.

When SDL actually cycles a resource, its subsequent contents must be treated as undefined until rewritten, including the entire texture when only part was named. Requesting cycling is not proof that renaming occurred on a particular call. A partial-damage implementation must not assume untouched pixels survive; preserve or reconstruct the correct content explicitly. [F13]

Retain the existing backend alignment handling and verify transfer layouts; SDL documents alignment constraints that can affect transfer behavior. [F14]

“Fewer CPU copies” is one metric. Choose by complete-frame latency, CPU cost, memory, and correctness.

## 21. Native measurement protocol

This workstream inherits Sections 8, 11, 12, and 15.

### 21.1 Extend the environment manifest

Add:

| Field | Detail |
| --- | --- |
| Native artifacts | Exact paths/identities, hashes, ABI version, dependency pins, packaging mode |
| Native toolchain | Compiler, linker, archiver, CMake/generator versions |
| Effective build | Compile/link commands, selected optimization levels, LTO/PGO state, profile identity |
| CPU code paths | Portable baseline, compiled variants, detected features, runtime JIT availability |
| Native scheduling | Requested/actual workers, other active windows and significant background pools |
| GPU data flow | Staged/in-place path, transfer/texture buffers, alignment, damage strategy, queue depth |
| Callback mode | Instance/static dispatcher, generic/direct upcall, registry strategy |
| Downcall mode | Descriptor, relevant linker options, ordinary/critical selection |
| Memory policy | Scratch capacities, prepared glyph budget, path/context retention, eviction |
| Warm state | Java compilation, native library load, font/cache state, Blend2D pipeline state |

### 21.2 Native and crossing counters

| Family | Useful counters |
| --- | --- |
| Downcalls | Calls by operation family; fixed scalar getters versus large operations |
| Upcalls | Invocation count, callback rebindings, dispatch mode, failure count |
| Memory | Arenas, allocations, native capacity/high-water values, copied bytes, copy reasons |
| Text | Shaping cache misses, characters shaped, glyphs staged, prepared-run hits/evictions |
| Yoga | Passes, changed nodes, result reads, setters actually sent, skipped subtrees |
| Paint | Commands, state changes, path segments, context/image/path creation, layer reuse |
| Native workers | Work submitted, completion time, runnable/blocked CPU observations |
| Native JIT | Pipeline creation count/time where observable, warm reuse, executable bytes |
| GPU | Damage area, uploaded bytes, map/acquire wait, copy completion, queue depth |

Prefer low-overhead counters and coarse phase clocks. Fine-grained tracing belongs in separate diagnostic runs. Native allocation and JIT memory may not be visible in Java heap statistics; report native/RSS data as well.

Measure callback time as a nested span inside layout. Measure native drawing completion separately from submission. Do not count either twice in the frame total.

### 21.3 Existing harnesses to extend

- `DowncallBenchmark` for binding shape and constant-handle regressions. [N22]
- `PaintBenchmark` for drawing and worker variants. [N31]
- `TextBenchmark` for text preparation/layout work. [N32]
- `UploadPathProbe` and its cost helpers for staged/in-place GPU comparisons. [N17]

Use a native-only control only to answer a precise mechanism question. Prevent dead-code elimination, use the same operations/data, and inspect what the native compiler eliminated or inlined. A C loop optimized into one expression is not a fair comparison with many observable FFM calls.

### 21.4 Additional workloads

| ID | Workload | Main distinction |
| --- | --- | --- |
| W17 | Redraw unchanged cached text at varying glyph counts | Repeated staging versus shaping |
| W18 | Typing/log updates with short and long paragraphs | Input scratch, output copying, cache churn |
| W19 | Text in Latin, Cyrillic, Arabic, Indic, CJK, and emoji/fallback cases | Shaping, clusters, color glyphs, mixed paths |
| W20 | Clean layout versus sparse and broad layout changes | Result traffic and callback execution |
| W21 | Identical ordered paint sequences using direct calls and one batch | Boundary savings versus encoding/replay |
| W22 | Full/small damage with multiple windows and background CPU load | Worker contention and policy |
| W23 | First encounter versus repeated raster pipeline signatures | Native JIT first-use cost |
| W24 | Staged/in-place/ring transfer under sparse damage and resize | Acquisition waits, preservation, memory, latency |
| W25 | Representative macOS pointer/drag/window interaction | Whether ObjC dynamic dispatch is consequential |

Run a small screening set on the reference machine, then the surviving candidates on the deployment targets. Include lower-core/older machines if they are part of the actual support contract.

## 22. Native experiment register

All additional experiments are **planned**. The source audit established opportunities, not measured improvements.

| ID | Experiment | Primary gate |
| --- | --- | --- |
| E13 | Boundary/copy/wait census and binding regression baseline | Reliable attribution |
| E14 | Critical leaf downcalls with option-aware metadata | Contract eligibility and application benefit |
| E15 | Static Yoga dispatcher and direct upcalls | Net gain after lookup and lifecycle cost |
| E16 | Text scratch and shaping-output ownership | Fewer allocations/copies on cache misses |
| E17 | Prepared native glyph runs | Redraw savings repay preparation/memory |
| E18 | Incremental/batched Yoga result and style traffic | Equivalent layout/ink with less total work |
| E19 | Narrow paint-command batch | Full-frame benefit after encoding/replay |
| E20 | Cross-frame native scratch/path/context reuse | Lower cost without stale resources or extra copies |
| E21 | Damage-aware native worker policy | Better completion/tail latency under load |
| E22 | Native optimization/LTO/PGO variants | Reproducible native benefit and compatible artifacts |
| E23 | Blend2D runtime diagnostics and targeted prewarm | Useful first-use improvement with bounded cost |
| E24 | GPU data-flow and buffering variants | Complete-frame improvement with valid retained pixels |
| E25 | Typed macOS bridges and aggregate decoding | Relevant measured platform interaction gain |

### E13 — Boundary/copy/wait census

Extend E00/E01 with the native manifest, counters, and timing boundaries above. Preserve the current constant-handle implementation as the control.

Collect cached/uncached text, unchanged/dirty layout, small/full damage, and first-use/warm runs. Separate acquisition, submission, completion, and presentation. Establish which operation families are numerous and which consume the critical path.

**Exit:** a ranked cost map with instrumentation overhead. Stop speculative boundary optimization when native work or waiting dominates the targeted call.

### E14 — Audited critical downcalls

Compare an ordinary trivial control with a critical control, then a very small audited production subset. Keep all input-sized, callback-capable, allocating, and blocking operations outside that subset.

Extend descriptor-plus-options registration and Native Image metadata together. Exercise worst permitted inputs and GC pressure. Verify each selected native implementation and target.

**Exit:** measured benefit on the real workload and a maintainable allowlist. Retain ordinary calls if the gain is below the practical threshold.

### E15 — Yoga direct-upcall path

Compare existing callbacks, a static dispatcher with generic upcalls, and the same dispatcher with direct registration. Include actual text measurement, a cheap synthetic measure control, and a layout workload with few callbacks.

Measure lookup, allocation, callback creation/rebinding, invocation cost, layout latency, and retained registrations. Validate native ABI result handling, failures, reentrancy, destruction, and node address reuse.

Confirm that the direct-upcall arm selects the intended optimized registration and that callback thread ownership matches the registry design.

**Exit:** a net improvement attributable to the intended mechanism on supported native toolchains. Keep the existing JVM path when it performs better or is simpler.

### E16 — Text scratch and output-copy reduction

Test reusable UTF-16 scratch and glyph-array ownership changes separately before combining them. Use W18/W19 and cached-text controls.

Measure encoding/copy time, native/Java allocations, peak retained capacity, shaping time, and interaction tails. Preserve complete context, cluster indices, fallback, and durable output after buffer reset.

**Exit:** lower relevant cost without unbounded retention or changed text behavior. A shaping helper that fuses native calls is an additional variant only if E13 shows meaningful remaining crossings.

### E17 — Prepared native glyph runs

Prepare owned native glyph data once for hot cached runs and draw line ranges through descriptors. Compare with the existing reusable staging buffer.

Measure first preparation, redraw cost, draw-to-completion time, retained bytes, cache churn, and eviction. Include scale changes, wrapping, partial ranges, and supported color-glyph behavior.

**Exit:** repayment within observed redraw lifetimes. Keep one-off/short runs on the existing path when caching does not pay.

### E18 — Yoga result/update traffic

Compare earlier safe subtree reuse, one fixed rectangle snapshot, and a changed-node batch. Test changed setters only after current Java guards.

Report calls, bytes, allocations, layout passes, callback count, settlement time, and whole-frame effects. Include parent-constraint changes, text changes, container second passes, scroll transforms, shadows, and decorations.

Include changed-node discovery, `HasNewLayout` queries, and flag clearing in the cost. A per-node discovery crossing can consume the saving expected from batching. Validate when each flag is consumed and cleared.

**Exit:** identical geometry and ink/damage behavior with a material reduction in targeted work. Avoid a private-struct-layout dependency.

### E19 — Narrow paint batch

Implement a small internal command subset with a direct-call fallback. Preserve order and resource semantics.

Measure command recording, byte size, native decoding, call count, native preparation, worker completion, and full-frame latency. Compare initial recording and repeated replay separately. Include translucent overlap, clips, transforms, opacity groups, and invalid input/error handling.

**Exit:** practical application benefit after all batch costs. Defer a general rendering protocol if a few fused helpers or existing raster layers solve the problem.

### E20 — Native resource reuse

Count resources first; prototype reuse only for the identified recurring allocations. Start with scratch/path pools before a persistent context if that is the simpler ownership change.

Include resize, target-address change, unmapping, failed frame creation, asynchronous work, and multiple windows. Measure allocation savings, copy-on-write, high-water native memory, completion, and cleanup.

**Exit:** improved latency/CPU with bounded lifetime and memory. Reject reuse that retains invalid targets or causes hidden copies larger than the saved work.

### E21 — Worker policy

Compare the current auto policy with fixed counts and a proposed work-aware policy. Use sparse/full damage and contention workloads.

Measure completed raster time, p95/p99 frame intervals, CPU work, thread wakeups where available, and concurrent application responsiveness. Confirm that scheduling changes do not simply move work into another unmeasured interval.

**Exit:** repeatable improvement across the stated application/device class. Keep fixed/manual overrides for diagnosis.

### E22 — Native builds

Capture effective flags and artifacts. Test LTO/IPO, selected optimization levels, and native PGO as controlled variants. Validate participating dependency targets, not only the final shim.

Train PGO on representative scenes and use held-out scenes for evaluation. Report CPU/latency, startup, library size, build time, profile coverage, and toolchain compatibility.

**Exit:** useful measured improvement with export/ABI/layout, text/pixel correctness, portable CPU, and downstream archive checks passing. Keep Java Native Image optimization as a separate axis.

### E23 — Native pipeline first use

Expose correct Blend2D runtime information and identify costly first-use signatures. Compare no prewarm with a small targeted warmup, including startup and memory.

Run cold/no-prewarm and targeted-prewarm arms in separate fresh processes. Record pipeline counts before and after; a new context or window does not reset the default process-wide pipeline cache. [N20][N27]

Measure pipeline count, executable memory, first interaction, and warm steady state. Verify supported CPU dispatch and signed-distribution behavior.

**Exit:** first-use improvement that justifies its cost. Do not create all possible pipelines or attribute ordinary native pipeline caching to the new KDL/CSS JIT.

### E24 — GPU flow and buffering

Extend the existing staged/in-place probe with acquisition waits and complete frames. Introduce a ring variant only after a measurable buffer-reuse wait is found.

Define how every buffer obtains correct unchanged pixels. Track accumulated damage, fences, queue depth, bytes, retained memory, CPU raster speed, and input latency.

Track CPU transfer-buffer and destination-texture content generations separately. Each reused resource needs the changes since its own last valid generation; current-frame damage alone is insufficient for an older backing. Fully initialize newly created or resized targets.

**Exit:** a complete-frame benefit on the stated backend/hardware. Reject a lower upload timer that increases another wait or presents stale/undefined pixels.

### E25 — Platform bridge specialization

On macOS, profile the actual message shapes used during important interactions. Compare a narrow typed constant-handle path and immediate aggregate decoding with the existing generic bridge.

Preserve Objective-C ABI shapes, autorelease/lifetime behavior, callbacks, and cold-shape fallback. Report allocation and interaction latency rather than only a synthetic message rate.

**Exit:** a relevant platform benefit. Stop early if these calls are too rare to affect the user outcome.

## 23. Native workstream milestones and acceptance additions

### N0 — Establish the native baseline

- [ ] Pin artifacts, dependency revisions, effective build flags, and runtime paths.
- [ ] Reuse existing benchmark/probe entry points.
- [ ] Add inexpensive call/copy/resource counters.
- [ ] Separate acquisition, native submission, completion, upload, and present.
- [ ] Distinguish Java, native-library, and Blend2D pipeline warmup.
- [ ] Complete E13 and choose the first measured targets.

### N1 — Small changes with isolated mechanisms

- [ ] E16: one scratch/ownership experiment.
- [ ] E17: prepared glyph data for a bounded hot-run subset.
- [ ] E18: a fixed Yoga snapshot or earlier valid reuse.
- [ ] E15: callback dispatcher/direct-upcall comparison where callbacks matter.
- [ ] E14 only for audited tiny calls.
- [ ] Retain negative results and select useful candidates independently.

These tasks can proceed alongside the earlier AOT resource work. They do not require a KDL/CSS JIT.

### N2 — Native execution and transfer

- [ ] E20/E21: resource reuse and worker completion.
- [ ] E23: native pipeline diagnostics and first-use policy.
- [ ] E24: acquisition/transfer behavior on actual GPUs.
- [ ] E19 only where the boundary census supports a paint batch.

### N3 — Build and platform decisions

- [ ] E22: compatible native build variants and held-out validation.
- [ ] E25 if macOS interaction profiles justify it.
- [ ] Validate surviving changes on supported runtime/OS/CPU combinations.
- [ ] Publish measured defaults, fallback paths, footprint, and remaining limits.

### Additional acceptance rules

A change must preserve the existing semantic gates and also:

- Match C prototypes, size/alignment, calling convention, and foreign metadata.
- Keep callbacks/results/arenas alive until their last actual use.
- Preserve deferred callback exceptions and correct cleanup after failures.
- Preserve layout, text clusters, caret/selection, glyph placement, clipping, and alpha behavior.
- Preserve asynchronous rendering and GPU ownership/fence rules.
- Keep native scratch, caches, code memory, and registries bounded.
- Maintain export/ABI checks and claimed static/shared packaging compatibility.
- Improve the declared real workload after preparation, copying, waiting, and memory costs are included.

Do not remove ownership checks or correctness validation simply to make a microbenchmark faster. If a private trusted path is useful, validate its invariants at a defined boundary and keep the public contract intact.


## 24. Primary sources and evidence provenance

Goldberry code links below are pinned to the inspected revision. Documentation and upstream development links describe the reviewed capabilities but can change; record exact versions and, where relevant, source commits when executing an experiment. Runtime availability on a particular target requires the capability probe in E10.

### Goldberry implementation and documentation

| Reference | Source |
| --- | --- |
| [S01] | KDL resource parser |
| [S02] | KDL inflater and factory registry |
| [S03] | KDL node representation |
| [S04] | Stylesheet representation and resource/import loading |
| [S05] | Cascade/style resolver and preparation |
| [S06] | CSS declarations |
| [S07] | Computed-style conversion |
| [S08] | Element style cache and lifecycle |
| [S09] | Built-in control stylesheet loading |
| [S10] | Theme loading |
| [S11] | Inflatable catalogue and wiring capture |
| [S12] | Selector matching semantics |
| [S13] | Ahead-of-time binding documentation |
| [S14] | Markup guide and language responsibilities |
| [S15] | Architecture and UI trees |
| [S16] | Window paint/presentation timing |
| [S17] | Frame sequence and pass accounting |
| [S18] | Frame stages |
| [S19] | Frame ring statistics |
| [S20] | Frame pacing and missed-interval accounting |
| [S21] | HUD reading/formatting |
| [S22] | Frame trace counters |
| [S23] | Widget renderer and text counter reporting |
| [S24] | Measuring performance |
| [S25] | Frame pipeline documentation |
| [S41] | Native build documentation |
| [S43] | User-supplied showcase screenshot |

### Runtime, compiler, and prior-art sources

| Reference | Source |
| --- | --- |
| [S26] | Native Image basics and image heap |
| [S27] | Specifying class initialization |
| [S28] | Native Image class-initialization behavior |
| [S29] | Java 25 Class-File API |
| [S30] | MethodHandles.Lookup class-definition APIs |
| [S31] | GraalVM development documentation: runtime class loading |
| [S32] | Upstream runtime-class-loading guide, including Ristretto |
| [S33] | GraalVM team's 25.1 announcement |
| [S34] | Truffle host optimization and native host/guest execution |
| [S35] | Embedding Truffle languages |
| [S36] | Native Image FFM interoperability |
| [S37] | WebKit CSS selector JIT design |
| [S38] | WebKit current selector compiler source |
| [S39] | Qt QML/Qt Quick compiler technology |
| [S40] | Qt QML disk-cache behavior |
| [S42] | Apple executable-memory/JIT entitlement documentation |


### Native/FFM extension: pinned implementation sources

Goldberry native references use the separate audit revision `1b645898d92177f93eabfa8d326aa132e4512c25`. Blend2D implementation references use the dependency revision pinned by that build.

| Reference | Source |
| --- | --- |
| [N01] | Downcall holders and descriptor registry |
| [N02] | Native Image binding initialization |
| [N03] | Foreign metadata generation |
| [N04] | Blend2D context and scratch ownership |
| [N05] | Paragraph cache |
| [N06] | HarfBuzz input and shaping-buffer lifecycle |
| [N07] | Font shaping and explicit result copies |
| [N08] | Per-draw glyph staging |
| [N09] | Native glyph-buffer storage |
| [N10] | Yoga calls and four-field layout read |
| [N11] | Render-object update and settlement |
| [N12] | Frame resources and completion |
| [N13] | Existing raster worker policy |
| [N14] | Retained render tree and damage |
| [N15] | Mapped-raster reuse and pending-copy waits |
| [N16] | GPU compositor upload path |
| [N17] | Existing upload-path probe |
| [N18] | Native dependency build, exports, and packaging |
| [N19] | Pinned Blend2D build flags and JIT selection |
| [N20] | Pinned Blend2D pipeline generation and cache |
| [N21] | Dependency pins |
| [N22] | Existing downcall benchmark |
| [N23] | Yoga measurement upcall |
| [N24] | Objective-C dynamic message bridge |
| [N25] | Native helpers and encoded Markdown events |
| [N26] | Gradle native build configuration |
| [N27] | Pinned Blend2D runtime information |
| [N28] | Java Blend2D runtime-query wrapper |
| [N29] | Static archive build |
| [N30] | Native archive merge |
| [N31] | Existing paint/worker benchmark |
| [N32] | Existing text/measurement benchmark |
| [N33] | Yoga node API and undefined-size semantics |

### Native/FFM extension: primary API and toolchain sources

| Reference | Source |
| --- | --- |
| [F01] | Java 25 critical-call and heap-access contract |
| [F02] | GraalVM FFM metadata, direct upcalls, and target/backend support |
| [F03] | GraalVM ForeignAccess registration API |
| [F04] | Java 25 arena lifetime |
| [F05] | Java 25 allocation strategies |
| [F06] | HarfBuzz buffer API |
| [F07] | Blend2D externally shaped glyph runs |
| [F08] | Yoga incremental layout |
| [F09] | Blend2D asynchronous rendering and resource lifetime |
| [F10] | Clang ThinLTO |
| [F11] | Clang optimization and PGO manual |
| [F12] | Native Image PGO |
| [F13] | SDL_GPU cycling and resource semantics |
| [F14] | SDL GPU texture-transfer layout |

[S01]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/kdl/KdlParser.java
[S02]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/kdl/KdlInflater.java
[S03]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/kdl/KdlNode.java
[S04]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/css/Stylesheet.java
[S05]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/css/cascade/StyleResolver.java
[S06]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/css/Declaration.java
[S07]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/css/ComputedStyle.java
[S08]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/widget/Element.java
[S09]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/widgets/src/main/java/dev/goldberry/widgets/Controls.java
[S10]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/css/Theme.java
[S11]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/widgets/src/main/java/dev/goldberry/widgets/markup/Inflatable.java
[S12]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/css/select/SelectorMatcher.java
[S13]: https://goldberry.dev/docs/ahead-of-time-binding.html
[S14]: https://goldberry.dev/docs/guide/markup.html
[S15]: https://goldberry.dev/docs/overview/architecture.html
[S16]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/Window.java
[S17]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/frame/FrameSequence.java
[S18]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/stats/FrameStage.java
[S19]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/stats/FrameRing.java
[S20]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/render/backend/sdl3/pacing/FramePacer.java
[S21]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/widgets/src/main/java/dev/goldberry/widgets/overlay/hud/Reading.java
[S22]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/widget/FrameTrace.java
[S23]: https://github.com/DigitalSmile/goldberry/blob/0d880dbd0ea9895d105a01d807cb96a3fbe2c079/core/src/main/java/dev/goldberry/widget/WidgetRenderer.java
[S24]: https://goldberry.dev/docs/performance/measuring.html
[S25]: https://goldberry.dev/docs/performance/frames.html
[S26]: https://www.graalvm.org/latest/reference-manual/native-image/basics/
[S27]: https://www.graalvm.org/latest/reference-manual/native-image/guides/specify-class-initialization/
[S28]: https://www.graalvm.org/latest/reference-manual/native-image/optimizations-and-performance/ClassInitialization/
[S29]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/classfile/ClassFile.html
[S30]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/invoke/MethodHandles.Lookup.html
[S31]: https://www.graalvm.org/dev/reference-manual/native-image/runtime-class-loading/
[S32]: https://github.com/oracle/graal/blob/master/substratevm/docs/runtime-class-loading.md
[S33]: https://medium.com/graalvm/graalvm-25-1-is-here-13829606982e
[S34]: https://www.graalvm.org/dev/graalvm-as-a-platform/language-implementation-framework/HostOptimization/
[S35]: https://www.graalvm.org/dev/reference-manual/embed-languages/
[S36]: https://www.graalvm.org/latest/reference-manual/native-image/native-code-interoperability/ffm-api/
[S37]: https://webkit.org/blog/3271/webkit-css-selector-jit-compiler/
[S38]: https://github.com/WebKit/WebKit/blob/main/Source/WebCore/cssjit/SelectorCompiler.cpp
[S39]: https://doc.qt.io/qt-6/qtqml-qtquick-compiler-tech.html
[S40]: https://doc.qt.io/qt-6/qmldiskcache.html
[S41]: https://goldberry.dev/docs/native.html
[S42]: https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.security.cs.allow-jit.md
[S43]: https://chatgpt.com/library?file_id=libfile_fde3_f-4f2621c60a9081919ac8dcd8a73bba66_981bd2f5bb108191b1ef725c49eda966&account_id=personal
[N01]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/java/dev/goldberry/natives/Downcalls.java
[N02]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/resources/META-INF/native-image/dev.goldberry/goldberry-natives/native-image.properties
[N03]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/java/dev/goldberry/natives/metadata/ForeignMetadata.java
[N04]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/java/dev/goldberry/natives/blend2d/BlendContext.java
[N05]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/core/src/main/java/dev/goldberry/text/ParagraphCache.java
[N06]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/java/dev/goldberry/natives/harfbuzz/ShapingBuffer.java
[N07]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/core/src/main/java/dev/goldberry/text/font/Font.java
[N08]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/core/src/main/java/dev/goldberry/paint/GlyphPen.java
[N09]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/java/dev/goldberry/natives/blend2d/BlendGlyphBuffer.java
[N10]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/java/dev/goldberry/natives/yoga/Yoga.java
[N11]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/core/src/main/java/dev/goldberry/paint/tree/RenderObject.java
[N12]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/core/src/main/java/dev/goldberry/paint/Frame.java
[N13]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/core/src/main/java/dev/goldberry/paint/PaintThreads.java
[N14]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/core/src/main/java/dev/goldberry/paint/tree/RenderTree.java
[N15]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/optional/gpu/src/main/java/dev/goldberry/gpu/render/mapped/MappedRaster.java
[N16]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/optional/gpu/src/main/java/dev/goldberry/gpu/composite/SdlCompositedWindow.java
[N17]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/optional/gpu/src/benchmark/java/dev/goldberry/gpu/render/staging/UploadPathProbe.java
[N18]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/cmake/CMakeLists.txt
[N19]: https://github.com/blend2d/blend2d/blob/58ca9460b4138af6e793184682e9324e0a8053b2/CMakeLists.txt
[N20]: https://github.com/blend2d/blend2d/blob/58ca9460b4138af6e793184682e9324e0a8053b2/blend2d/pipeline/jit/pipegenruntime.cpp
[N21]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/gradle/libs.versions.toml
[N22]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/benchmark/java/dev/goldberry/natives/DowncallBenchmark.java
[N23]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/java/dev/goldberry/natives/yoga/MeasureCallback.java
[N24]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/java/dev/goldberry/natives/desktop/macos/ObjC.java
[N25]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/cmake/goldberry_shim.c
[N26]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/build.gradle
[N27]: https://github.com/blend2d/blend2d/blob/58ca9460b4138af6e793184682e9324e0a8053b2/blend2d/core/runtime.cpp
[N28]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/java/dev/goldberry/natives/blend2d/runtime/Blend2dRuntime.java
[N29]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/cmake/static_archive.cmake
[N30]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/cmake/merge_archive.cmake
[N31]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/core/src/benchmark/java/dev/goldberry/paint/PaintBenchmark.java
[N32]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/core/src/benchmark/java/dev/goldberry/text/TextBenchmark.java
[N33]: https://github.com/DigitalSmile/goldberry/blob/1b645898d92177f93eabfa8d326aa132e4512c25/native/libgoldberry/src/main/java/dev/goldberry/natives/yoga/YogaNode.java
[F01]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/foreign/Linker.Option.html
[F02]: https://www.graalvm.org/latest/reference-manual/native-image/native-code-interoperability/ffm-api/
[F03]: https://www.graalvm.org/sdk/javadoc/org/graalvm/nativeimage/dynamicaccess/ForeignAccess.html
[F04]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/foreign/Arena.html
[F05]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/foreign/SegmentAllocator.html
[F06]: https://harfbuzz.github.io/harfbuzz-hb-buffer.html
[F07]: https://blend2d.com/doc/structBLGlyphRun.html
[F08]: https://www.yogalayout.dev/docs/advanced/incremental-layout
[F09]: https://blend2d.com/doc/multithreaded-rendering.html
[F10]: https://clang.llvm.org/docs/ThinLTO.html
[F11]: https://clang.llvm.org/docs/UsersManual.html
[F12]: https://www.graalvm.org/latest/reference-manual/native-image/optimizations-and-performance/PGO/
[F13]: https://wiki.libsdl.org/SDL3/CategoryGPU
[F14]: https://wiki.libsdl.org/SDL3/SDL_GPUTextureTransferInfo



