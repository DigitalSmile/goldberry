# Goldberry plugin for IntelliJ IDEA and OpenIDE

The first release should let a developer create a counter, follow a button's action into Java, find everywhere its CSS class is used, edit the screen with a live preview, and run the same project on the JVM or as a native executable. Use this one project as the acceptance fixture throughout development.

## Platform and ownership

Target OpenIDE from openide.ru. It shares the IntelliJ Platform with IDEA and has its own marketplace. Maintain one plugin ID and codebase. Pick a pair of IDE builds on a shared platform branch, and ship the same ZIP once it passes installation and workflow tests in both. The baseline should work in IDEA's free feature set and in OpenIDE with Java and Gradle enabled. [OpenIDE compatibility and distribution](https://docs.openide.ru/marketplace/) · [IntelliJ plugin dependencies](https://plugins.jetbrains.com/docs/intellij/plugin-compatibility.html)

Use an independently buildable `tools/idea/` directory for the plugin, starter and integration fixtures. Keep the widget metadata beside the toolkit modules that own the widgets. Compile IDE code for the JVM supported by the oldest IDE build in the matrix. Run Goldberry tooling and the renderer in a separate JDK 25 process. This keeps IDE upgrades, toolkit versions and native library loading independent.

## 1. Prove compatibility with one screen

