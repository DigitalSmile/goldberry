# Goldberry — Architecture

Goldberry is a retained-mode desktop UI toolkit for Java 25. Applications
describe a tree in Java or KDL and use CSS for styling. Goldberry owns the
widget lifecycle and rasterizes its UI with Blend2D. SDL3 connects the same
toolkit to Linux, Windows and macOS. The headless backend uses the same
widget, layout and paint code for offscreen use.

The [guide](../book/src/overview/architecture.md) covers the application
contract. The [decision log](../book/src/adr/README.md) records the design
tradeoffs. See [status](status.md) for current capabilities, [TODO](TODO.md)
for open work and [Verification](verification.md) for acceptance criteria.

## 1. Positioning

Core layout, style, text, input and rendering stay independent of the optional
components. A JVM application can use the same models and widgets in a GraalVM
native image. The application's platform dependencies are the native classifier
jars it installs and the optional libraries it chooses.

## 2. Layer map

| Layer | Responsibility |
|---|---|
| Application | Owns model values and actions. Builds immutable widgets in Java, or inflates KDL against a named registry |
| Elements | Reconcile widgets by type and key, keep mounted state and subscriptions, and track interaction |
| Style and layout | Resolve CSS on elements and apply the resulting geometry through Yoga |
| Text and paint | Shape and place text. Maintain render objects and paint to a backend surface |
| Backend | Owns windows, presentation, input and desktop facilities. Headless presents to memory |

The repository groups modules by responsibility. [Gradle settings](../settings.gradle)
define the included build and all project paths.

Java packages group implementation types by responsibility. Aim for five to
eight top-level types when the boundary is clear. Published API families and
classes that share an ownership boundary can need a larger package. Keep new
implementation packages internal or qualify their exports to the toolkit
modules that use them.
[ADR-0771](snapshot/adr/0771-java-packages-follow-implementation-responsibilities.md)

### Native projects

The `:native` Gradle project groups two children under `native/`.

| Gradle project | Role | Published identity |
|---|---|---|
| `:native:libgoldberry` | FFM bindings and the CMake build of the desktop and raster libraries | `dev.goldberry:goldberry-natives`, platform classifiers and the `dev.goldberry.natives` JPMS module |
| `:native:gradle-plugin` | Catalogue generation, model weaving, desktop launches and packaging | `dev.goldberry:goldberry-gradle-plugin`, plugin ID `dev.goldberry.application` |

Core and native-backed widgets depend on the bindings project. The plugin
JAR contains the weaver. Gradle 9.1.0 or newer loads the plugin in a
JDK 25 or newer daemon. The weaving tasks launch a separate process on the
project toolchain with the project's compiled classes and compile classpath.
[ADR-0759](snapshot/adr/0759-native-bindings-and-build-tools-share-a-gradle-parent.md) ·
[ADR-0865](snapshot/adr/0865-the-gradle-plugin-contains-the-weaver.md)

The SDL bindings group their FFM downcall holders in packages ending in
`.calls`. Native-image initializes the unbound descriptors at build time and
opens the native library at run time. The X11 and Wayland drag-out
implementations have protocol-specific packages with qualified exports to
`dev.goldberry.core`. The shared drag-out package holds actions and payloads.
[ADR-0770](snapshot/adr/0770-native-protocols-and-gpu-call-tables-have-own-packages.md)

### Distribution and assets

The `:tooling` parent groups the build and release support under `tooling/`.

| Checkout directory | Role |
|---|---|
| `tooling/assets/` | `:tooling:assets` prepares resources for core, emoji and the Showcase on a dedicated tool classpath |
| `tooling/bom/` | `:tooling:bom` publishes `goldberry-bom` as a Java platform of version constraints |
| `tooling/toolkit/` | `:tooling:toolkit` publishes the `goldberry` umbrella with base dependencies and optional POM entries |
| `tooling/build-logic/` | The `:build-logic` included build provides the convention plugins and repository checks |
| `tooling/config/` | Configuration for PMD, SpotBugs, Qodana and CodeQL |
| `tooling/tools/` | Generators, contributor scripts and their documentation |

Gradle's platform and Java library plugins require separate projects.
The asset tool has its own classpath because core uses it during resource
processing and toolkit depends on core. The conventions stay in an
included build so Gradle can resolve them during plugin management.
[ADR-0760](snapshot/adr/0760-repository-tooling-shares-a-gradle-parent.md)

