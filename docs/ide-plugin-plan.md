# Goldberry plugin for IntelliJ IDEA and OpenIDE

The first release should let a developer create a counter, follow a button's action into Java, find everywhere its CSS class is used, edit the screen with a live preview, and run the same project on the JVM or as a native executable. Use this one project as the acceptance fixture throughout development.

## Platform and ownership

Target OpenIDE from openide.ru. It shares the IntelliJ Platform with IDEA and has its own marketplace. Maintain one plugin ID and codebase. Pick a pair of IDE builds on a shared platform branch, and ship the same ZIP once it passes installation and workflow tests in both. The baseline should work in IDEA's free feature set and in OpenIDE with Java and Gradle enabled. [OpenIDE compatibility and distribution](https://docs.openide.ru/marketplace/) · [IntelliJ plugin dependencies](https://plugins.jetbrains.com/docs/intellij/plugin-compatibility.html)

Keep the application build plugin in the existing `:native:gradle-plugin` project. Use an independently buildable `tooling/idea/` directory for the IDE integration. Share the Gradle consumer fixture with the project wizard. Keep the widget metadata beside the toolkit modules that own the widgets. Compile IDE code for the JVM supported by the oldest IDE build in the matrix. Run Goldberry tooling and the renderer in a separate JDK 25 process.

## 0. Make a standalone Gradle application work first

Add a second plugin ID, provisionally `dev.goldberry.application`, to the published Gradle plugin project. It should apply Gradle's `application` plugin and Goldberry's existing `dev.goldberry.weave` plugin. Library authors can keep applying the weave plugin on its own. Read the main class and JPMS module from Gradle's existing `application` block. Start with the guide's counter in a standalone consumer build that resolves published coordinates from a test Maven repository. [Current plugin declarations](../native/gradle-plugin/build.gradle) · [First Java application](../book/src/getting-started/first-java-application.md)

| Increment | Build contract | Acceptance |
|---|---|---|
| Host JVM run | Align the toolkit, weaver and classifiers to one Goldberry release through the BOM and the weaver version setting. Add the core native classifier for the running OS and architecture. Supply the JVM native-access and macOS first-thread flags. | On an ordinary JDK 25, `./gradlew run` opens the counter using packaged libraries. Unsupported hosts get a diagnostic listing the published targets. |
| Optional libraries and distribution | For media and vector, add the matching `natives-<target>` classifier when a feature is selected, including features pulled in by modules such as camera. Use lazy Gradle dependency configuration. Keep the host default for local runs, and let portable JVM distributions declare an explicit target list. | A core-only app resolves no media or vector classifiers. A camera app obtains the required media library. Check the dependency graph and packaged files for all four published classifier targets. |
| Host native executable | Prototype the official GraalVM Native Build Tools plugin for `nativeCompile` and `nativeRun`. Make image compilation depend on weaving and the jar that contains the resulting classes. Reproduce the Showcase split between application modules on the module path and host native classifier jars on the image classpath. Include application KDL and CSS as resources, retain jar-supplied FFM metadata and allow an explicit tracing run for application-specific reachability. Request GraalVM for JDK 25 and the host linker only for native work. | On a matching runner, `./gradlew nativeCompile` produces an executable and `./gradlew nativeRun` launches it. The counter loads its KDL, applies its CSS and responds to its bound action without a library path override. Rebuild after a model or stylesheet edit and verify the updated behavior. |

The first technical question is whether the upstream Gradle tasks can express Goldberry's module path, classifier classpath and woven jar together. Inspect the actual image invocation and run the executable. If the supported upstream API cannot express the layout, wrap the existing Showcase compiler invocation in a typed Gradle task and retain the same consumer commands. Keep source-checkout tasks such as native library staging out of the consumer build. Build an executable on a matching runner for each OS and architecture claimed for native support. [Showcase build](../example/build.gradle) · [Goldberry native packaging](../book/src/native.md#the-natives-jar-is-a-module) · [GraalVM Gradle plugin](https://graalvm.github.io/native-build-tools/latest/gradle-plugin)

### Build for another desktop

Let a developer on Linux request a Windows executable and receive the tested `.exe` in the local build directory. Expose one target selector in Gradle and the IDE. Its two output formats have different build requirements.

| Output | Where the build runs | What the developer receives |
|---|---|---|
| JVM distribution | Any supported development host can assemble the application jars, launch scripts and published classifiers for the requested targets. Resolve distribution dependencies independently of the local run classpath. | A ZIP with the selected native libraries. The destination machine supplies JDK 25. |
| GraalVM executable | Compile on the local host when it matches the target. For other targets, run the same Gradle task on a configured builder with the requested OS, CPU, GraalVM 25 and linker. | One executable per target under `build/goldberry/targets/<target>/`, with the Windows `.exe` suffix and Unix executable permissions preserved. |

