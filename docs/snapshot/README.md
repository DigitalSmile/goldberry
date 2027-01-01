# Release staging

Between releases, put new or changed guide sections here and record the
target chapter, heading and merge order in this file. Put new architecture
decisions in `adr/` using the [decision template](../../book/src/adr/0000-template.md).
Take the next unused number across the published log, staged files and
[retired numbers](../../book/src/adr/retired.md).

The last batch has moved into the book and the changelog. The
[previous manifest](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/README.md)
records its original fragments and destinations.

## Next batch

1. Move [ADR-0757](adr/0757-the-site-pins-showcase-downloads-to-the-release.md)
   to `book/src/adr/` and add it to the release topic in the decision index.
2. Move [ADR-0758](adr/0758-optional-libraries-share-a-gradle-parent.md) to
   `book/src/adr/` and index it with the build and module decisions. Update
   its link to the architecture document for the published location.
3. Move [ADR-0759](adr/0759-native-bindings-and-build-tools-share-a-gradle-parent.md)
   to `book/src/adr/` and index it with the build and module decisions. Update
   its link to the architecture document for the published location.
4. Move [ADR-0760](adr/0760-repository-tooling-shares-a-gradle-parent.md)
   to `book/src/adr/` and index it with the build and module decisions. Update
   its link to the architecture document for the published location.
