# Goldberry Kotlin Support — Implementation Plan

**Prepared:** 14 December 2026.\
**Status:** Proposed implementation plan. Source and documentation review completed; no Kotlin integration, compilation, benchmark, or Native Image execution was performed for this document.\
**Scope:** Both Kotlin application logic with KDL/CSS and an optional, idiomatic Kotlin UI DSL, with shared bindings, build integration, testing, and native deployment.\
**Source baseline:** Goldberry development commit `a823be98c4e33a923db04ed56c55e77e7c494f88`, dated 13 December 2026. The inspected status distinguishes stable `2026.3` from development `2026.4-SNAPSHOT`. Public documentation and current source are identified separately below. [G01]\
**Suggested repository destination:** `docs/kotlin-support-implementation-plan.md`. This standalone plan does not change the repository or the existing performance and application-plugin plans.

All new APIs, module names, task designs, estimates, and acceptance budgets below are proposals unless explicitly marked as existing. Code samples illustrate the intended contract; they are not presented as tested examples against the current release.

**Reading map:** [product decision](#1-product-decision) · [Kotlin with KDL](#4-workstream-a--kotlin-application-logic-with-kdlcss) · [weaving](#5-binding-and-bytecode-weaving) · [Gradle](#6-gradle-integration-and-output-ownership) · [Kotlin DSL](#7-workstream-b--kotlin-ui-dsl) · [coroutines](#10-optional-coroutines-and-flow-integration) · [milestones](#14-milestones-and-work-packages) · [sources](#18-source-register).

## 1. Product decision

Support Kotlin/JVM as an application language while keeping Goldberry's engine in Java. Deliver two complementary workflows:

1. **Kotlin + KDL + CSS:** Kotlin owns models, actions, services, and custom components; KDL describes the interface; CSS controls appearance.
2. **Kotlin DSL + CSS:** Kotlin describes the interface with typed builder functions and callbacks; the resulting objects are ordinary Goldberry widgets; CSS remains the styling system.

Both use the existing element lifecycle, reconciliation, binding rules, layout, text, rendering, native boundary, and testing facilities. Basic Kotlin/Java interoperability is the foundation; the DSL and coroutine integrations are optional conveniences.

### 1.1 What an application developer should be able to choose

| Workflow | Application logic | UI structure | Styling | Required Kotlin addition |
| --- | --- | --- | --- | --- |
| Existing Java with markup | Java | KDL | CSS | None |
| Kotlin with markup | Kotlin | KDL | CSS | Kotlin compiler/stdlib and tested weaving integration |
| Existing programmatic Java | Java | Java widgets | CSS | None |
| Kotlin DSL | Kotlin or Java | Kotlin functions constructing widgets | CSS | Optional `goldberry-kotlin` |
| Mixed application | Java and Kotlin | Any supported combination | Shared CSS | Only the optional libraries actually used |

An application should be able to introduce a Kotlin model without rewriting its KDL, or introduce a Kotlin component inside an otherwise Java application. A Java-only application's runtime dependency graph must remain free of Kotlin and coroutines unless the application deliberately depends on them.

### 1.2 Decisions to carry through implementation

- Use **Kotlin/JVM**, including when producing a native executable through GraalVM. Kotlin/Native and a second native interop layer are outside this plan.
- Keep views reading `Observable` values and reporting changes through actions. Preserve one-way data flow.
- Define structural reactivity explicitly. Running an ordinary Kotlin builder does not establish dependency tracking.
- Reuse existing widget and element contracts. Temporary builder objects must not become another persistent UI tree.
- Use the existing Class-File API weaver, extended for Kotlin output and mixed-language analysis.
- Keep coroutines, reflection-heavy conveniences, and advanced reactive features optional.
- Start without a custom Kotlin compiler plugin. Generate ordinary Kotlin source where generation is useful.
- Share a widget descriptor format with the IDE and KDL compilation work; recognize that the complete descriptor format still needs to be built.
- Validate JVM execution and GraalVM execution as separate release gates.
- Treat performance as a measurement obligation, with equivalent Java and Kotlin workloads.

## 2. Verified starting point and corrections to the initial proposal

The feasibility assessment remains positive. The source review identifies specific work that must precede a claim of first-class support.

| Area | Verified starting point | Consequence |
| --- | --- | --- |
| Widget extension | `Widget`, `Widget.Stateless`, `Widget.Stateful`, and `Widget.Leaf` are public, unsealed interfaces. [G02] | Kotlin can target the current extension boundary; a new widget hierarchy is unnecessary. |
| Annotations | `Bind` targets fields; `Action` targets methods. [G03][G04] | Use explicit `@field:Bind` and ordinary instance action methods in the initial Kotlin subset. |
| Binding direction | Widgets receive read-only values; controls report input through actions. [G05] | A slider needs an observable value and a change callback. A property reference alone is insufficient. |
| Notification modes | Unwoven models use refresh sweeps; woven models notify from rewritten writes. [G06] | Test semantic agreement at defined refresh boundaries, without pretending timing is identical. |
| Gradle integration | The current weaving plugin selects Java compile tasks and their destination directories. [G07] | Kotlin output must be discovered and scheduled explicitly. |
| Multi-root weaving | `WeaverMain` accepts several roots but analyzes each separately. [G08] | Adding a Kotlin directory to the command line does not solve cross-root analysis. |
| Development native-build path | The application plugin already stages a separate model-woven application JAR. Its single staging directory combines the JAR's classes. [G14] | Reuse this path; the direct class-directory/catalog path still needs mixed-language integration. |
| Development application plugin | It owns native build tasks and uses its Goldberry extension; its application marker is documented as pending publication. [G15][G16] | Qualify against staged development artifacts and do not confuse it with the older Native Build Tools proposal. |
| Catalog information | `WidgetCatalog` registers factories; it is not a complete typed property/event schema. [G09] | Typed DSL generation needs a descriptor work package. |
| Observable state | `Property` has equality-based notifications, UI-thread confinement, and no automatic dependency graph. Subscription does not emit the initial value. [G10] | Define delegate, Flow, initial-value, and cleanup behavior explicitly. |
| UI scheduling | `Goldberry.ui()` and `Goldberry.isUiThread()` exist. [G11] | Coroutine integration can use the current event loop. |
| Factory discovery | A markup factory must have the exact public static JVM signature returning `Widget`. [G12] | A Kotlin companion factory needs `@JvmStatic` and an explicit `Widget` return type. |

`@JvmRecord` is an optional representation for immutable Kotlin widgets, not a requirement for language support. A regular Kotlin data class is not a Java record. Record conversion changes accessor ABI and must be deliberate. [K01]

## 3. Architecture and module boundaries

```mermaid
flowchart TD
    A["Java or Kotlin models"] --> B["Bindings and actions"]
    C["KDL resources"] --> D["Inflater or compiled view"]
    E["Kotlin DSL"] --> F["Goldberry widgets"]
    D --> F
    B --> F
    F --> G["Elements and reconciliation"]
    H["CSS"] --> I["Style, layout and rendering"]
    G --> I
    I --> J["Java native facade"]
    J --> K["JVM deployment"]
    J --> L["GraalVM executable"]
```

This is a responsibility diagram, not a proposed replacement for the current runtime. JVM and Native Image execute the same application contracts.

### 3.1 Proposed artifacts

| Artifact or component | Contents | Dependency boundary |
| --- | --- | --- |
| `goldberry-kotlin` | DSL scopes, selected factories, Java interop helpers, explicit state adapters | Kotlin stdlib and the relevant Goldberry core/widgets APIs |
| `goldberry-kotlin-coroutines` | Dispatcher, owner scopes, Flow adapters, async action helpers | Base Kotlin support plus `kotlinx-coroutines-core` |
| `goldberry-kotlin-test` | Kotlin helpers for existing headless, semantic, input, and clock facilities | Test dependencies only |
| Internal DSL generator | Descriptor validation and deterministic `.kt` generation | Build-time only; not an application dependency |
| Shared widget descriptors | Types, defaults, child roles, events, factory mappings, source ownership | Shared tooling contract, reused by other planned tooling |
| Existing weaving plugin/weaver | Kotlin output discovery and coherent bytecode transformation | Existing `dev.goldberry.weave` integration; no parallel Kotlin weaver |

Physical paths should follow the development tree's optional/tooling conventions. The currently inspected weaving projects are `:native:weaver` and `:native:gradle-plugin`; do not copy older flat paths from the public architecture page. [G01][G07]

Keep optional content extensions in the corresponding optional Kotlin integration or extension package. The base Kotlin DSL must not cause an application to load media, web, GPU, or other optional native dependencies merely because those widgets exist in Goldberry.

### 3.2 Core changes that may be justified

Prefer adapters at the existing public boundary. Small Java changes are reasonable when they improve the common contract: missing nullability annotations, lifecycle cleanup hooks, typed access to an existing observable, or deterministic dispatcher shutdown reporting. Do not add Kotlin-specific types to the Java core's public API.

Review the exported Java APIs for nullability and generic variance. Kotlin understands JSpecify annotations, so the existing Java API can provide meaningful null safety without runtime introspection. [K02]

## 4. Workstream A — Kotlin application logic with KDL/CSS

### 4.1 First supported programming subset

| Kotlin construct | Initial policy | Required evidence |
| --- | --- | --- |
| Instance `var` with a backing field | Supported target | Same binding value and updates in unwoven/woven modes |
| Explicit `@field:Bind` | Canonical syntax | Annotation is present on the intended JVM field |
| Public instance `@Action` method | Supported target | Existing argument validation and error messages remain meaningful |
| Private setter, mutated through an action | Supported target | Kotlin accessors/synthetic bridges remain valid |
| Nullable fields | Support where the existing value/widget contract permits null | No accidental forced non-null casts; parity with Java |
| Custom setter | Qualify with dedicated fixtures | Validation/normalization runs once; notifications follow actual writes |
| `val` containing an existing `Property<T>` | Qualify under the current special case | Correct registry exposure; no general final-field exemption |
| Replacing a collection value | Supported target | Reordering and equality semantics are documented |
| Mutating a collection in place | No implicit observation guarantee | Documentation and examples use replacements |
| Delegated property | Explicit adapter milestone | Do not annotate the delegate object as if it were the exposed value |
| Computed property without backing field | Separate derived-state API | No silently missing binding |
| `suspend` annotated action | Deferred | Normal action launches an owned coroutine initially |
| `@JvmOverloads` on an annotated action | Excluded until qualified | Generated methods must not accidentally claim the same action path |
| Static/top-level binding or action | Follow existing restrictions | Clear diagnostic, no accidental singleton special case |
| `lateinit`, value classes, inherited models | Excluded from initial advertised subset unless individually qualified | Bytecode fixture and documented outcome |

Kotlin's explicit annotation targets distinguish fields, getters, properties, and delegates. That distinction is part of the user-facing contract. [K03] Avoid requiring `@JvmField` as a blanket workaround: the integration should understand normal Kotlin properties.

### 4.2 Canonical starter example

**Proposed Kotlin compatibility fixture using the existing annotations:**

```kotlin
@Model
class PlaybackSettings {
    @field:Bind("player.volume")
    var volume: Double = 40.0
        private set

    @Action("player.set-volume")
    fun changeVolume(value: Double) {
        volume = value.coerceIn(0.0, 100.0)
    }

    @Action("player.reset-volume")
    fun resetVolume() {
        volume = 40.0
    }
}
```

```kdl
column class="settings" {
    text class="heading" "Playback"
    slider min=0 max=100 bind="player.volume" change="player.set-volume"
    button "Reset volume" press="player.reset-volume"
}
```

```css
.settings {
    padding: 24px;
    gap: 12px;
}

.heading {
    font-size: 24px;
    font-weight: bold;
}
```

The complete sample must include the real application implementation, model registration, resource loading, launch method, Gradle Wrapper, and native packaging instructions. The model is registered through the same application wiring used by Java. For a larger example, use a separate nested `@Actions` class with an explicit model constructor parameter and verify Kotlin's private-access bridges as an additional case. A Kotlin nested class does not implicitly capture its enclosing model. Use a method name such as `changeVolume` to avoid accidental collisions with generated property-accessor names.

Use action names and field paths exactly once in the model contract. The Kotlin integration must preserve the existing error for an unknown binding or action, including the originating KDL location where available.

### 4.3 Java interoperability tasks

Audit overload selection, Java SAM callbacks, generic observables, record accessors, nullable values, checked exceptions, and keyword collisions. Add narrowly useful extension functions where the Java API is awkward. Avoid generating several redundant overload families solely to imitate named arguments.

Test both directions: Kotlin consuming Java widgets/models, and Java consuming a published Kotlin model/component. Keep existing public Java method signatures and JPMS exports stable unless a deliberate API change is recorded.

## 5. Binding and bytecode weaving

### 5.1 Analyze a logical source set across all outputs

The first implementation task is a source-set analysis boundary, not a Kotlin-specific parser.

1. Obtain all compiler-owned class roots for the source set.
2. Build one inventory of owned classes, model fields, actions, inheritance relationships, nest/access relationships, and markup factories.
3. Resolve supporting types from the compile classpath without modifying dependency artifacts.
4. Validate duplicates and unsupported declarations across the entire owned inventory.
5. Rewrite owned classes against that shared inventory.
6. Generate/reconcile the logical module's catalog, service registration, and module descriptor once.
7. Remove obsolete generated entries after deletion, rename, or annotation removal.

Use the same model/type indexes for Java and Kotlin. Preserve class ownership and detect conflicting class paths rather than allowing the last directory visited to win. Main and test are separate transformation units; do not flatten different JPMS modules or unrelated source sets together.

Cross-module mutation is a separate qualification case. Prefer calling a model's public action/setter. Rewriting a consumer's direct field write to a separately published model requires an explicit accessible generated contract; do not imply that transforming one module instruments every possible external writer.

### 5.2 Define write semantics before implementing transformations

- Intercept the actual supported field-write paths, including those inside Kotlin setters and synthetic accessors.
- Preserve user validation and normalization. A synthesized notification helper must not recursively invoke the original setter.
- Protect constructor and initializer writes from calling uninitialized binding infrastructure. Match the core's initialized-value behavior.
- Distinguish initializing the new object's own fields from a constructor changing an already-existing model object. Suppressing all writes inside every constructor would lose valid notifications in the latter case. [G08]
- Preserve equality rules. A setter performing two distinct changes must not acquire an undocumented once-per-setter guarantee.
- Ensure repeated weaving is idempotent and does not duplicate notification calls or generated members.
- Keep subscription delivery, repaint, and restyle flags consistent with the Java implementation.
- Explicitly test Kotlin default-argument helpers, nested actions, private access, exceptions, and nullable values.

Kotlin initializes backing fields directly rather than invoking a custom setter, and delegates have their own storage/access protocol. These shapes need fixtures rather than source-level assumptions. [K04][K05]

### 5.3 Preserve Kotlin information

Retain `kotlin.Metadata`, `META-INF/*.kotlin_module`, signatures, annotations, record attributes, source file/line mappings, and relevant debug information. Do not rename user-declared accessors or methods unless the Kotlin metadata is updated consistently. Unknown attributes must not be dropped merely because the weaver does not interpret them.

If interpreting Kotlin metadata becomes necessary for diagnostics or nullability, use a compatible metadata library as a build-time dependency. It must not introduce `kotlin-reflect` into the core runtime. Metadata consistency matters for Kotlin tooling and downstream consumers. [K06]

### 5.4 Notification modes and test boundaries

| Mode | Intended use | Test boundary |
| --- | --- | --- |
| Unwoven JVM | Existing development/run workflow | Compare after dispatched action, explicit refresh, or frame sweep as appropriate |
| Woven JVM | Exercise generated binding without a native build | Observe actual changed writes and the subsequent frame |
| Native Image | Shipping executable | Generated binding, resources, lifecycle, and target execution |

Do not use a refresh sweep to hide a missing woven notification. Conversely, do not assert immediate notification for an unwoven field written outside a documented refresh point. Background work must return to the UI thread and trigger the appropriate existing refresh path in unwoven mode.

## 6. Gradle integration and output ownership

### 6.1 Initial integration follows the repository's existing contract

The current repository instructions require in-place weaving with a stamp output while the compiler owns its class directory. Preserve that contract in the initial compatibility work. [G13]

Extend the existing plugin using Kotlin-plugin detection and lazy providers. Applying Goldberry to a Java-only application must not apply Kotlin or add the Kotlin compiler. Let the Kotlin Gradle plugin establish Java/Kotlin compiler relationships; attach weaving after the actual producers.

Required behavior:

- Include Java and Kotlin class directories for `main` and `test`, including Kotlin-only projects where Java compilation is `NO-SOURCE`.
- Feed the combined roots to the coherent analyzer described above.
- Maintain a single ordered writer for catalog/model changes. Never launch overlapping transforms over the same roots.
- Keep the existing catalog/model task entry points and native-image enablement semantics where possible.
- Ensure JAR, run, tests, and Native Image tasks consume the intended processed classes through actual task dependencies, not only incidental ordering.
- Preserve manual catalog providers and unrelated service files.
- Handle custom source sets/test fixtures explicitly; support them through the same registration mechanism or diagnose them as outside the initial scope.
- Keep the in-place transform non-cacheable and always scheduled where required. A stamp must not imply that raw compiler output is already transformed after cache restoration.

For the direct in-place `weaveModels` path, ordinary and woven tests require separate clean/restored compilation states; those class directories cannot retain both forms simultaneously. The development application's native path is different: `goldberryNativeApplicationJar` copies the packaged JAR, weaves models in a staging directory, and emits a separate woven JAR. The original JAR and compiler roots remain unchanged by that task. Its staging directory already unifies the application's Java/Kotlin classes when the input JAR contains them. [G14]

Qualify both paths. In particular, fix Kotlin markup catalog discovery before the input application JAR is packaged; the native staging task only requests model weaving and does not repair a missing Kotlin catalog. Check preservation of Kotlin module metadata in the copied JAR, dependencies, and module descriptors. The existing native staging path provides a useful precedent for the next subsection.

### 6.2 Follow-up ADR: separate transformed outputs

**Recommended build architecture experiment, separately scoped:** a transformation task reads raw compiler outputs and produces a complete transformed artifact in its own directory. This can provide explicit ownership, deterministic cache restoration, and independently runnable raw/woven variants. Gradle documents the problems caused by overlapping output ownership. [B01]

This is a deliberate change to Goldberry's current build contract, not an incidental Kotlin patch. Evaluate it after the mixed-root fixture exists. Record the decision and update the repository's build guidance together if adopted.

```mermaid
flowchart TD
    A["Kotlin and Java compiler tasks"] --> B["Raw class roots"]
    B --> C["Shared model and catalog analysis"]
    D["Read-only compile dependencies"] --> C
    C --> E["Owned transformed classes"]
    F["Application resources"] --> G["JAR, tests and native build"]
    E --> G
    B --> H["Unwoven compatibility tests"]
```

The diagram describes the proposed follow-up output model. If adopted, its acceptance conditions are:

- Capture raw compiler output providers before changing consumer classpaths, avoiding a compile/weave cycle.
- Write transformed classes and generated metadata to a dedicated task-owned output.
- Include unchanged classes and Kotlin metadata resources in that complete output.
- Remove raw duplicates from run, package, test, and Native Image inputs.
- Leave compiler interoperation inputs independent of transformed runtime artifacts.
- Verify stale-file removal, relocation, configuration cache, cache restoration, parallel execution, and downstream publication.
- Begin with deterministic whole-source-set transformation. Add finer invalidation only after correctness is established.

If the in-place path cannot pass the required Kotlin incremental-build fixtures, the output migration becomes a prerequisite for advertising Kotlin support. Do not relax the fixtures to retain the old implementation.

### 6.3 Toolchain policy and template

Pin a tested matrix for the Gradle Wrapper, Kotlin Gradle plugin/compiler, Java toolchain, emitted JVM target, GraalVM, Goldberry application plugin, and coroutines. If an application chooses Native Build Tools as a separate build profile, qualify its version too. The Gradle daemon JDK, compiler toolchain, and bytecode target are distinct values. Kotlin validates related Java/Kotlin target compatibility; do not disable that validation to make a mixed build pass. [B02]

The initial Goldberry profile targets JDK 25. Select exact dependency versions during the compatibility spike, from the project's supported matrix. Do not hardcode a guessed future Kotlin version into a supposedly runnable template.

**Proposed template shape; version placeholders intentionally require resolved tested versions:**

```kotlin
plugins {
    kotlin("jvm") version "<tested-kotlin-version>"
    application
    id("dev.goldberry.application") version "<kotlin-enabled-goldberry-version>"
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25)
    }
}

dependencies {
    implementation("dev.goldberry:goldberry")
    implementation("dev.goldberry:goldberry-kotlin") // for the optional DSL/helpers
}

application {
    mainModule.set("example.app")
    mainClass.set("example.MainKt")
}
```

This preferred template follows the current development plugin profile: apply Gradle's `application` explicitly; `dev.goldberry.application` applies the weaving integration and selects the matching BOM. Its modular launch profile requires `module-info.java`, `mainModule`, and `mainClass`. The delivered template needs exact repositories/staged artifacts and a verified mixed-language module descriptor. The compatibility-only sample may omit `goldberry-kotlin` when it uses only the Java API. [G16]

Use the current plugin's `goldberry.graalvmHome`, `nativeImageArgs`, resource and native-linkage settings where needed. Its native tasks stage model weaving independently; setting `goldberry.nativeImage=true` is not required merely to build the staged executable. Do not apply the external Native Build Tools plugin alongside this profile without a designed compatibility layer: both own native task names. [G15]

The older saved application-plugin plan proposed keeping `graalvmNative` authoritative. That is a design proposal, not the current development API. Preserve its useful toolchain/workspace requirements while using the inspected implementation as the integration baseline. An external Native Build Tools profile can use `application` plus the standalone weave plugin and its own documented configuration, with separate tests. [P02]

Qualify classpath and JPMS layouts. Preserve the existing unwoven package `opens` requirement and test Kotlin/Java module compilation, service discovery, and downstream consumption. Avoid a broad `open module` as a convenience workaround.

## 7. Workstream B — Kotlin UI DSL

### 7.1 First DSL contract

Use receiver lambdas, typed parameters, named arguments, defaults, and `@DslMarker`. These are ordinary Kotlin language/library mechanisms. [K07]

Each builder call constructs an existing widget or a small composition implemented through the existing extension interfaces. Scopes are temporary child accumulators. They do not own native objects, listeners, coroutine jobs, or long-lived UI state.

Start with a handwritten vertical slice: column, row, spacer, text, button, checkbox/toggle, slider, text input, and scroll. Validate API ergonomics and generated widget behavior before producing a large generated surface.

**Proposed DSL sketch:**

```kotlin
fun playbackView(
    volume: Observable<out Number>,
    onVolumeChange: (Double) -> Unit,
    onReset: () -> Unit
): Widget = column(cssClass = "settings") {
    text("Playback", cssClass = "heading")
    slider(
        min = 0.0,
        max = 100.0,
        value = volume,
        onChange = onVolumeChange
    )
    row(cssClass = "actions") {
        spacer()
        button("Reset volume", onPress = onReset)
    }
}
```

Exact numeric generic signatures should follow the audited Java constructors. The intended read-only projection should accept ordinary `Observable<Double>` and `Observable<Int>` callers without unsafe casts; add compile fixtures for both and a deliberate adapter if the existing Java boundary needs one. The API must expose a read-only value and a separate callback. It must not turn a callable reference into an undocumented writable/reactive binding.

### 7.2 Styling, identity, and event contract

Map CSS classes, IDs, keys, attributes, pseudo-state behavior, child order, and event payloads directly to Goldberry. Do not add wrapper elements merely to implement convenient syntax. Test child/sibling selectors against equivalent Java and KDL views.

Define explicit `child(existingWidget)` interoperability. A Java widget, Kotlin custom component, or inflated KDL subtree should be insertable without a second adapter runtime. Expose common actions as typed callbacks while keeping named registry actions available where a KDL boundary needs them.

Keep CSS as the normal styling path. Typed style helpers may be added for values that are genuinely dynamic, but a parallel modifier/style system is not required for this workstream.

### 7.3 Construction and reactivity are separate

A normal `if`, loop, or string interpolation executes when its builder is invoked. It does not automatically subscribe to every value it reads. A one-time application root therefore cannot be used to promise automatic structural updates.

Provide dynamic composition through an existing component's build lifecycle and an explicit observable region, with a proposed API such as:

```kotlin
observe(items) { currentItems ->
    column {
        for (item in currentItems) {
            row(key = item.id) {
                text(item.name)
                button("Remove", onPress = { commands.remove(item.id) })
            }
        }
    }
}
```

`observe` is proposed work. For one source, a `Widget.Stateless` implementation can expose that source through `binding()` and read its current value during `build()`, letting the existing element own invalidation and subscription disposal. It should not register an additional manual listener for the same source. Combine multiple sources through an explicit derived value or a documented multi-source adapter.

An observed region introduces an explicit component boundary, like the equivalent Java composition or KDL slot. Document its effect on parent/child selectors; compare it to an equivalent component tree rather than to an unwrapped column. Transparent-region semantics would require a separate core design. Ordinary DSL control factories must still avoid hidden wrapper nodes.

Acceptance includes retained focus, cursor and scroll state on reorder; stable sibling keys; duplicate-key diagnostics; no stale handler capture after a rebuild; correct branch disposal; replacing the observable source of a retained component without retaining the old subscription; and CSS behavior matching the documented component boundary. Match existing frame coalescing rather than rebuilding synchronously for every intermediate write.

Builders must be pure descriptions. Start network operations and coroutines in actions or lifecycle-owned hooks, never as a side effect of a function that may rebuild repeatedly.

### 7.4 Kotlin custom widgets and KDL exposure

Support a normal immutable Kotlin class/data class implementing the appropriate public interface. Offer an `@JvmRecord` example where its restrictions fit the component; do not require converting every component to a record.

For a Kotlin component exposed in KDL, the factory fixture must include this exact return-type intent:

```kotlin
companion object {
    @JvmStatic
    fun inflate(
        node: KdlNode,
        children: List<Widget>,
        wiring: Wiring
    ): Widget = createUserCard(node, children, wiring)
}
```

The annotated enclosing class needs the generated public static bridge. Explicitly returning `Widget` matters: inferring a concrete subtype produces a different JVM method descriptor, which the current catalog validator rejects. Test missing `@JvmStatic`, wrong return type, classpath discovery, and JPMS discovery. [G12]

## 8. Shared widget descriptors and generated coverage

### 8.1 Descriptor requirements

Use one versioned descriptor per widget, with its owner responsible for accuracy. The current factory registry supplies only part of the information. The performance plan already identifies the need for richer factory metadata; reuse that design. [P01]

| Descriptor field | Purpose |
| --- | --- |
| Widget/node identity and owner artifact | Stable naming and optional-module separation |
| Java constructor/factory mapping | Generate direct typed calls |
| Parameters, types, nullability and defaults | Correct Kotlin signatures and KDL diagnostics |
| Positional argument mapping | Keep markup and programmatic intent aligned |
| Child roles, cardinality and parent-consumed attributes | Handle widgets whose parent interprets children |
| Read bindings and action payloads | Keep value and event directions explicit |
| CSS type/attribute mapping | Preserve selector and style semantics |
| Deprecation/version information | Compatible evolution and generated documentation |
| Source/provenance information | Trace errors to the owning widget contract |

Do not try to infer arbitrary factory behavior by executing factories during schema generation. Allow explicit owner declarations and an escape hatch for custom widgets without a complete descriptor.

### 8.2 Generation pipeline

Generate source during the Goldberry library build, compile it normally, and publish source jars/documentation. Consumers should not need to run a generator just to use built-in widgets.

The generator must produce stable ordering, normalized line endings, predictable package names, and no timestamps or machine-specific paths. Add golden output checks for the generator plus behavioral tests for representative factories. An API-diff check should cover parameter names, default-argument call signatures, overloads, and Java-visible signatures: Kotlin named arguments make parameter names part of the source compatibility surface. Mark the initial DSL API experimental until the handwritten examples and first generated coverage establish stable conventions.

App-specific typed binding helpers have a separate staging problem: code generated after Kotlin compilation cannot be referenced by that same compilation. Initially use existing observables, explicit adapters, or descriptors available before compilation. Later options are a separate model module or an optional source processor such as KSP. Do not create a compile/generate/compile cycle accidentally.

### 8.3 Coverage rollout

Expand in groups after the vertical slice passes: forms and validation; collection/navigation components; menus/dialogs/overlays; optional content widgets. Track each widget as supported, awaiting descriptor, or available through `child(existingWidget)`. Release notes should identify actual DSL coverage rather than imply every Java widget has already received an idiomatic factory.

## 9. State helpers and delegates

### 9.1 Preserve one state mechanism

Build Kotlin convenience APIs on the existing `Property<T>`/`Observable<T>` distinction. Keep the mutable cell with the application or component owner and expose the observable view to widgets. A delegate must not create a second value that can drift away from the registry.

Suggested first helpers:

- A property delegate backed by an explicitly supplied Goldberry `Property<T>`.
- Explicit mapping/combining of declared observable sources with owned subscription cleanup.
- Typed registry lookup with validation against the actual binding contract.
- A documented bridge for registering delegate-backed state with KDL, if that workflow is enabled.

`model::volume` may be used as a getter/setter convenience only when an observable subscription source is also known. Do not discover backing fields with `kotlin-reflect` as the default binding mechanism.

### 9.2 Important boundaries

An ordinary `@field:Bind var` and a delegate-backed property are distinct representations. The latter stores its delegate, not the user-visible value. In particular, the current contract rejects `@Bind(restyle = true)` on a `Property` field. Delegate-backed theme state therefore needs a supported plain bound field or an explicit owner-managed restyle subscription until a different contract is designed. [G06][K05]

Derived values should initially declare their dependencies and lifetime. Automatic read tracking, conditional dependency replacement, cycle detection, and graph-wide batching belong to a later advanced-reactivity milestone. They are not necessary for useful Kotlin support.

Document equality, nulls, immutable collection replacement, reentrant writes, listener cleanup, and ownership in every adapter. Test subscriber counts before and after repeated mount/unmount cycles.

## 10. Optional coroutines and Flow integration

### 10.1 Dispatcher and ownership

Start with an explicit dispatcher owned by the current Goldberry runtime and backed by its UI executor. Construct it only when the runtime is available. A global convenience alias may delegate to that owner, but must not keep a stopped runtime alive or resume work into a later runtime instance.

Provide application/window scopes and, when lifecycle hooks are proven, element-owned scopes. Use structured parent-child jobs and an explicit uncaught-error reporting policy. Decide which independent actions use supervision and which failures cancel related work.

Default to queued dispatch to preserve predictable ordering. An immediate variant can be added after reentrancy tests. `Dispatchers.Main` integration is a separate optional service-provider feature, with version and Native Image qualification; it is not required for the first coroutine module.

Keep Java virtual-thread helpers working. The Kotlin application chooses coroutines when they are useful; the core does not need to adopt them.

### 10.2 Asynchronous actions

The first supported pattern is an ordinary action that launches a coroutine in an injected owner scope. A `suspend` function changes the JVM calling shape and does not automatically satisfy the current action contract.

Specify an invocation policy for each helper: cancel previous/keep latest, ignore while busy, serialize, or allow independent parallel work. For a reload action, use a latest-request token so an old completion cannot overwrite a newer result or clear its loading indicator. Cancellation and owner liveness alone do not establish which request still owns the result.

**Illustrative controller pattern:**

```kotlin
@Action("users.reload")
fun reload() {
    actions.launchLatest("users.reload") { request ->
        request.updateUi { state.beginReload() }
        try {
            val users = withContext(Dispatchers.IO) { repository.loadUsers() }
            request.updateUi { state.replaceUsers(users) }
        } finally {
            request.updateUi { state.finishReload() }
        }
    }
}
```

`actions.launchLatest`, the request token, and `updateUi` are proposed APIs. The action runner belongs to the window scope. `updateUi` is a non-suspending scheduling operation that applies a mutation only on the owning UI thread, while the owner is live and the invocation is still current; those conditions are checked at execution time. It includes the existing refresh integration for unwoven models. The finalizer must not clear another request's loading state, and rejected dispatch must not fall back to mutating UI from a worker thread. Add an overlap fixture with an older request completing after a newer one starts.

### 10.3 Shutdown is part of the API

Cancel owned jobs while the UI loop can still process required disposal. Release listeners and UI resources before closing dispatch. Do not block the UI thread waiting for work whose completion needs that thread.

The standard executor-to-coroutine adapter cancels a rejected job and may run its cleanup on `Dispatchers.IO`. Therefore a `finally` block cannot assume it is always allowed to mutate UI or native state after dispatcher shutdown. Test and document the chosen shutdown behavior explicitly. [C01]

Keep native handles and arena ownership within the Java facade. Coroutine suspension/resumption does not relax FFM thread-confinement or lifetime rules. [N03]

### 10.4 Flow contracts

| Adapter | Required semantics |
| --- | --- |
| `Observable<T>.asFlow(...)` | Define whether it emits the current value; subscribe/read in one serialized UI operation; unregister on cancellation |
| `Flow<T>` to displayed state | Require an owner, initial state or loading state, UI-thread updates, and explicit failure/completion policy |
| `StateFlow<T>` to a widget | Read current state and follow updates without starting collection from a temporary builder |
| UI events as a stream | Preserve repeated identical events; use an event/buffer policy distinct from state conflation |

Goldberry subscription alone does not emit the current value. StateFlow suppresses equal updates and lets slow collectors skip intermediate values. Those are suitable semantics for many displayed values, but not a promise that every click or transition is delivered. [G10][C02]

Test cancellation during registration, initial snapshot races, rapid updates, slow collectors, repeated equal events, queued completions after disposal, and exceptions. Use a deterministic dispatcher/clock bridge for tests; plain executor adaptation does not by itself make coroutine delay use Goldberry's virtual test clock.

## 11. GraalVM and deployment

Kotlin/JVM adds ordinary JVM bytecode to the application. Qualifying the resulting native executable still requires the exact library/toolchain combination and real target execution.

The initial target qualification should match the existing native artifact families: Linux x64, Linux AArch64, Windows x64, and macOS AArch64. Each becomes advertised Kotlin support only when the corresponding sample builds and runs. Current GraalVM 25 FFM documentation covers these platforms and requires the relevant foreign-call descriptors/native access configuration. Reuse Goldberry's existing facade and registration. [N01]

Required native checks:

1. Build the Kotlin+KDL sample and the DSL sample from clean source.
2. Exercise binding reads/writes, action dispatch, conditional/list updates, and custom catalog discovery.
3. Run the base Kotlin configuration without coroutines and without `kotlin-reflect`.
4. Run the optional coroutine configuration, including completion, cancellation, and shutdown.
5. Include KDL/CSS, imported resources, fonts, and required service metadata.
6. Preserve runtime initialization of windows, dispatchers, native handles, and model instances that depend on runtime state.
7. Run the relocated distribution on the declared clean target environment.
8. Check native reachability/resource diagnostics using the supported GraalVM options. Broad reflective registration is not a substitute for understanding generated accesses. [N02]

Avoid claiming unchanged binary size or startup. Measure the stdlib, callbacks, metadata, coroutine machinery, and generated DSL code that is actually reachable.

The application Gradle-plugin plan remains responsible for guest/toolchain preparation and target packaging. This plan adds Kotlin source/toolchain/cache inputs to that workflow. It does not require the VM work to finish before Kotlin can be tested with existing target runners. [P02]

## 12. Relationship to KDL/CSS compilation and native performance

Reuse shared widget descriptors, factory mappings, resource identities, and diagnostics from the performance plan. Kotlin models can back either interpreted or compiled KDL. The DSL can call the same Java widget factories used by compiled markup. [P01]

Do not claim that an arbitrary Kotlin lambda can automatically become static UI IR. It may contain arbitrary code, runtime conditions, I/O, or captured state. A later compiler experiment can accept an explicitly restricted template contract, or use ordinary Kotlin compilation without further UI specialization.

Likewise, an immutable Kotlin record containing a live observable, callback, native object, or controller is not automatically safe for a shared AOT template or Native Image heap embedding. Preserve runtime wiring and ownership.

Kotlin support is not a prerequisite for the FFM/native optimization work, and native optimization is not a prerequisite for Kotlin support. Keep these experiments independently attributable so a faster renderer is not misreported as a DSL improvement.

## 13. Testing and performance qualification

### 13.1 Functional/build matrix

| Dimension | Required cases |
| --- | --- |
| Language layout | Java-only, Kotlin-only, mixed Java/Kotlin, published library consumer |
| UI description | Shared KDL/CSS, direct Java reference, Kotlin DSL, embedded custom component |
| Binding mode | Unwoven JVM, woven JVM, Native Image |
| State shape | Primitive/reference/null, private setter, custom setter, collection replacement, explicitly supported delegate |
| Mutation origin | Model method, separate action class, Kotlin synthetic access path, background completion marshalled to UI |
| Widget lifecycle | Mount, rebuild, keyed reorder, branch removal, unmount, window close |
| Packaging | Classpath, JPMS, resources, generated catalogs, relocated native bundle |
| Build changes | Clean, no-op, one Java/Kotlin edit, deleted class, removed annotation, renamed action, restored cache |
| Async | Cancellation, exception, fast update, rejected dispatch, disposed owner, repeated runtime launch |

Use the repository's existing semantic/headless tests, virtual clock, and applicable module/native lanes. Assertions should check behavior, values, listener counts, and rendered output where appropriate. Put timing measurements in benchmarks, not flaky unit-test duration thresholds. [G13]

Coverage should be risk-driven: compiler/weaver fixtures for bytecode differences, integration fixtures for classpath/task graphs, semantic tests for input/focus/lifecycle, and representative golden rendering tests to establish equivalence. Reuse existing Java fixtures when they express the same contract.

### 13.2 Benchmark variants

Add Kotlin variants to the existing comparison setup, keeping the scene, dataset, fonts, styles, interaction sequence, backend, and binding mode equivalent.

| Variant | What it isolates |
| --- | --- |
| Java models + KDL | Existing baseline |
| Kotlin models + the same KDL | Model/action language and runtime effects |
| Programmatic Java widgets | Construction baseline |
| Kotlin DSL with equivalent widgets | Builder, callback and allocation effects |
| Kotlin DSL + explicit reactive regions | Structural update/invalidation cost |
| Kotlin DSL + coroutines/Flow | Optional scheduling and adapter cost |

Measure cold/warm startup to first usable frame; widget construction time and bytes allocated; binding update/notification counts; rebuild counts; frame-stage and frame-interval percentiles; resident memory; JVM/native artifact size; native build time/peak memory; and clean/incremental Gradle time.

Use both deterministic offscreen work and a paced on-screen interaction. Report minimum/median and tail distributions with run counts and environment identity. Do not attribute raster, driver, or presentation noise to Kotlin without isolating it.

### 13.3 Proposed performance acceptance policy

- Java-only runtime artifacts acquire no Kotlin/coroutine dependency as a result of this feature.
- Equivalent built-in controls introduce no unexpected extra subscriptions, elements, native calls, or broad invalidation.
- No repeated side effects occur during rebuild.
- Retained subscriptions/jobs return to the expected count after disposal; controlled memory tests show no accumulating owner retention.
- Establish a baseline before freezing numeric budgets. As an initial investigation trigger, examine a reproducible regression above 5% in the isolated construction/update path or above 0.2 ms in the same interaction's p95 UI frame work; this is a proposed engineering budget, not a measured claim.
- Report absolute and percentage costs for startup, memory, native size, and build time. Do not let an impressive percentage on a tiny operation obscure negligible user impact.

The integration should not claim to meet 100/120/144 Hz merely because a microbenchmark passes. Compare the actual frame workload against intervals of approximately 10.00/8.33/6.94 ms and the existing renderer/presentation budgets. [P01]

## 14. Milestones and work packages

The estimates below are planning ranges for one experienced Goldberry developer with access to functioning target build/test environments. They are engineering effort, not delivery promises. Re-estimate after M0. Wider widget coverage, an output-pipeline migration, full IDE integration, or new reactive semantics can add scope.

| Milestone | Work packages | Deliverable and exit condition | Indicative effort |
| --- | --- | --- | --- |
| M0 — Compatibility spike | K01–K03 | One complete Kotlin+KDL screen; inspected bytecode; JVM/woven/native probe on one target; supported subset recorded | 3–5 days |
| M1 — Reliable binding/build | K04–K07 | Coherent mixed-root analysis, Kotlin plugin integration, lifecycle/task tests, metadata preservation, failure diagnostics | 6–10 days |
| M2 — Kotlin+KDL preview | K08–K09 | Maintained sample/template, classpath/JPMS qualification, target qualification started, migration guide | 3–5 days |
| M3 — DSL vertical slice | K10–K12 | Common controls/layouts, CSS/keys/events, custom-widget interop, no extra runtime tree | 5–8 days |
| M4 — Explicit reactive helpers | K13–K15 | Read-only typed adapters, owned delegates/derived state, observed regions and keyed lists | 5–8 days |
| M5 — Coroutines/Flow | K16–K18 | UI dispatcher, owned scopes, adapters, deterministic async tests and native smoke | 5–8 days |
| M6 — Generated coverage/release qualification | K19–K23 | Shared descriptor pilot, generated selected coverage, examples/docs, benchmarks, advertised target matrix | 6–10 days |

Total initial scope is roughly **33–54 developer-days**, or about **7–11 working weeks** for one developer before external waiting time. Kotlin+KDL preview can arrive earlier, around M2; the entire optional stack should not block that result. In a small team, DSL/schema work can overlap build integration after M0 establishes the contracts. Keep the shared runtime changes coordinated.

### 14.1 Concrete backlog

| ID | Task | Depends on | Definition of done |
| --- | --- | --- | --- |
| K01 | Pin source and toolchain matrix; record ADR for Kotlin/JVM boundary | None | Reproducible versions and explicit supported target subset |
| K02 | Add Kotlin-only and mixed compile fixtures | K01 | Inspect annotations, accessors, constructors, metadata and action descriptors |
| K03 | Build the same settings screen with Kotlin+KDL | K02 | Usable screen and a JVM/native feasibility record; blockers identified |
| K04 | Refactor weaver analysis across owned class roots | K02 | Cross-root writes, inheritance checks and catalog uniqueness work |
| K05 | Add Kotlin output providers to the existing plugin | K04 | Kotlin-only `NO-SOURCE` Java and mixed main/test tasks work |
| K06 | Qualify field/setter/init handling and metadata | K04 | Positive and diagnostic fixtures pass in both binding modes |
| K07 | Verify output ownership and incremental/cache recovery | K05–K06 | Existing stamp contract passes; output-migration ADR created if needed |
| K08 | Package the Kotlin+KDL sample and template | K03–K07 | A fresh project builds/runs using published or staged artifacts |
| K09 | Qualify custom Kotlin widgets and module path | K06–K08 | Static factory descriptor and catalog discovery pass |
| K10 | Define DSL naming, scopes and escape hatch | K01–K03 | Small API reviewed through complete example screens |
| K11 | Implement handwritten common widget factories | K10 | Equivalent widget trees, values and events |
| K12 | Verify CSS, keys, accessibility semantics and Java interop | K09–K11 | Equivalent selectors/input/focus behavior with no hidden wrappers |
| K13 | Add typed observable and explicit delegate adapters | K06, K11 | One underlying state cell, clear mutability/lifetime boundaries |
| K14 | Add explicit observed regions and keyed lists | K12–K13 | Updates, reorders and disposal behave correctly |
| K15 | Add explicit derived-state helpers | K13–K14 | Declared dependencies, deterministic updates and cleanup |
| K16 | Implement dispatcher and owner scopes | K05–K06 | Ordering, error reporting and runtime restart behavior defined |
| K17 | Add Flow adapters and action launch helpers | K13, K16 | Initial values, equal events, invocation policy, stale-result protection, errors and cancellation verified |
| K18 | Qualify shutdown/native async behavior | K16–K17 | No late UI access or retained listeners/jobs after teardown |
| K19 | Specify shared widget descriptor and pilot generator | K10–K12 | Selected descriptors generate correct, deterministic source |
| K20 | Expand generated DSL coverage by widget group | K19 | Coverage matrix, API diffs and representative behavior checks |
| K21 | Run equivalent Java/Kotlin performance variants | K08, K14, K18 | Reproducible measurements with optional-cost breakdown |
| K22 | Finish documentation and basic IDE integration | K08–K20 | Runnable snippets, navigation targets and project templates |
| K23 | Qualify release candidates per target/version | K09, K18, K20–K22 | Published support claims match evidence and remaining limits |

### 14.2 First implementation slice

Start with one settings screen containing a text value, slider, reset action, checkbox, and editable field. Use shared KDL/CSS in the Java and Kotlin variants. Include one Kotlin-only project and one project whose model and action code cross the Java/Kotlin output boundary.

Inspect their actual class files, extend unified analysis, and prove one native executable before expanding the DSL. This resolves the main uncertainty early and provides the reusable reference app for later factories, state adapters, async work, and benchmarks.

## 15. Tooling, documentation, and project integration

Provide two project templates, `kotlin-kdl` and `kotlin-dsl`, using the same application/build setup and design tokens. Each should have a real maintained example, not isolated snippets with missing lifecycle wiring.

IDE integration should include Kotlin model/action navigation from KDL, CSS class usages in DSL/Java/KDL, supported-factory completion, and launch configurations. Standard Kotlin completion comes from typed functions; Goldberry-specific indexing should reuse the IDE project's shared descriptors. Do not require a custom Kotlin compiler plugin merely for syntax support.

At minimum publish:

- Kotlin getting started and exact supported versions.
- KDL application example with model/action annotations.
- DSL construction, explicit reactivity, and stable-key guidance.
- Supported/unsupported property shapes and diagnostic remedies.
- Coroutines, cancellation, initial Flow values, and owner lifetimes.
- JVM versus Native Image build/refresh behavior.
- Custom widget factory signature and JPMS setup.
- Java-to-Kotlin migration examples and benchmark methodology/results.

When implementation begins, use the repository's verification instructions, record durable decisions in ADRs, track work in status/TODO, and stage unreleased guide changes according to the current snapshot documentation workflow. Do not describe planned APIs as shipped in the stable guide. [G13]

## 16. Risk register and deferred scope

| Risk | Why it matters | Planned response |
| --- | --- | --- |
| Incomplete mixed-root analysis | Kotlin-only models or cross-language writes may be missed | Unified source-set inventory and paired-language fixtures |
| Kotlin compiler output changes | Accessor/metadata patterns evolve | Pin supported matrix; bytecode fixtures across qualified versions |
| In-place build interaction | Incremental compilation/cache restoration may leave raw or stale classes | Explicit always-run stamp path; required recovery tests; separate output migration when necessary |
| Hidden reflection | Larger footprint and native registration work | Existing observables and explicit descriptors; no default `kotlin-reflect` |
| Misleading reactive syntax | UI appears correct initially but stops updating | Explicit observed regions and documented construction semantics |
| Extra wrapper nodes | CSS selectors, focus and identity can change | Equivalent-tree and selector tests |
| Scope/subscription leaks | Removed UI remains retained or continues receiving updates | Owner lifecycle, count assertions and repeated teardown fixtures |
| Generation drift | DSL and Java/KDL defaults or payloads disagree | Shared owner-maintained descriptors and behavior checks |
| Overstated native support | Successful compilation hides resource/runtime failures | Target execution and relocated package checks |
| Unbounded project scope | Kotlin work becomes a second UI framework | Ship KDL support early; gate advanced features separately |

Deferred beyond the first supported stack: Kotlin/Native, Kotlin Multiplatform UI targets, a Compose-compatible runtime, arbitrary automatic recomposition, runtime Kotlin compilation/hot code reload, a custom Kotlin compiler plugin, annotation-driven suspend invocation, automatic dependency tracking, and arbitrary Kotlin DSL lowering into the KDL/CSS optimization IR.

These may be investigated individually when a real application demonstrates a need. KDL/CSS resource reload can retain its existing behavior; Kotlin source reload requires a separate JVM/tooling design and is not implied by DSL support.

## 17. Definition of done

Kotlin support is ready to advertise for a specific release/profile when:

- A user can create, build, run, test, and package both maintained Kotlin examples.
- Kotlin-only and mixed applications have passing model/action/catalog fixtures.
- Supported Kotlin property shapes have explicit diagnostics and metadata preservation.
- Classpath and advertised module-path execution are verified.
- The DSL produces equivalent widget/style/input behavior with explicit structural update semantics.
- State/subscriptions/jobs have clear owners and release correctly.
- Optional coroutines work under cancellation, runtime shutdown, and Native Image.
- Java-only application dependencies and behavior remain unchanged.
- Benchmarks publish actual construction, frame, startup, footprint, and build costs.
- Every advertised platform/toolchain combination has a recorded build-and-run result.
- Documentation distinguishes existing Java contracts, newly shipped Kotlin APIs, and deferred capabilities.

The final support statement should be concrete: **Goldberry applications can be written in Java or Kotlin, using KDL/CSS or the supported Kotlin DSL, and run on the JVM or as tested native executables.**

## 18. Source register

Sources were reviewed on 14 December 2026. Repository links below use the inspected commit rather than an assumed current branch. Design recommendations and estimates are original proposals; sources establish the underlying contracts and constraints.

### Goldberry source and documentation

- **G01:** [Development status](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/docs/status.md) and [module settings](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/settings.gradle).
- **G02:** [Widget interfaces, binding and key contracts](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/widget/Widget.java).
- **G03:** [Bind annotation](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/bind/Bind.java).
- **G04:** [Action annotation](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/bind/Action.java).
- **G05:** [Building an application](https://goldberry.dev/docs/applications.html).
- **G06:** [Ahead-of-time binding](https://goldberry.dev/docs/ahead-of-time-binding.html).
- **G07:** [Weaving Gradle plugin](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/native/gradle-plugin/src/main/java/dev/goldberry/gradle/weave/WeavePlugin.java).
- **G08:** [Weaver entry point and per-root analysis](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/native/weaver/src/main/java/dev/goldberry/weaver/WeaverMain.java) and [model weaving](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/native/weaver/src/main/java/dev/goldberry/weaver/ModelWeaver.java).
- **G09:** [WidgetCatalog interface](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/java/dev/goldberry/widgets/markup/WidgetCatalog.java) and [IDE implementation plan](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/docs/ide-plugin-plan.md).
- **G10:** [Property implementation](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/bind/Property.java) and [Observable contract](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/bind/Observable.java).
- **G11:** [Goldberry launch, UI executor, thread check and async APIs](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/Goldberry.java).
- **G12:** [Catalog factory signature validation](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/native/weaver/src/main/java/dev/goldberry/weaver/CatalogWeaver.java).
- **G13:** [Repository implementation, build, verification and documentation instructions](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/AGENTS.md).
- **G14:** [Separate native application JAR staging](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/native/gradle-plugin/src/main/java/dev/goldberry/gradle/weave/NativeApplicationJar.java).
- **G15:** [Current development native task registration and inputs](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/native/gradle-plugin/src/main/java/dev/goldberry/gradle/application/nativeimage/NativeApplicationTasks.java).
- **G16:** [Staged application-plugin guide and publication status](https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/docs/snapshot/goldberry-gradle-plugin.md).

### Kotlin and build tools

- **K01:** [Kotlin JVM records](https://kotlinlang.org/docs/jvm-records.html).
- **K02:** [Java interoperability and nullability](https://kotlinlang.org/docs/java-interop.html).
- **K03:** [Annotation use-site targets](https://kotlinlang.org/docs/annotations.html).
- **K04:** [Properties and backing fields](https://kotlinlang.org/docs/properties.html).
- **K05:** [Delegated properties](https://kotlinlang.org/docs/delegated-properties.html).
- **K06:** [Kotlin JVM metadata](https://kotlinlang.org/docs/metadata-jvm.html).
- **K07:** [Type-safe builders and DSL scope control](https://kotlinlang.org/docs/type-safe-builders.html).
- **B01:** [Gradle cache concepts and output ownership](https://docs.gradle.org/current/userguide/build_cache_concepts.html).
- **B02:** [Kotlin Gradle configuration, target compatibility and JPMS](https://kotlinlang.org/docs/gradle-configure-project.html).

### Coroutines and Native Image

- **C01:** [Executor coroutine adapter and rejected execution](https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines/as-coroutine-dispatcher.html).
- **C02:** [StateFlow state/equality/conflation contract](https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines.flow/-state-flow/).
- **N01:** [GraalVM 25 FFM support and registration](https://www.graalvm.org/jdk25/reference-manual/native-image/native-code-interoperability/ffm-api/).
- **N02:** [GraalVM 25 reachability metadata](https://www.graalvm.org/jdk25/reference-manual/native-image/metadata/).
- **N03:** [JDK 25 arena ownership and confinement](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/foreign/Arena.html).

### Existing project plans consulted

- **P01:** [Goldberry Performance Experimental Plan](https://chatgpt.com/library?file_id=libfile_fde3_f-c8dd86154dcc8191bcf8e67fbc42406a_981bd2f5bb108191b1ef725c49eda966&account_id=personal), current saved version 1. Consulted the shared view/factory metadata, runtime wiring, and measurement sections. Its compiler/native experiments remain proposals independent of this Kotlin plan.
- **P02:** [Goldberry Application Gradle Plugin Implementation Plan](https://chatgpt.com/library?file_id=libfile_fde3_f-d1dc7f706f188191a58c29c2d953b76f_981bd2f5bb108191b1ef725c49eda966&account_id=personal), current saved version 0. Consulted the toolchain separation and complete workspace staging requirements. Its guest environments remain a separate workstream; its Native Build Tools integration proposal must not be mistaken for the newer development plugin implementation in G14–G16.