Use the target identifiers already published by Goldberry. The Showcase image workflow has jobs for `linux-x64`, `windows-x64` and `macos-aarch64`. Goldberry also publishes a `linux-aarch64` library classifier and runs layout checks on an ARM runner. Add an ARM application-image job and exercise the counter there before advertising that fourth executable target. Consumer builds resolve the toolkit's published libraries. Changes to `libgoldberry` itself go through its target-native CMake and ABI verification lanes. [Showcase image matrix](../.github/workflows/showcase.yml) · [Linux native and layout matrix](../.github/workflows/linux.yml) · [Native build decision](../book/src/adr/0012-native-ci-runners-with-a-pinned-glibc.md)

**Proposed interface.** From Linux, `./gradlew goldberryBuildTargets -Pgoldberry.targets=windows-x64,macos-aarch64` requests both executables. Keep `nativeCompile` as the single-host build invoked by each worker. Start with an optional GitHub Actions workflow for consumer projects. Check builder availability up front, dispatch the selected targets for the same pushed commit, and have each job verify its OS and architecture before resolving classifiers. Show the revision being built and flag local edits that the remote checkout would omit. Each job builds and runs a bounded smoke test. Return its log and artifact by run ID, report failures per target, and collect successful outputs without overwriting a sibling target. The **Build for Targets** action in IDEA and OpenIDE calls this Gradle task.

**Acceptance.** From Linux, request a Windows build, run the counter on the Windows runner using its embedded KDL, CSS and native library, then retrieve the matching `.exe` locally. Repeat for macOS. Test an unavailable runner and a partial matrix failure. For portable JVM ZIPs, unpack each on a destination machine and launch with a stock JDK 25.

General single-host desktop cross-compilation is outside GraalVM 25's documented build path. For a local-only Linux ARM64 option, a later experiment can run the ARM64 GraalVM toolchain in an emulated Linux environment. Measure the build cost and exercise the resulting binary on real ARM hardware before offering that option. [GraalVM 25 Native Image prerequisites](https://www.graalvm.org/jdk25/reference-manual/native-image/) · [Upstream cross-compilation issue](https://github.com/oracle/graal/issues/407) · [Docker emulation](https://docs.docker.com/build/building/multi-platform/#qemu)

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

Add **New Project → Goldberry Application** using the framework project wizard. Ask for project name, Java package, JDK and Goldberry version. Generate the tested Gradle starter from phase 0, including its wrapper, application plugin, JPMS descriptor, counter model and actions, KDL, CSS and one offscreen test. Use the same starter in IDE tests and command-line CI. [New Project Wizard API](https://plugins.jetbrains.com/docs/intellij/new-project-wizard.html) · [First Java application](../book/src/getting-started/first-java-application.md)

| Action | Implementation and acceptance |
|---|---|
| **Run / Debug JVM** | Delegate to the selected module's Gradle application run. Inherit its JVM arguments, module path, native access and macOS first-thread flag. Verify the counter increments and a breakpoint in the action is hit. |
| **Build and Run Native** | Invoke the application plugin's `nativeRun` task for the selected module. It builds and launches the declared executable. Offer `nativeCompile` separately for a build without a launch. Verify the fresh executable opens and its button updates the label. |
| **Build for Targets** | Select the output format and destinations, show the selected builders, then invoke Gradle. For executables, link each result to its local artifact and target-side smoke-test log. |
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

1. **Gradle application plugin.** Run the standalone counter on a stock JDK 25 and as a native executable on a matching GraalVM runner. Exercise the build using Gradle TestKit and a clean consumer directory.
   Then request a Windows executable from Linux and collect its tested artifact using the same consumer build.
2. **IDE compatibility prototype.** Install one ZIP, navigate one action and render the Gradle fixture on both IDEs. Record the exact builds, KDL parser choice and IDE bytecode target.
3. **Editor alpha.** Deliver the schema, KDL references and CSS usages. Gate it on parser parity fixtures, real Showcase documents and searches that distinguish identically named symbols in different modules.
4. **Project beta.** Expose the Gradle starter through the wizard and its tasks through both launch modes. Exercise JVM debugging and native launch from each IDE.
5. **Preview and release.** Deliver the split editor and last-good diagnostic behavior. Run Plugin Verifier for the IDEA build range and install the release ZIP in actual IDEA and OpenIDE builds. Repeat the counter workflow with optional CSS support disabled. Publish the tested build ranges through the JetBrains and OpenIDE marketplaces. [Plugin Verifier](https://plugins.jetbrains.com/docs/intellij/verifying-plugin-compatibility.html) · [OpenIDE marketplace](https://docs.openide.ru/marketplace/)