5. Merge the [native, optional and tooling tables](contributing/repository.md#the-modules)
   into `book/src/contributing/repository.md`. Replace the lede and the
   rows for the moved projects, and add `native/`, `optional/` and `tooling/` to
   **Where things are**. Add the `:optional:` prefix to Gradle paths and
   the `optional/` prefix to checkout paths in these sections.
   - [Tests as drift guards](../../book/src/contributing/repository.md#tests-as-drift-guards)
   - [The GPU tests](../../book/src/contributing/testing.md#the-gpu-tests)
   - [The two commands](../../book/src/native.md#the-two-commands)
   - [Shaders](../../book/src/components/gpu.md#shaders)
   - [The benchmark lane](../../book/src/performance/measuring.md#the-benchmark-lane)
6. Apply the native project paths in the same sections and in
   [Building from source](../../book/src/contributing/building.md).
   Replace the former `:natives` Gradle path with `:native:libgoldberry`.
   The filesystem paths start with `native/libgoldberry/` or
   `native/gradle-plugin/`. The weaver lives in the latter project.
   Add the [PipeWire instructions](contributing/building.md#linux) under
   **Linux** before the desktop integration notes.
7. Update the distribution, testing and contributor chapters to use Gradle
   paths `:tooling:assets`, `:tooling:bom` and `:tooling:toolkit`. Paths to
   files in the included build, analysis configuration and scripts start
   with `tooling/build-logic/`, `tooling/config/` and `tooling/tools/`.
   Keep the included build task prefix `:build-logic:`.
8. Move [ADR-0761](adr/0761-windows-credential-targets-preserve-key-identity.md)
   to `book/src/adr/` and index it with the platform integration decisions.
9. Move [ADR-0762](adr/0762-the-window-runtime-releases-its-own-resources.md)
   to `book/src/adr/` and index it with the desktop runtime decisions.
10. Add [the Windows credential paragraph](guide/windows.md#secrets) to
    `book/src/guide/windows.md` under **Secrets**.
11. Add [the capture and hover paragraphs](guide/input.md#a-press-captures-the-pointer)
    to `book/src/guide/input.md` under **A press captures the pointer**.
12. Move [ADR-0763](adr/0763-the-gradle-wrapper-verifies-its-distribution.md)
    to `book/src/adr/` and index it with the build and module decisions.
13. Move [ADR-0764](adr/0764-lucide-aliases-keep-existing-icon-names-valid.md)
    to `book/src/adr/` and index it with the assets decisions.
14. Merge [the Lucide update](guide/icons.md) into the **Icons** sections of
    `book/src/guide/text.md` and `book/src/guide/design-system.md`. Update the
    bundled count and describe name lookup before promoting the new guide text.
15. In `book/src/contributing/testing.md`, describe Nightly's current schedule.
    A successful scheduled run satisfies the current commit. A failed or
    cancelled run can run again on the next schedule. Manual dispatch always runs.
16. Update **Advisory dashboards** in [the contributor testing guide](../../book/src/contributing/testing.md#advisory-dashboards).
    Describe that the CodeQL workflow analyzes Java/Kotlin compilation and
    publishes alerts separately from Gradle verification. Qodana has its own
    inspection profile and gates new Critical and High findings against its
    baseline. Link the [CodeQL reproduction](../testing.md#codeql-and-github-code-scanning)
    and [Qodana reproduction](../testing.md#reproduce-a-hosted-run-locally) instructions.
17. Move [ADR-0765](adr/0765-pdf-pages-are-interpreted-in-java.md) to
    `book/src/adr/` and index it under **Text, documents and spelling**.
    Make its link to [ADR-0690](../../book/src/adr/0690-pdf-stays-parked-until-pdfiums-provenance-is-decided.md)
    and the reverse link local to the published log. Update the working
    notes that link to the staged decision.
18. Move [ADR-0766](adr/0766-the-ui-loop-drains-bounded-work-per-turn.md) and
    [ADR-0767](adr/0767-a-secondary-launch-waits-for-the-primary-socket.md)
    to `book/src/adr/` under **Windows and desktop integration**. Merge the
    [thread and launch paragraphs](guide/windows.md#opening-links-and-one-running-copy)
    into their matching sections in `book/src/guide/windows.md`.
19. Move [ADR-0768](adr/0768-media-diagnostics-redact-source-credentials.md)
    to `book/src/adr/` under **Media and capture**. Add the
    [diagnostics paragraph](components/media.md#tracks-subtitles-and-the-network)
    to the matching section in `book/src/components/media.md`.
20. Move [ADR-0769](adr/0769-svg-views-size-drawings-before-rasterizing.md)
    to `book/src/adr/` under **Drawing and GPU**. Add the
    [SVG loading paragraph](components/drawing.md#svg-view) to the
    `svg-view` section in `book/src/components/drawing.md`.
21. Add the [factory visibility paragraph](ahead-of-time-binding.md#widget-catalogues)
    to `book/src/ahead-of-time-binding.md` under **Widget catalogues**.
22. Move [ADR-0770](adr/0770-native-protocols-and-gpu-call-tables-have-own-packages.md)
    to `book/src/adr/` and index it under **Architecture and native boundary**. Update its
    architecture link for the published location.
23. In [Writing a doc comment](../../book/src/contributing/doc-comments.md),
    update the `guide_links.py` path under **The link** and **Checking** to
    `tooling/tools/book/guide_links.py`.
24. Move [ADR-0771](adr/0771-java-packages-follow-implementation-responsibilities.md)
    to `book/src/adr/` and index it under **Architecture and native boundary**.
    Update its architecture link for the published location.

25. Move [ADR-0772](adr/0772-markup-document-sources-are-application-owned.md)
    and [ADR-0774](adr/0774-code-highlighting-colours-existing-document-text.md)
    to `book/src/adr/` and index them under **Text, documents and spelling**.
    Add [Named document sources](components/content.md#named-document-sources)
    and [Code highlighting](components/content.md#code-highlighting) to
    `book/src/components/content.md`. Update both attribute tables for `src=`
    and remove the old restrictions on source resolution and highlighting.
26. Move [ADR-0773](adr/0773-the-application-owns-short-sound-playback.md) to
    `book/src/adr/` and index it under **Media and capture**. Add
    [Short UI sounds](components/media.md#short-ui-sounds) to
    `book/src/components/media.md` before **The module**.

27. Move [ADR-0775](adr/0775-large-markdown-previews-mount-one-section.md)
    to `book/src/adr/` and index it under **Text, documents and spelling**.
    Put [Large Markdown previews](components/content.md#large-markdown-previews)
    in the `markdown-view` section of `book/src/components/content.md`.
28. Move [ADR-0776](adr/0776-html-engine-layout-can-use-the-existing-paint-surface.md)
    to `book/src/adr/` and index it under **Text, documents and spelling**.
    Update the book, verification and probe links for the published location.
29. Move [ADR-0777](adr/0777-engine-backed-html-is-an-explicit-view.md) to
    `book/src/adr/` and index it under **Text, documents and spelling**.
    Add [Engine-backed HTML](components/content.md#engine-backed-html) as a
    top-level section after `html-view` in `book/src/components/content.md`.
    Update the chapter opening and the content card in
    `book/src/components/index.md` to include the Java view. In **Optional
    modules** in `book/src/getting-started/installing.md`, include the view
    and its opt-in `natives-<target>` classifier in the `goldberry-html` row.
    Move the Java view's Javadoc links to `components/content.html#engine-backed-html`
    and update links to the staged ADR and guide for their published locations.
30. Move [ADR-0778](adr/0778-continuous-markdown-mounts-a-window-of-blocks.md)
    to `book/src/adr/` and index it under **Text, documents and spelling**.
    Include the continuous view in [Large Markdown previews](components/content.md#large-markdown-previews)
    and move `MarkdownView.virtualized()`'s Javadoc link to that heading.
31. Move [ADR-0779](adr/0779-resize-timings-compare-acknowledged-size-transitions.md)
    to `book/src/adr/` and index it under **Build, testing and release**.
    Update its ADR-0342 link and the verification link in `docs/verification.md`.
32. Move [ADR-0780](adr/0780-dashboard-changes-belong-to-the-application.md)
    to `book/src/adr/` and index it under **Layout, controls and interaction**.
    Add [`chart-dashboard`](charts.md#chart-dashboard) to
    `book/src/components/charts.md` before **What is not a chart here**. Remove
    the sixth-widget bullet and describe the dashboard separately from the
    chart types in the introduction and Showcase caption. Add the staged row to
    the component catalogue and include `chart-dashboard` in the Charts card.
    Move the dashboard package and type's Javadoc links to
    `components/charts.html#chart-dashboard` and update links to the promoted
    guide and decision.
33. Move [ADR-0781](adr/0781-dashboard-charts-use-values-that-match-their-marks.md)
    to `book/src/adr/` and index it under **Layout, controls and interaction**.
    Add the four chart sections and their child nodes from [Charts](charts.md)
    to `book/src/components/charts.md`, ahead of the dashboard. Add the staged
    catalogue rows and update the Charts card and guide introduction. Move
    the Javadoc and Showcase links to the new published headings.
34. Move [ADR-0782](adr/0782-scatter-plots-use-two-numeric-coordinates.md) and
    [ADR-0783](adr/0783-scientific-plots-share-a-fitted-viewport.md) to
    `book/src/adr/` under **Drawing and GPU** and update their links.
    Promote [Scientific plots](plots.md) to `book/src/components/plots.md`
    and add it to `SUMMARY.md`. Move the `screen-plots-*.webp` assets from
    `docs/snapshot/images/` to `book/src/images/` and remove the staged
    output route for these captures in `ScreenPicturesTest`. Make the
    image and slot links relative to the Components directory. Add the staged
    nodes to the component catalogue and add the Scientific plots card.
    Amend the Charts guide's scope to link to the Scientific plots chapter,
    and add `goldberry-plot` to the installation guide's **Optional modules**.
    Move Javadoc, the module README and working-note links to the promoted
    chapter. Retarget `PlotsChapter.GUIDE` and the main Docs link in the
    Showcase's `scientific-scatter.kdl` to the published chapter. Update
    `PlotsChapterTest` and `GalleryDocsTest` for the new guide links and
    regenerate the guide search index.

35. Move [ADR-0784](adr/0784-formulas-share-the-text-baseline.md) to
    `book/src/adr/` and index it under **Text, documents and spelling**.
    Promote [Mathematical formulas](math.md) to `book/src/components/math.md`
    and add it to `SUMMARY.md` and the component catalogue. Add `math=#true`
    to the Markdown attribute table and `goldberry-math` to the optional
    modules in the installation guide. Retarget the Javadoc and README
    links to the promoted chapter. Include the sealed Markdown model change
    from [Breaking changes](changelog-breaking-changes.md) in `CHANGELOG.md`.

36. Review [ADR-0785](adr/0785-one-gradle-application-plugin-owns-desktop-launches.md)
    after the [application plugin checks](../verification.md#gradle-application-and-ide-plugin-acceptance).
    On acceptance, move it to `book/src/adr/`, update its relative links and
    index it under **Build, testing and release**. Promote
    [goldberry-gradle-plugin](goldberry-gradle-plugin.md) to
    `book/src/getting-started/goldberry-gradle-plugin.md`, add it to
    `SUMMARY.md` and link it from the installation and first-application
    guides. In the [Gradle section](../../book/src/ahead-of-time-binding.md#gradle),
    explain that `dev.goldberry.application` includes catalogue generation
    and model weaving. Link to [library setup](goldberry-gradle-plugin.md#use-weaving-in-a-library)
    from there and from the widget guide. Remove the platform classifier
    plugin limitation in `book/src/overview/limitations.md`. Include the
    [resource placement examples](goldberry-gradle-plugin.md#choose-where-application-resources-live)
    and link to them from the native image chapter when promoting the guide.
    Replace the version placeholders and planned status with the
    numbered release after verifying the application marker in the release rehearsal.
    Note the replacement of the original plugin ID and the version-selection
    change in ADR-0685 and include the migration
    from [Breaking changes](changelog-breaking-changes.md) in `CHANGELOG.md`.

37. Move [ADR-0786](adr/0786-capture-threads-release-their-devices.md) to
    `book/src/adr/` and index it under **Media and capture**. Merge
    [Opening a camera](components/capture.md#opening-a-camera) into
    `book/src/components/camera.md` and [Recording](components/capture.md#recording)
    into `book/src/components/microphone.md` before the respective status tables.

38. Move [ADR-0787](adr/0787-text-menus-recheck-the-current-field.md) into
    `book/src/adr/` under **Text, documents and spelling**. Merge the
    [text input](components/forms.md#text-input) and [spelling menu](components/forms.md#the-menu)
    paragraphs into the matching sections of `book/src/components/forms.md`.

39. Move [ADR-0788](adr/0788-analytics-withdrawal-stops-the-current-counter.md)
    to `book/src/adr/` and index it alongside ADR-0519 under **Documentation
    and project governance**.

40. Move [ADR-0789](adr/0789-single-instance-launches-share-one-lock-channel.md)
    to `book/src/adr/` under **Windows and desktop integration**. Include the
    file resolution and handoff limits in the [launch paragraphs](guide/windows.md#opening-links-and-one-running-copy)
    merged into `book/src/guide/windows.md` in step 18.

41. Move [ADR-0790](adr/0790-external-subtitles-and-html-have-input-limits.md)
    to `book/src/adr/` under **Text, documents and spelling**. Merge the
    [HTML nesting rule](components/content.md#html-view) under **`html-view`**
    in `book/src/components/content.md` and the [shortcut worker paragraph](guide/input.md#global-shortcuts)
    under **Global shortcuts** in `book/src/guide/input.md`. Include the
    [external subtitle limit](components/media.md#tracks-subtitles-and-the-network)
    in step 19 and [single-line paste behavior](components/forms.md#text-input)
    in step 38.

42. Move [ADR-0791](adr/0791-fields-validate-the-controls-value.md) into
    `book/src/adr/` under **Layout, controls and interaction**. Merge
    [the validation model](components/forms.md#the-validation-model) into
    `book/src/components/forms.md` and [Keys and text](guide/input.md#keys-and-text-are-different-events)
    and [Focus](guide/input.md#focus) into the matching sections in
    `book/src/guide/input.md`.

43. Move [ADR-0792](adr/0792-pickers-validate-the-displayed-value.md) into
    `book/src/adr/` under **Layout, controls and interaction**. In
    `book/src/components/forms.md`, replace the [date picker parsing paragraph](components/forms.md#date-picker)
    and add the [time picker rules](components/forms.md#time-picker).
    Add the [autocomplete rules](components/choices.md#select) to **`select`**
    in `book/src/components/choices.md`. Include the date migration in
    [Breaking changes](changelog-breaking-changes.md) in step 36.

44. Move [ADR-0793](adr/0793-word-edits-preserve-whole-graphemes.md)
    to `book/src/adr/` under **Text, documents and spelling**. Merge
    [Selection and editing](guide/text.md#selection-and-editing) into the
    matching section of `book/src/guide/text.md` and the
    [scrolling paragraph](components/forms.md#text-area) into **`text-area`**
    in `book/src/components/forms.md`.

45. Move [ADR-0794](adr/0794-code-completion-belongs-to-the-edit.md) to
    `book/src/adr/` under **Layout, controls and interaction**. Update its
    link to ADR-0273 and add the reverse link at the completion rule. Merge
    [code input](components/forms.md#code-input) into `book/src/components/forms.md`
    and [knob steps](components/values.md#knob) into `book/src/components/values.md`.
    Include the validator rules in step 42, the range, precision and free-text
    rules in step 43 and the [constructor changes](changelog-breaking-changes.md)
    in `CHANGELOG.md`.

46. Move [ADR-0795](adr/0795-the-weaver-checks-incremental-setter-calls.md)
    to `book/src/adr/` under **Application and binding**. Alongside step 21,
    merge [incremental builds](ahead-of-time-binding.md#adding-it-to-a-build),
    [widget factories](ahead-of-time-binding.md#widget-catalogues) and
    [model inheritance](ahead-of-time-binding.md#what-it-refuses) into the
    matching sections of `book/src/ahead-of-time-binding.md`. Include the
    [Unix archive rules](goldberry-gradle-plugin.md#configure-hosted-builds)
    in step 36 and the [weaver migration](changelog-breaking-changes.md)
    in `CHANGELOG.md`.

47. Move [ADR-0796](adr/0796-listeners-follow-registration-and-write-order.md)
    to `book/src/adr/` under **Application and binding**. Merge the
    [listener rules](applications.md#values) into **Values** in
    `book/src/applications.md`. Include the
    [dictionary import paragraph](components/forms.md#the-menu) in step 38
    and the [setter upgrade note](ahead-of-time-binding.md#adding-it-to-a-build)
    in step 46.

48. Move [ADR-0797](adr/0797-gradle-handles-dependency-download-retries.md)
    into `book/src/adr/` under **Build, testing and release** alongside
    ADR-0357 and ADR-0560.

49. Move [ADR-0798](adr/0798-only-watched-files-delay-hot-reload.md)
    into `book/src/adr/` under **Application and binding**. Link it from
    ADR-0051 at the quiet period rule. Replace the paragraph after the
    Java example in **Hot reload** in `book/src/guide/markup.md` with
    [the reload rules](guide/markup.md#hot-reload).

50. Move [ADR-0799](adr/0799-explicit-files-define-a-drag-offer.md)
    into `book/src/adr/` under **Windows and desktop integration**. Link it
    from ADR-0714 at D4. Replace the image row and the supplier paragraph in
    **Dragging out of the window** in `book/src/guide/input.md` with the
    [file and format rules](guide/input.md#dragging-out-of-the-window).
    Include the [file list migration](changelog-breaking-changes.md)
    in `CHANGELOG.md`.

51. Move [ADR-0800](adr/0800-stream-readers-follow-declared-lengths.md)
    into `book/src/adr/` under **Media and capture**. Link it from the
    range request rule in ADR-0465. Include the
    [HTTP range and WAV paragraphs](components/media.md#tracks-subtitles-and-the-network)
    alongside the diagnostics in step 19 in `book/src/components/media.md`.

52. Move [ADR-0801](adr/0801-subtitle-changes-invalidate-older-work.md)
    into `book/src/adr/` under **Media and capture**. Link it from ADR-0468.
    Include the [subtitle selection and parsing rules](components/media.md#tracks-subtitles-and-the-network)
    in step 19. Merge the [FFmpeg seek behaviour](components/media.md#bringing-a-codec)
    into **Bringing a codec** in `book/src/components/media.md`.

53. Move [ADR-0802](adr/0802-capture-status-listeners-hear-changes-in-order.md)
    into `book/src/adr/` under **Media and capture**. Include the
    [camera](components/capture.md#opening-a-camera) and
    [recording](components/capture.md#recording) status paragraphs in step 37.

54. Move [ADR-0803](adr/0803-synthetic-capture-follows-elapsed-time.md)
    into `book/src/adr/` under **Media and capture**. Include the
    [block limits](components/capture.md#recording) in step 37. Merge
    [Testing without a camera](components/capture.md#testing-without-a-camera)
    and [Testing without a microphone](components/capture.md#testing-without-a-microphone)
    into the matching sections in `book/src/components/camera.md` and
    `book/src/components/microphone.md`. Include the
    [capture migration](changelog-breaking-changes.md) in `CHANGELOG.md`.

55. Move [ADR-0804](adr/0804-macos-verifies-optional-libraries-on-the-build-runner.md)
    into `book/src/adr/` under **Build, testing and release**. Adjust its
    link to the CI matrix for the published location. Extend the cache
    paragraph in [ADR-0553](../../book/src/adr/0553-macos-and-windows-build-and-test-their-library-in-one-gradle-job.md)
    to cover Windows Media. Keep CMake's Git checkout records with the
    sources to avoid cloning them again. Regenerate build outputs and
    header dependencies because MSYS2 can update the toolchain independently
    of the pinned codec versions.

56. Move [ADR-0805](adr/0805-upload-mappings-end-before-the-copy.md) into
    `book/src/adr/` under **Drawing and GPU**. Link it from ADR-0731 and
    ADR-0732 to update the mapping lifetime. Merge [Uploads](components/gpu.md#uploads),
    [Raster textures](components/gpu.md#raster-textures) and
    [window painting](components/gpu.md#a-composited-window-paints-in-place-too)
    into the matching sections of `book/src/components/gpu.md`. Replace the
    instruction to reopen a tray in `book/src/components/menus.md` with
    [menu updates](components/menus.md#the-tray-icon). Include the
    [transfer changes](changelog-breaking-changes.md) in `CHANGELOG.md`.

57. Move [ADR-0806](adr/0806-window-ownership-stays-within-one-backend.md)
    into `book/src/adr/` under **Windows and desktop integration**. Merge
    [The backend SPI](overview/architecture.md#the-backend-spi) into
    `book/src/overview/architecture.md` and [The clipboard](guide/text.md#the-clipboard)
    into `book/src/guide/text.md` under the matching headings.

58. Move [ADR-0807](adr/0807-background-rasters-follow-the-latest-view-size.md)
    into `book/src/adr/` under **Drawing and GPU**. Link it from ADR-0743.
    Merge [Images](guide/text.md#images) and
    [Words in the user's language](guide/text.md#words-in-the-users-language)
    into the matching sections of `book/src/guide/text.md`.
59. In `book/src/components/forms.md`, replace the dictionary persistence
    example in [The menu](components/forms.md#the-menu) and the example
    tabs under [`form`](components/forms.md#form) with the staged examples
    and explanations. Keep the preview image. Run `FormSamplesTest` and
    `BookMarkupTest` after promotion.
60. Merge [the KDL syntax rules](guide/markup.md#the-syntax-as-goldberry-reads-it)
    into `book/src/guide/markup.md`, [The host](guide/windows.md#the-host)
    into `book/src/guide/windows.md` and the caption retention paragraph
    into [Tracks, subtitles and the network](components/media.md#tracks-subtitles-and-the-network)
    in `book/src/components/media.md`. Include the remaining
    [migration notes](changelog-breaking-changes.md) in `CHANGELOG.md`.

61. Move [ADR-0808](adr/0808-image-requests-share-pixels-within-a-resource-owner.md)
    into `book/src/adr/` under **Drawing and GPU**. Include the resource
    ownership paragraphs with the [Images](guide/text.md#images) merge in step 58.
62. Move [ADR-0809](adr/0809-coverage-pairs-probes-with-the-tested-classes.md)
    into `book/src/adr/` under **Build, testing and release** and update
    [Advisory dashboards](../../book/src/contributing/testing.md#advisory-dashboards)
    with the [coverage scope and commands](../testing.md#3-coverage).
63. Once accepted, move [ADR-0810](adr/0810-native-packaging-starts-from-a-staged-application.md)
    into `book/src/adr/` after ADR-0785 under **Build, testing and release**.
    Update its links to ADR-0159 and the working notes. Keep ADR-0159 for
    the embedded mode. Include [staging](goldberry-gradle-plugin.md#stage-a-runnable-directory),
    [installer settings](goldberry-gradle-plugin.md#configure-native-installers),
    the Windows, macOS and Debian sections and
    [package collection](goldberry-gradle-plugin.md#collect-native-packages)
    in step 36. Update the counter README links to the promoted guide.
64. Once accepted, move [ADR-0811](adr/0811-native-builds-share-a-log-per-target.md)
    into `book/src/adr/` after ADR-0810 under **Build, testing and release**.
    Update its working-note links and include
    [console modes, native build logs and replay](goldberry-gradle-plugin.md#read-and-replay-native-build-logs)
    in step 36. Retain the event fields for transfers, installer tools
    and hosted smoke checks.
65. Once accepted, move [ADR-0812](adr/0812-the-plugin-portal-reuses-the-central-release.md)
    into `book/src/adr/` after ADR-0811 under **Build, testing and release**.
    Update its links and record the application ID's additional repository
    in ADR-0685. After Portal approval, update the status and links in
    the [module README](../../native/gradle-plugin/README.md) and the
    [setup instructions](goldberry-gradle-plugin.md#set-up-the-counter-project)
    promoted in step 36. Keep snapshot instructions separate.
66. Append to item 8 of [ADR-0338](../../book/src/adr/0338-a-red-run-says-why-in-public.md)
    when merging the native build notes from step 6. `WindowsToolchain`
    uses the same `ToolLookup` as the MSVC check to name the first available
    alternative. This keeps `Optional<Path>` in Java, where Gradle's implicit
    import of the `Optional` task annotation cannot mask the diagnostic.
67. Once accepted, move [ADR-0814](adr/0814-pointer-positions-use-the-frame-coordinate-system.md)
    to `book/src/adr/` under **Windows and desktop integration** and update
    its link to ADR-0211. Add the following to
    [Logical pixels](../../book/src/layout/index.md#logical-pixels).
    Pointer and drop positions use the same logical pixels as layout.
    Use them directly when comparing a position with a widget's bounds.
    Pass popup anchors and sizes in logical pixels too. The backend converts
    them to the units of the owning window.
    Append [the live cursor behaviour](guide/input.md#the-cursor) to
    **The cursor** in `book/src/guide/input.md`.
    Add to [Displays](../../book/src/guide/windows.md#displays). On GNOME
    with XWayland, a native title bar that keeps its old size after a
    scale change may disappear briefly while the desktop replaces it.
    Add to [Tooltips](../../book/src/components/overlays.md#tooltips) under
    **Styling**. Long labels wrap at the panel width. An identifier too wide
    for a line breaks between grapheme clusters. A visible tooltip follows
    its owner when the display scale changes.
68. Once accepted, move [ADR-0816](adr/0816-one-plugin-owns-the-native-tasks-in-each-project.md)
    into `book/src/adr/` after ADR-0812 under **Build, testing and release**.
    Adjust its repository and verification links. Include
    [native task ownership](goldberry-gradle-plugin.md#choose-the-native-task-owner)
    with the application plugin guide in step 36.
69. Once accepted, move [ADR-0821](adr/0821-native-library-names-resolve-from-a-movable-directory.md)
    into `book/src/adr/` after ADR-0816 under **Build, testing and release**.
    Include [local library lookup](goldberry-gradle-plugin.md#load-a-local-native-library)
    with the plugin guide in step 36. Update the example and verification links.
70. Move [ADR-0861](adr/0861-application-migrations-preserve-jdk-behavior.md)
    to `book/src/adr/` after ADR-0821. Index it under **Build, testing
    and release** and update the status and TODO links.

71. Move [ADR-0862](adr/0862-native-build-tasks-consume-the-generated-configuration.md)
     to `book/src/adr/` after ADR-0861. Index it under **Build, testing
     and release** and update the testing and verification links.

72. In `book/src/getting-started/requirements.md`, append the
     [Linux WebView requirements](getting-started/requirements.md#what-the-desktop-provides-at-run-time)
     after the optional engine paragraph under **What the desktop provides at run time**.

73. Move [ADR-0864](adr/0864-graalvm-builds-on-the-host.md) to `book/src/adr/`
    after ADR-0862 under **Build, testing and release**. Update the links and
    merge the [compiler settings](goldberry-gradle-plugin.md#goldberry-settings)
    with the plugin guide in step 36. Include the [DSL migration](changelog-breaking-changes.md)
    in the release notes.

74. Move [ADR-0865](adr/0865-the-gradle-plugin-contains-the-weaver.md) to
    `book/src/adr/` after ADR-0864 under **Build, testing and release**.
    Update its links, mark the separate publication and daemon baseline in
    ADR-0685 superseded and preserve the reverse link from ADR-0759.
    After steps 36 and 46, merge these changes and retarget the plugin
    guide links to `getting-started/goldberry-gradle-plugin.md`.
    - Add [Gradle requirements](getting-started/requirements.md#to-use-the-gradle-plugin)
      before **To build a native binary** in `book/src/getting-started/requirements.md`.
    - Replace **Adding it to a build** and its subsections in
      `book/src/ahead-of-time-binding.md` with the [single-JAR examples](ahead-of-time-binding.md#adding-it-to-a-build).
    - Replace the introduction and manual build steps before **What the
      toolkit's jars bring** in `book/src/getting-started/first-native-application.md`
      with the [native counter](getting-started/first-native-application.md).
    - Include [weaver migration](changelog-breaking-changes.md) in `CHANGELOG.md`.
75. Move [ADR-0866](adr/0866-stock-controls-preserve-independent-state-cues.md)
    into `book/src/adr/` and index it under styling and controls.
76. Merge [default controls](guide/default-theme.md) into
    `book/src/guide/design-system.md`. Update Principles, Colour, Spacing,
    Shape, States, Focus, Density and Component metrics in place. Apply
    the matching sections to Buttons, Forms, Collections, Overlays, Panels
    and Charts, including the action attributes and the time picker keys.
    Keep the renderer-backed button and dialog samples in those pages.
    Move the six `journey-*.webp` pictures to `book/src/images/`, retarget
    `ScreenPicturesTest` and install Journey planner in the Showcase guide.
    Include [migration notes](changelog-breaking-changes.md) in the changelog.
77. Move [ADR-0867](adr/0867-layout-and-paint-share-the-text-line.md) to
    `book/src/adr/`. Index it under layout and typography and update the
    baseline and percentage padding notes in ADR-0029 and ADR-0281.
78. Merge [line spacing and alignment](guide/default-theme.md#line-spacing-and-alignment)
    into Typography in `book/src/guide/styling.md` and the font metrics
    section of `book/src/guide/text.md`. Update the control sizing and
    wrapping rules in Buttons and Forms and include the migration note.

79. Move [ADR-0893](adr/0893-emit-llvm-directly-from-wala-ssa.md)
    to `book/src/adr/` after ADR-0867. Index it under build, testing
    and release and adjust the build and verification links.
80. Move [ADR-0894](adr/0894-link-native-services-through-a-small-c-abi.md)
    to `book/src/adr/` after ADR-0893. Index it under build, testing
    and release and adjust the runtime plan and verification links.
81. Move [ADR-0895](adr/0895-goldberry-owns-java-execution.md) to
    `book/src/adr/` after ADR-0894. Index it under build, testing and
    release. Adjust the reuse and verification links and retain the
    reverse links from ADR-0893 and ADR-0894.
82. Move [ADR-0896](adr/0896-kernels-own-their-initialization-state.md)
    to `book/src/adr/` after ADR-0895. Index it under build, testing and
    release. Retain the links from ADR-0893 and ADR-0894.
83. Move [ADR-0897](adr/0897-managed-classes-live-on-the-worker.md) to
    `book/src/adr/` after ADR-0896. Index it under build, testing and
    release and keep the partial supersession link from ADR-0896.
84. Move [ADR-0898](adr/0898-applications-own-state-and-java-failures.md)
    to `book/src/adr/` after ADR-0897. Index it under build, testing and
    release. Preserve the supersession link from ADR-0897.
85. Move [ADR-0899](adr/0899-arrays-retain-their-component-type.md)
    to `book/src/adr/` after ADR-0898. Index it under build, testing and
    release. Preserve the reverse link from ADR-0894.
86. Move [ADR-0900](adr/0900-class-mirrors-belong-to-the-compiled-module.md)
    to `book/src/adr/` after ADR-0899. Index it under build, testing and
    release. Update the compiler and verification links and keep the
    reverse link from ADR-0895.
87. Move [ADR-0901](adr/0901-narrow-values-use-int-operands.md)
    to `book/src/adr/` after ADR-0900. Index it under build, testing and
    release. Adjust the compiler and verification links.
88. Move [ADR-0902](adr/0902-java-controls-the-floating-point-environment.md)
    to `book/src/adr/` after ADR-0901. Index it under build, testing and
    release. Adjust the compiler and verification links and keep the
    reverse link from ADR-0900.
89. Move [ADR-0903](adr/0903-foreign-calls-keep-their-java-signature-and-library-lifetime.md)
    to `book/src/adr/` after ADR-0902. Index it under build, testing and
    release. Update the compiler and verification links and preserve the
    reverse link from ADR-0895.

When staging a new widget, include its guide heading, catalogue row and a
working example. Place upgrade steps in `changelog-breaking-changes.md`.
See [Preparing a release](../releasing.md#preparing-a-release).