- Package a minimal plugin, install it in both IDEs, and identify a Goldberry module from its resolved dependencies. Recognize screens through resource references or an explicit **Treat as Goldberry markup** action. A project can contain unrelated KDL and web CSS.
- Try existing KDL language support against Goldberry's corpus, incomplete edits and both distributions. The KDL site marks its linked IntelliJ integration as v1-only. If it cannot supply a compatible syntax tree, implement a small error-recovering parser for Goldberry's KDL 2 subset. Apply it only to recognized files. Keep token ranges and comments for highlighting, navigation and edits. [KDL editor support](https://kdl.dev/#editor-support) · [Goldberry markup grammar](../book/src/guide/markup.md#the-syntax-as-goldberry-reads-it)
- Use the guide's counter as a fixture. Add a Java style-class use, another module with a deliberately identical selector, and an unrelated KDL file. In both IDEs, demonstrate a click from `press="counter.press"` to its annotated method and an offscreen render from the project JDK. This tests the two integration boundaries before expanding the catalogue.

## 2. Ship KDL completion, validation and navigation

Give each participating widget module a versioned, machine-readable schema resource. Generate node names and declaring classes from the same `@Markup` inputs as the woven `WidgetCatalog`. Declare positional arguments, property types and allowed values, child roles, cardinality, name-reference kinds and guide anchors alongside their owners. Share common attributes. The existing catalogue registers factories, while a factory or its parent decides which properties are consumed. For example, the `line-chart` parent reads `x` and `y` on a `point` child. [Markup and inflation](../book/src/guide/markup.md#parsing-and-inflating) · [Widget authoring](../book/src/guide/writing-a-widget.md)

Read metadata from the selected module's resolved jars. Start with a bundled schema for a named, tested release such as 2026.3, which predates the proposed descriptors. Use a project's own descriptors when present. Index local `@Markup` declarations before the first build. For a custom factory with incomplete metadata, offer node navigation and leave its unknown attributes unverified. Keep diagnostics specific to the Goldberry version and optional modules actually in use.

| What the developer clicks | Where it goes |
|---|---|
| A node such as `button` | Widget declaration or dependency source, with the guide section available in Quick Documentation |
| `bind="counter.label"` | Field carrying `@Bind("counter.label")` |
| `press="counter.press"` or a `change=` value | Method carrying the corresponding `@Action`, with argument compatibility checked when the event signature is known |
| An `icon=`, `controller=` or `validator=` name | Statically identifiable `Icons` or `Named` registration |
| Resource literals in `KdlParser.resource(Hello.class, "hello.kdl")` and `Stylesheet.resource(..., Hello.class, "hello.css")` | The file relative to the owning class's package, with reverse usages from the resource back to Java |

Use IntelliJ PSI references for declaration lookup and Find Usages. Follow the owning screen's models and resource scope where provable. Offer a chooser for ambiguous declarations and distinguish unresolved dynamic wiring from a proven typo. Test partial documents, slashdash comments, repeated keys, parent-read attributes and a custom widget. Compare valid and invalid fixtures with the actual parser and inflater. [References and resolve](https://plugins.jetbrains.com/docs/intellij/references-and-resolve.html)

## 3. Connect CSS, KDL and Java

Index individual selector tokens in Goldberry sheets and individual names in KDL `class` and `id` attributes. For Java, resolve the called API first. Begin with `Attributes.NONE.classes("primary", "compact")`, ID setters and compile-time constants used at those sites. Use a small selector scanner with source ranges for the shared baseline. Rich CSS PSI can improve editor integration where installed. Core searches must also work with the optional CSS plugin absent.

**Acceptance example.** From `.primary`, Find Usages returns the `primary` token in `class="primary compact"` and the matching Java argument. It skips comments, an unrelated `"primary"` label, and the other module's unreferenced stylesheet. From the KDL token, Go to Declaration lists all applicable rule locations, including light and dark variants. If a sheet is loaded dynamically, allow the user to associate it with the screen. A class can also act as a runtime marker, so a missing CSS rule alone is insufficient evidence of an error. [Goldberry styling](../book/src/guide/styling.md) · [IntelliJ Find Usages](https://plugins.jetbrains.com/docs/intellij/find-usages.html)

## 4. Generate a runnable project and launch both targets

Add **New Project → Goldberry Application** using the framework project wizard. Ask for project name, Java package, JDK and Goldberry version. Start with a Gradle wrapper, JDK 25 toolchain, version-aligned BOM and weave plugin, host native dependencies, JPMS descriptor, counter model and actions, KDL, CSS and one offscreen test. Use the same starter in IDE tests and command-line CI. [New Project Wizard API](https://plugins.jetbrains.com/docs/intellij/new-project-wizard.html) · [First Java application](../book/src/getting-started/first-java-application.md)

| Action | Implementation and acceptance |
|---|---|
| **Run / Debug JVM** | Delegate to the selected module's Gradle application run. Inherit its JVM arguments, module path, native access and macOS first-thread flag. Verify the counter increments and a breakpoint in the action is hit. |
| **Build and Run Native** | Generate a reproducible native build task and a task that launches its declared output. Use GraalVM for JDK 25, enable model weaving for the native build and ship verified starter metadata for its KDL, CSS and native resources. Expose metadata tracing separately for applications that extend the starter. Verify a fresh executable opens and its button updates the label. |
| **Existing project** | Discover suitable tasks from the imported Gradle model and allow task overrides per module. Show which requirement is missing, such as a host classifier, GraalVM or a native build task. Offer JVM run independently. |

Persist the module, arguments, working directory and environment in the run configuration. Delegate process output and cancellation to the IDE's execution console. Exercise the generated wrapper outside either IDE, including on Windows, and run native smoke tests on supported hosts. [Run configurations](https://plugins.jetbrains.com/docs/intellij/run-configurations.html) · [Goldberry weaving](../book/src/ahead-of-time-binding.md#gradle) · [First native application](../book/src/getting-started/first-native-application.md)

## 5. Preview KDL with the Goldberry renderer

Add a split source/preview editor. The IDE sends unsaved KDL and CSS, resource identities, stylesheet order, viewport and theme to a reusable worker. The worker runs the matching toolkit with the host's native classifier, parses with `KdlParser`, inflates with `Widgets.inflater` and renders with `Offscreen`. The response carries an image or a diagnostic tied to the document revision. The Showcase's `MarkupPreview` and `LivePreview` demonstrate inflation and last-good behavior. Keep the IDE worker independent of Showcase classes. [Offscreen rendering](../book/src/guide/testing.md#pictures) · [Showcase preview](../example/src/main/java/dev/goldberry/example/ui/application/MarkupPreview.java)

Start with standard widgets, the toolkit theme, application CSS and the documented lenient binding fallback. Build the default worker's classpath from known toolkit artifacts so catalogue discovery loads only their providers. A button or text node should preview before the application model is complete. Show explicit placeholders for unsupported native surfaces and missing custom widgets. For custom widgets, icons, validators and realistic state, add an opt-in preview fixture in a trusted project. Load the project's output and service providers in that fixture worker.

**Acceptance example.** Editing a rule changes the unsaved screen in both IDEs. Breaking the KDL leaves the last successful image visible with a source-linked diagnostic. Fixing it clears the error. Debounce edits, discard stale replies and restart the worker when classpath or toolkit version changes. Compare a fixed-size light and dark render with the same fixture rendered from a headless test. Surface missing renderer dependencies with the applicable module and classifier.

## Additions worth building

| Priority | Feature | What the developer gains |
|---|---|---|
| First release | Create missing binding or action | From a misspelled or missing `press=`, choose a known action or generate an annotated method in the selected model's action record. Offer the correct signature for a change event. |
| First release | Widget examples in Quick Documentation | See accepted properties and a runnable KDL example at the caret. Insert a valid child for the current parent without opening the catalogue. |
| Next | Cross-language rename | Rename an action key or CSS class once, with a diff of precise KDL, Java and CSS edits. Preserve other class tokens and report ambiguous or dynamically constructed names. |
| Next | Preview picker and style inspector | Click a rendered widget to jump to its KDL node and inspect bounds, matched selectors and the winning declaration. Budget for source mapping and cascade provenance in the renderer. |
| Next | Generate a regression test from the preview | Save the current viewport, theme and sample data as an `Offscreen` JUnit test with a reference image. Let the developer add a semantic assertion, such as finding the Save button by role and name. |

## Delivery order

1. **Compatibility prototype.** Install one ZIP, navigate one action and render one fixture on both IDEs. Record the exact builds, KDL parser choice and IDE bytecode target.
2. **Editor alpha.** Deliver the schema, KDL references and CSS usages. Gate it on parser parity fixtures, real Showcase documents and searches that distinguish identically named symbols in different modules.
3. **Project beta.** Deliver the wizard and both launch modes. Build the generated starter in a clean directory, exercise JVM debugging, then build and run the native image on a machine with GraalVM.
4. **Preview and release.** Deliver the split editor and last-good diagnostic behavior. Run Plugin Verifier for the IDEA build range and install the release ZIP in actual IDEA and OpenIDE builds. Repeat the counter workflow with optional CSS support disabled. Publish the tested build ranges through the JetBrains and OpenIDE marketplaces. [Plugin Verifier](https://plugins.jetbrains.com/docs/intellij/verifying-plugin-compatibility.html) · [OpenIDE marketplace](https://docs.openide.ru/marketplace/)
