# Status

The stable release is [2026.3](https://github.com/DigitalSmile/goldberry/releases/tag/v2026.3).
Development targets `2026.4-SNAPSHOT`. See [TODO](TODO.md) for implementation
work, [Verification](verification.md) for checks and results, and the
[release staging manifest](snapshot/README.md) for queued guide changes and
decisions.

| Area | State | Details |
|---|---|---|
| Foundation and desktop runtime | JDK 25, two backends and four published native targets | [Architecture](ARCHITECTURE.md), [native artifacts](#native-artifacts) |
| M1 desktop resize | The 60 fps target remains open | [Desktop resize measurements](verification.md#desktop-resize-measurements) |
| Widgets, style and desktop shell | KDL and CSS, keyboard and pointer input, menus, overlays, forms, charts and data views | [Component guide](../book/src/components/index.md) |
| GPU | GPU composition on supported devices, canvas rendering, ray tracing and upscaling | [GPU guide](../book/src/components/gpu.md) |
| Optional content | HTML and Markdown, emoji, media, capture, SVG, spelling, scientific plots and TeX formulas | [Module map](ARCHITECTURE.md#optional-modules) |
| PDF viewer | Design accepted. The first implementation milestone is an attachment thumbnail from the optional AWT-free Java engine. | [Engine plan](pdf-engine-plan.md), [ADR-0765](snapshot/adr/0765-pdf-pages-are-interpreted-in-java.md) |
| Accessibility | Semantics tree used by widgets and application tests. Platform screen-reader bridge on hold. | [ADR-0440](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md) |

## Current development

- **Qodana.** Image lookup reads each weak owner once, compares live
  owners by identity and discards cleared entries.
  [Inspection and import checks](verification.md#qodana-project-import)
- **Test and dependency audit.** The [25 findings](test-and-dependency-audit.md)
  led to isolated image requests, bounded process and decoder tests, frame
  and queue synchronization, two-mode coverage and focused package moves.
  [Image ownership](snapshot/adr/0808-image-requests-share-pixels-within-a-resource-owner.md) ·
  [Coverage](snapshot/adr/0809-coverage-pairs-probes-with-the-tested-classes.md) ·
  [Verification](verification.md#audit-fixes)
- **Snapshot and Qodana.** HTML and Vector verify the uploaded macOS
  classifiers on their respective build runners. Hot reload checks event
  paths and reads the previous parse error once per failure.
  [ADR-0804](snapshot/adr/0804-macos-verifies-html-and-vector-on-the-build-runner.md) ·
  [Verification](verification.md#macos-classifiers-and-hot-reload-inspections)
- **December 12 CI.** The Gradle plugin declares its execution task's
  cache policy and checks hosted executable permissions with named masks.
  The renderer reuses inline formulas across unchanged Markdown frames.
  [Checks and hosted follow-up](verification.md#december-12-ci)
- **Gradle downloads.** All three build roots allow four attempts on
  transient repository failures. HTML and chart tests use
  the jqwik API and engine directly.
  [ADR-0797](snapshot/adr/0797-gradle-handles-dependency-download-retries.md) ·
  [Qodana import checks](verification.md#qodana-project-import)
- **December 12 audit.** Markdown task edits preserve supplementary characters,
  chart tick searches have a bounded range, and capture threads release their
  own streams. Microphone listeners get independent sample views.
  [ADR-0786](snapshot/adr/0786-capture-threads-release-their-devices.md) ·
  [Verification](verification.md#december-12-audit)
- **Field menus and privacy.** Open text menus recheck permissions and
  spelling targets. Spell checker warnings omit field text. The site and
  guide stop analytics when a tab withdraws the shared grant.
  [Menu and spelling decision](snapshot/adr/0787-text-menus-recheck-the-current-field.md) ·
  [Consent decision](snapshot/adr/0788-analytics-withdrawal-stops-the-current-counter.md) ·
  [Verification](verification.md#field-menus-spelling-and-analytics-consent)
- **Single-instance launches.** The launcher resolves files in the sending
  directory. Local launches reuse the owner's socket, and stalled transfers
  expire so the next launch can reach the window.
  [ADR-0789](snapshot/adr/0789-single-instance-launches-share-one-lock-channel.md) ·
  [Verification](verification.md#single-instance-handoff)
- **Large inputs and desktop shortcuts.** Single-line paste preserves
  indentation without repeated scans. External subtitles have a 16 MiB
  limit. Parsed HTML keeps at most 128 elements open. Shortcut workers
  refuse pending registrations when they stop.
  [ADR-0790](snapshot/adr/0790-external-subtitles-and-html-have-input-limits.md) ·
  [Verification](verification.md#large-inputs-and-desktop-shortcuts)
- **Text input and forms.** Each window manages text input across focus
  changes and rebuilds. Lists ignore superseded focus requests. Required
  dates, multiple selections and autocomplete fields check the control's
  value. Keyed autocomplete fields retain edits when moved.
  [ADR-0791](snapshot/adr/0791-fields-validate-the-controls-value.md) ·
  [Verification](verification.md#text-input-focus-and-field-validation)
- **Dates, times and option selection.** Default date fields keep the full
  year. Built-in formats reject invalid days and times. Pickers check range
  endpoints and fallback times, and autocomplete respects disabled choices.
  [Audit progress](ponytail-audit.md#progress) ·
  [ADR-0792](snapshot/adr/0792-pickers-validate-the-displayed-value.md) ·
  [Verification](verification.md#dates-times-and-option-selection)
- **Unicode editing and text area scrolling.** Plain and rich text keep
  whole characters when placing a selection or deleting a word. A focused
  text area keeps its position after a wheel or scrollbar movement.
  [ADR-0793](snapshot/adr/0793-word-edits-preserve-whole-graphemes.md) ·
  [Verification](verification.md#unicode-editing-and-text-area-scrolling)
- **Form values and controls.** Code completion follows the current type
  and length. Date ranges accept custom separators, time keys stay on visible
  wheels and validation failures require messages. Free text stays visible
  in selects and the knob's wheel follows its keyboard steps.
  [ADR-0794](snapshot/adr/0794-code-completion-belongs-to-the-edit.md) ·
  [Verification](verification.md#form-values-and-controls)
- **Hosted archives and bytecode weaving.** Hosted Unix executables can
  use the worker's full TAR record padding. The weaver names stale callers,
  rejects interface factories and checks indirect model inheritance before
  writing classes.
  [ADR-0795](snapshot/adr/0795-the-weaver-checks-incremental-setter-calls.md) ·
  [Verification](verification.md#hosted-archives-and-bytecode-weaving)
- **Notifications and subscriptions.** Nested writes queue their own
  listener snapshots. Closing a subscription removes only that registration.
  Invalid imports leave the personal dictionary and its revision unchanged.
  [ADR-0796](snapshot/adr/0796-listeners-follow-registration-and-write-order.md) ·
  [Verification](verification.md#notifications-subscriptions-and-dictionary-imports)
- **Hot reload and drag offers.** Saving a watched file takes effect even
  while a neighbouring log changes. Returning to the last good text clears
  the error. A Showcase picture reaches a file manager as one named file.
  Desktop targets can request custom UTF-8 bytes by the `UTF8_STRING` alias.
  [Watch events](snapshot/adr/0798-only-watched-files-delay-hot-reload.md) ·
  [Drag files](snapshot/adr/0799-explicit-files-define-a-drag-offer.md) ·
  [Verification](verification.md#hot-reload-and-drag-offers)
- **Media streams.** HTTP playback follows complete ranges without using
  reconnect attempts. WAV playback reads complete frames and skips padded
  metadata on forward-only sources.
  [ADR-0800](snapshot/adr/0800-stream-readers-follow-declared-lengths.md) ·
  [Verification](verification.md#http-ranges-and-forward-only-wav)
- **Captions and capture.** A subtitle file or a request to hide captions
  supersedes older embedded cues and selections. WebVTT comments and cues
  with overflowing times stay out of playback. Each FFmpeg process starts
  with fresh timing. Capture listeners receive changes in order even when
  another listener changes the status.
  [Subtitle selection](snapshot/adr/0801-subtitle-changes-invalidate-older-work.md) ·
  [Capture status](snapshot/adr/0802-capture-status-listeners-hear-changes-in-order.md) ·
  [Verification](verification.md#captions-capture-notifications-and-decoder-seeking)
- **Synthetic capture.** Splitting a time step preserves camera pictures,
  microphone blocks and timestamps. Closing or losing a camera from its
  callback stops the current advance. Recording block durations are checked
  before rounding to whole frames.
  [ADR-0803](snapshot/adr/0803-synthetic-capture-follows-elapsed-time.md) ·
  [Verification](verification.md#synthetic-capture-and-time-conversion)
- **GPU transfers and native desktop services.** Composited windows and
  raster textures release paint mappings before upload and retain pixels
  across remaps. Texture uploads reject misaligned offsets. Invalid
  clipboard offers release their memory, and native library discovery
  honours explicit paths. Tray handlers drain queued changes on exit
  and incomplete replacement menus leave no stray rows.
  [ADR-0805](snapshot/adr/0805-upload-mappings-end-before-the-copy.md) ·
  [Verification](verification.md#gpu-transfers-and-native-desktop-services)
- **Window ownership and headless events.** Popup owners and window
  parents must be open in the same backend. Headless windows apply each
  resize as it arrives. Empty clipboard writes clear text and formats,
  and invalid offers preserve both. Ray tracing normalises even the
  smallest and largest finite directions using double precision.
  [ADR-0806](snapshot/adr/0806-window-ownership-stays-within-one-backend.md) ·
  [Verification](verification.md#window-ownership-resizes-clipboard-and-directions)
- **December 12 audit complete.** All [128 findings](ponytail-audit.md#progress)
  have fixes. The last batch covers chart labels and navigation, measured
  lists, markup, plural messages, image rendering, live captions, failed
  writes and native cleanup. Tests compile the staged guide examples and
  check both forms before and after the first edit.
  [ADR-0807](snapshot/adr/0807-background-rasters-follow-the-latest-view-size.md) ·
  [Verification](verification.md#remaining-december-12-audit-findings)
- **TeX formulas.** `goldberry-math` provides `math-view` and inline formulas
  in opt-in Markdown. Showcase's Markdown screen exercises both forms.
  [Guide draft](snapshot/math.md) · [Verification](verification.md#tex-formulas-and-markdown)
- **Qodana.** The TeX symbol table uses explicit type arguments for its
  factory call. [Verification](verification.md#tex-parser-quality-gate)
- **Snapshot CI.** The keypad plus key has a global shortcut mapping. The
  five quality-gate warnings from the same commit have source fixes.
  [Verification](verification.md#snapshot-shortcut-and-quality-gate-regressions)

- **Scientific plots.** `goldberry-plot` provides scatter plots, histograms,
  heatmaps, contour plots and box plots through Java and KDL. Showcase's Plots
  screen demonstrates all five, including shared inspection, pan and zoom.
  [Guide draft](snapshot/plots.md) ·
  [Verification](verification.md#scientific-plot-types-and-viewport)
- **Chart dashboard.** Showcase's Charts screen demonstrates adding, editing
  and removing cards. The application owns the editor and chart configuration.
  [Guide draft](snapshot/charts.md#chart-dashboard) ·
  [Verification](verification.md#chart-dashboard)
- **Comparison and schedule charts.** Waterfall, bullet, state timeline and
  Gantt charts are available in the Charts Showcase and its dashboard editor.
  [Guide draft](snapshot/charts.md#waterfall-chart) ·
  [Verification](verification.md#comparison-and-schedule-charts)
- **Document views.** `HtmlLayoutView` is available as an opt-in Java widget.
  Showcase's HTML screen can open an offline preview and uses `HtmlView`
  when the classifier is absent. Large Markdown documents can use a
  sectioned or continuous virtual preview. HTML and Markdown also support
  named sources and syntax highlighting.
  [Document guide draft](snapshot/components/content.md)
- **UI sound.** Core exposes short PCM effects through an application-owned
  SDL player. [Sound guide draft](snapshot/components/media.md#short-ui-sounds)
- **Build and desktop.** The December dependency refresh updates the Gradle
  wrapper, analysis tools and native pins. Tooling, native bindings and
  optional libraries have separate Gradle parents.
  [Architecture and module map](ARCHITECTURE.md)
- **Release and site.** The landing page uses the stable release's download
  tag and coordinates. New guide text and decisions are staged for promotion.
  [Release staged work](snapshot/README.md) · [Site maintenance](../site/README.md)
- **IDE tooling.** The development `goldberry-gradle-plugin` adds
  `dev.goldberry.application` for local JVM launches with the matching BOM
  and host classifiers. JVM distributions include the selected platforms'
  core and optional Media and Vector classifiers with platform-aware
  launchers. Host executable tasks stage an independently woven application
  jar and compose generated resource registrations with application and
  toolkit metadata. The counter compiles, runs and traces on Linux x64.
  `goldberryBuildTargets` drives the optional counter workflow and verifies
  revision and smoke records before collecting hosted outputs. The publication
  rehearsal verifies both Maven markers and clean Groovy and Kotlin consumers.
  Live hosted runs, cross-platform verification, Central publication and the
  IntelliJ IDEA and OpenIDE wizard remain open.
  [Gradle plan](gradle-plugin-plan.md) ·
  [Plugin guide](snapshot/goldberry-gradle-plugin.md) ·
  [IDE plan](ide-plugin-plan.md) · [Verification](verification.md#phase-5-plugin-publication-verification)
- **Downstream work.** The 2026.3 audit found ten implemented Lantern
  requests, one packaging answer and one declined request. Tessera can
  use the Weaver and Gradle plugin, rich input, capture, SVG and spelling.
  [Remaining downstream work](gaps/goldberry-gaps-plan.md#open-work)

## Native artifacts

The core, Media and Vector workflows each build four native classifiers on
matching targets. The Linux artifacts use the manylinux 2.28 glibc floor.
[CI matrix](verification.md#ci-matrix)

| Target | Runner | Core library |
|---|---|---|
| `linux-x64` | Ubuntu 24.04 with `manylinux_2_28_x86_64` | `libgoldberry.so` |
| `linux-aarch64` | Ubuntu 24.04 ARM with `manylinux_2_28_aarch64` | `libgoldberry.so` |
| `macos-aarch64` | macOS 15, with macOS 14 as the deployment floor | `libgoldberry.dylib` |
| `windows-x64` | Windows Server 2022 with MSVC | `goldberry.dll` |
