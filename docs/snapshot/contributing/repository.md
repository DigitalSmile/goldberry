# Repository layout

<p class="gb-lede">The source tree groups native projects under <code>native/</code>, opt-in libraries under <code>optional/</code>, and build tooling under <code>tooling/</code>.</p>

## The modules

`settings.gradle` lists the Gradle projects. The base runtime uses
`:common`, `:native:libgoldberry`, `:core` and `:widgets`. The `:native`
parent groups the bindings and native-image tooling.

| Gradle project | Artifact or plugin ID | What it holds |
|---|---|---|
| `:native:libgoldberry` | `goldberry-natives`, plus platform classifiers | FFM bindings and the CMake build that produces `libgoldberry` |
| `:native:weaver` | `goldberry-weaver` | Catalog generation and ahead-of-time binding |
| `:native:gradle-plugin` | `dev.goldberry.application` | Widget catalogues and model binding for applications and libraries, plus desktop launch and packaging tasks for applications |

Build the native library with `./gradlew :native:libgoldberry:cmakeBuild`.
The `:optional` parent groups the opt-in libraries, each with its own
artifact under `dev.goldberry`.

| Gradle project | Artifact | What it holds |
|---|---|---|
| `:optional:camera` | `goldberry-camera` | SDL camera capture and a view backed by media's picture source |
| `:optional:emoji` | `goldberry-emoji` | The Noto Color Emoji font provider |
| `:optional:gpu` | `goldberry-gpu` | The GPU compositor and `canvas3d` |
| `:optional:html` | `goldberry-html` | Markdown and HTML rendering |
| `:optional:math` | `goldberry-math` | TeX formulas in standalone views and Markdown |
| `:optional:media` | `goldberry-media` | Audio and video playback, with `natives-<target>` classifiers |
| `:optional:mic` | `goldberry-mic` | SDL microphone capture and audio visualization |
| `:optional:plot` | `goldberry-plot` | Scientific plots |
| `:optional:spell` | `goldberry-spell` | The Hunspell provider |
| `:optional:vector` | `goldberry-vector` | SVG rendering, with `natives-<target>` classifiers |

Use the full Gradle path for project-specific tasks, for example
`./gradlew :optional:media:testWithoutGpu`. Register a new opt-in library
under `:optional` in `settings.gradle`, add it to `PublishedModules` and
apply `goldberry.publish` to the child project. The BOM picks up its version
constraint and the toolkit POM lists the artifact as optional.

### Build and distribution tooling

| Path | Gradle project or role |
|---|---|
| `tooling/assets/` | `:tooling:assets` prepares bundled resources |
| `tooling/bom/` | `:tooling:bom` publishes the `goldberry-bom` platform |
| `tooling/toolkit/` | `:tooling:toolkit` publishes the `goldberry` umbrella |
| `tooling/build-logic/` | The `:build-logic` included build supplies conventions and repository checks |
| `tooling/config/` | Static analysis profiles, rules and baselines |
| `tooling/tools/` | Generators and contributor scripts |

Run the included build's checks with `./gradlew :build-logic:test`.