### Optional modules

The `:optional` Gradle project groups opt-in libraries under `optional/`.
The base runtime follows `:widgets` → `:core` → `:native:libgoldberry` → `:common`,
with a direct `:core` → `:common` edge. The base projects have no production
dependency on the opt-in libraries.

| Optional Gradle project | Goldberry API dependencies | Other Goldberry dependencies |
|---|---|---|
| `:optional:camera` | `:optional:media` | `:common` and `:native:libgoldberry` as `implementation`, `:optional:gpu` as `compileOnly` |
| `:optional:emoji` | `:core` | |
| `:optional:gpu` | `:core` and `:widgets` | `:native:libgoldberry` as `implementation` |
| `:optional:html` | `:widgets` | `:native:libgoldberry` as `implementation` |
| `:optional:math` | `:widgets` | `:optional:html` as `compileOnly` for its formula renderer service |
| `:optional:media` | `:widgets` | `:common` and `:native:libgoldberry` as `implementation`, `:optional:gpu` as `compileOnly` |
| `:optional:mic` | `:widgets` | `:common` and `:native:libgoldberry` as `implementation` |
| `:optional:plot` | `:widgets` | |
| `:optional:spell` | `:core` | |
| `:optional:vector` | `:core` and `:widgets` | `:common` as `implementation` |

Media declares `requires transitive static dev.goldberry.gpu` so clients can
use its GPU-facing API when the GPU module is resolved. Media playback and
camera capture can run with GPU absent. `:example` uses the opt-in libraries
and loads spelling as a runtime service. The BOM manages each artifact's
version, and the toolkit POM marks the opt-in libraries as optional.
[ADR-0758](snapshot/adr/0758-optional-libraries-share-a-gradle-parent.md)

The planned `:optional:pdf` project will interpret PDF pages in Java and
use Goldberry's existing rasterizer. It is still at the design stage.
[PDF engine plan](pdf-engine-plan.md)

### 2.1 Package map

A package names the responsibility its types share. Each package's
`package-info.java` describes its role. The module descriptor defines which
packages an application or another Goldberry module can access.

| Project | Entry points |
|---|---|
| `:common` | `dev.goldberry.log` and the native log bridge |
| `:core` | `dev.goldberry` holds the application and window API. The `widget`, `bind`, `css`, `input`, `paint`, `render` and `text` families hold their respective engines and contracts |
| `:widgets` | `dev.goldberry.widgets` contains the catalogue, organized by widget family |
| `:native:libgoldberry` | `dev.goldberry.natives` holds library loading, ABI definitions and bindings organized by native library |
| `:example` | `dev.goldberry.example` builds the Showcase out of the same public APIs an application uses |

The [repository layout](../book/src/contributing/repository.md) describes the
module boundaries and the checks that enforce them.

## 3. Native core

### 3.1 Binding rules (FFM)

The desktop and raster bindings use JDK 25's Foreign Function & Memory API.
The native module owns symbol lookups, C layouts and call handles. Public
widget APIs use toolkit values. Qualified JPMS exports limit access to the
platform APIs the consuming modules need.

Each ABI change updates the bindings and matching compiled layout or
constant probe. The tests compare the native result with Java's layout and
exercise resource loading and ownership against the binary for the target.

### 3.2 Native build and packaging

