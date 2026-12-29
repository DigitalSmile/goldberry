# Breaking changes

- Exhaustive Java switches over `dev.goldberry.markdown.model.Inline` must
  handle the new `Formula` subtype. Use `Formula.delimited()` to retain its
  source in plain-text output. Enable `MarkdownExtension.MATH` or set
  `math=#true` on `markdown-view` to parse Markdown formula delimiters.

- Replace `dev.goldberry.weave` with `dev.goldberry.application` in
  `plugins { }`. The new release ships only the application marker.
  Libraries get catalogue generation and model weaving with that ID alone.
  Projects that also apply Gradle's `application` plugin get desktop
  launch and packaging tasks. Review custom launch arguments and native
  task names before upgrading those projects.
  Use Gradle 9.1.0 or newer. Set the Gradle daemon JVM to JDK 25 or newer,
  including in your IDE. Keep a JDK 25 toolchain for the project.
  The plugin JAR includes the weaver. Remove `weaverVersion`, any
  `goldberryWeaver` dependency and any manually registered weaving tasks.

- Maven and command-line builds that used `dev.goldberry:goldberry-weaver`
  should use `dev.goldberry:goldberry-gradle-plugin` at the matching explicit
  version. The BOM supplies no version for the plugin. The main class
  remains `dev.goldberry.weaver.WeaverMain`. Keep it on the build classpath
  only.

- Move `targets`, `nativeImage`, `graalvmHome`, `nativeImageArgs`,
  `nativeLinkage`, `nativeResources` and `resources { }` into
  `goldberry { compiler { ... } }`. The block is optional and defaults to
  `type = "graalvm"`. Keep `packaging`, `nativeLibraries` and GitHub settings
  directly under `goldberry`. Replace experimental `goldberryCross*` tasks
  with `nativeCompile` on each destination or configure hosted builds.
  The `-Pgoldberry.targets` and `-Pgoldberry.nativeImage` flags still work.

- The default date picker requires a full year. For markup `change` handlers,
  parse nonblank single dates with
  `DateFormat.of(Locale.getDefault(Locale.Category.FORMAT)).formatter()`.
  Expand stored two-digit years using the application's intended century.
  Built-in date and time formats reject impossible days and hour 24. Supply
  a Java formatter to retain custom parsing rules.

- The `DateFormat` constructor rejects an empty range separator. Supply a
  nonempty separator or use `DateFormat.of(formatter)` for the default.
  The `Validator.Result` constructor rejects blank failure messages. Return
  `Validator.Result.VALID` for success or supply a reason the field can show.

- The weaver rejects `@Markup` interfaces and indirect model inheritance
  at build time. Move the annotation and static `inflate` method to a class.
  Keep one model in the inheritance chain or use composition. If a generated
  setter no longer matches after a binding change, recompile the caller
  named in the error.

- A drag that offers an image and files now sends exactly the listed paths
  to file managers. If you relied on an extra temporary PNG alongside other
  files, export the image and include its path in `withFiles`.

- Advance synthetic capture with nonnegative durations. A negative
  microphone step now throws `IllegalArgumentException`. Split camera
  advances that would produce more than `Integer.MAX_VALUE` pictures.
  Set recording blocks to at most one second before rounding, and keep
  the buffer's total interleaved sample count within `Integer.MAX_VALUE`.

- Unmap transfer buffers before recording a texture upload, including
  buffers mapped through `mapPersistently()`. Align the byte offset to the
  texture's texel size or compressed block size. Acquire a fresh view of a
  composited frame after presenting it. Backend clients can check
  `retainsFrameContents(previous, current)` before repainting only the damage.
  Move calls that repaint, upload or close the same `RasterTexture` outside
  its paint callback. These calls now throw `IllegalStateException` during paint.

- End a KDL line continuation with a newline. Replace escaped surrogate
  halves with one Unicode scalar escape. Use numbers after `=` in exact
  plural cases and keep plural magnitudes in the signed `long` range.
  `PluralOperands.of(Long.MIN_VALUE)` now throws `ArithmeticException`.
- Keep timer deadlines and scaled sprite coordinates within their integer
  ranges. Overflow now raises `ArithmeticException`. Write captures to a
  directory that supports atomic replacement. Submit a GPU command buffer
  once it holds a swapchain texture. Cancelling it raises `IllegalStateException`.

- The font-book renderer now applies CSS `line-height`. Review explicit
  heights and set a matching line height when overriding the font size.
  The initial line height is now a ratio. Read
  `Typography.INITIAL.resolvedLineHeight()` for the pixel value.
  Allow rows to grow for larger labels. Percentage padding uses the
  containing width on all edges during paint and hit testing. Review any
  workarounds based on a child's own size. Update the desktop classifier
  with the Java libraries for measured text baselines.

- Table column keys no longer become header CSS IDs. For an intentional
  `#name` selector, set `column.headerId("name")`. Style the body with
  `table#people list`. The inner list no longer repeats the table ID.
  Existing `Column` constructors work. Add the trailing `headerId`
  component to record patterns.
- Handle `DESTRUCTIVE` in exhaustive switches over `DialogAction.Role`.
  Add `emphasis` and `defaultAction` after `role` in record patterns.
  Existing constructors and omitted KDL attributes keep the role defaults.
  Initial focus in the action bar now routes Enter to the default. Tab
  still lets the user activate an individual button.
- Stock action labels now ellipsize on one line. Add `class="multiline"`
  for a wrapping action. Leave room for text fields to grow at larger
  text scales. Review overrides for neutral fills, field borders and
  accent text, and set `box-shadow` explicitly for permanently raised cards.