The CMake superbuild lives in `native/libgoldberry/`. It assembles the desktop
and raster stack, including SDL3, Blend2D, Yoga and HarfBuzz, into
`libgoldberry`. The classifier also carries the platform web-view shim.
Media and Vector have separate CMake builds and native classifiers.
[Building from source](../book/src/contributing/building.md) and
[Testing](testing.md#14-native-layer) describe the contributor commands.

## 4. Backend SPI

SDL3 provides windows, events, display scaling and presentation on the
desktop. The backend reports desktop capabilities such as the clipboard,
popups, tray, file dialogs and GPU. Availability depends on the platform and
video driver. Headless provides the backend for offscreen rendering and
synthetic input.
[Windows, popups and the host](../book/src/guide/windows.md)

## 5. Rendering pipeline

The UI event loop drains input and applies state changes. A frame flushes
the dirty elements, resolves style and layout, then paints and presents.
Hit testing uses the geometry from the painted frame. The paint path
reuses retained render objects and can repaint damage when the surface
preserves the prior frame. The event loop sleeps until work arrives.
[Keeping frames cheap](../book/src/performance/frames.md)

## 6. Text stack

HarfBuzz shapes runs, the JDK provides text segmentation and bidirectional
ordering, and Blend2D draws glyphs. Paragraph layout uses the shaped advances
to place lines and support hit testing, selection and editing. A font book
owns loaded faces. Core supplies bundled faces, and `goldberry-emoji` supplies
the Noto Color Emoji font through a service. Core bundles Lucide icons with
compatibility aliases. [Text, fonts and icons](../book/src/guide/text.md)

## 7. Input

The router sends pointer, wheel, key, committed-text and composition events
through their own paths. A pointer press captures its target. Focus traversal
uses Tab across controls and arrow navigation inside composites. Shortcuts
can name the platform's primary modifier. SDL manages input methods, desktop
drop offers and cursor changes. Editable fields handle composition where the
platform supports it. [Input and focus](../book/src/guide/input.md)

## 8. CSS subset

The style engine owns parsing, selector matching, the cascade, inheritance,
custom properties and paint-time animation. Computed styles feed Yoga and
paint. Geometry flows to widgets through the same layout path in both
inflated and Java-built trees. [Styling](../book/src/guide/styling.md)

## 9. KDL markup

KDL names widgets, properties, values and actions. A `bind=` path uses dotted
names. Models own formatting, derived values and actions. The build generates
the widget catalogue from `@Markup`. A regular JVM build can resolve model
bindings reflectively. A native image uses `@Bind` and `@Action` call sites
generated ahead of time. [Markup](../book/src/guide/markup.md) ·
[Ahead-of-time binding](../book/src/ahead-of-time-binding.md)

## 10. Theming — Nord by default

The bundled themes expose semantic colour, typography, spacing, shape and
motion tokens. Widgets share these tokens and expose styled parts and
interaction state to CSS. The [design system guide](../book/src/guide/design-system.md)
defines the current tokens, sizes and keyboard conventions.

## 11. Widget catalog

Core supplies the widget contract. `:widgets` supplies the main catalogue,
including controls, forms, collections, navigation, overlays and charts.
Optional modules add document views, media and capture, SVG, GPU canvases,
spelling services, scientific plots and TeX formulas. The
[catalogue](../book/src/components/index.md) names the released KDL nodes and
points to their examples. [Scientific plots guide draft](snapshot/plots.md)

## 12. 3D canvas and GPU composition

With `goldberry-gpu` available, a compatible desktop device can present the
CPU-painted UI and GPU layers in paint order. `canvas3d` and video are
producers of such layers. GPU resources belong to their device and are used
on its owning thread. The window uses CPU presentation when GPU presentation
is unavailable. [GPU canvas and composition](../book/src/components/gpu.md)

## 13. Accessibility

The semantics tree supplies roles, names, state and actions for keyboard
behaviour and application tests. Screen-reader bridging is on hold.
[Accessibility decision](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md)

## 14. Testing

Logic and offscreen suites exercise input and lifecycle through their normal
entry points. Native tests verify layouts, loading and raster output. A
module-path launch catches resource and service declaration errors that
classpath tests can miss. [Testing runbook](testing.md) · [Verification](verification.md)

## 15. Distribution

Artifacts use Maven group `dev.goldberry`. Gradle publishes the BOM, required
libraries, optional modules, native classifier jars and the Gradle plugin
with its application marker. The BOM pins versions and the umbrella brings the base
runtime dependencies. Consumer builds choose classifiers for their
deployment targets. Native images of the Showcase are GitHub Release assets.
[Release runbook](releasing.md)

## 16. Milestones

Release deltas live in the [changelog](../CHANGELOG.md). Between releases,
[staging](snapshot/README.md) holds guide material and decisions ready for
promotion. [Project status](status.md) lists current priorities and
[Verification](verification.md) lists the remaining checks.

## 17. Known deferrals & open questions

The [limitations guide](../book/src/overview/limitations.md) covers current
application constraints. [TODO](TODO.md) holds open work.
