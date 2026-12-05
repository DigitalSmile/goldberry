# Goldberry repository instructions

## Working in this repository

- Use CodeGraph before reading or editing indexed code. Name the file or
  symbol in `codegraph_explore`, or use `codegraph explore` from the shell.
  Use `rg` for prose, configuration, repository-wide literals and files
  outside the graph. Verify behavior against the current tree and tests.
- Target JDK 25. Use records, sealed hierarchies, record patterns, virtual
  threads, the class-file API, FFM and Markdown Javadoc where they fit.
  Declare imports in the import section when possible. Keep code in packages
  named for their roles and respect the JPMS exports and opens.
- Keep widgets immutable. Persistent state belongs to elements or `State`.
  Models own values and actions. Values flow down, events flow up. KDL names
  objects, actions and values. CSS provides appearance. A new markup widget
  needs its registration, a guide heading and catalogue row, an example,
  semantic and keyboard behavior, and the applicable tests.
- Add or update unit tests with your changes. Explain durable choices in an
  ADR, update the relevant README or documentation, and record progress in
  [status](docs/status.md) and [TODO](docs/TODO.md). Move resolved TODO entries
  to **Answered** with their evidence. Preserve existing uncommitted edits.
- The package, Maven and module namespace is `dev.goldberry`.
  `:native:libgoldberry` owns low-level desktop and raster bindings. The public
  API uses toolkit value types. Keep native calls off the UI thread when their
  contract permits it.
  Each native ABI change needs matching layout checks and classifier builds.
- The semantics tree remains in use for application tests and widget
  behavior. The platform screen-reader bridge is on hold.
  [Accessibility decision](book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md)

## Build and test

- Set `JAVA_HOME` to a JDK 25 before invoking `./gradlew`. On a developer
  machine with SDKMAN, check `~/.sdkman/candidates/java/current`; use a Java
  25 GraalVM for native-image work. Use a private Gradle cache if a sandbox
  or another build owns the shared one. Leave other sessions' daemons running.
- For Java-only checks use `-Pgoldberry.skipNative=true`. Feed an existing
  platform library to native suites with `-Dgoldberry.native.library=<file>`.
  Use `-Pgoldberry.media.libdir=<dir>` and `-Pgoldberry.vector.libdir=<dir>`
  when testing those installed libraries. A test requiring a renderer uses
  `RendererRequirement`; verify skips separately with the native library
  path pointing to a nonexistent file.
- Use virtual time (`TestClock`, `DrivenRuntime` or an `Offscreen` session)
  for input, timers and animations. Use behavior assertions with a hang
  guard and put timing measurements in the benchmark source set. Avoid
  duration assertions, test retries and module coverage floors. Install a
  fresh headless backend for each launch in a test.
- After changing package exports, service declarations, resource ownership
  or the Gradle binding pipeline, try a module-path launch:
  `./gradlew :example:run -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy`.
  A classpath test cannot cover those boundaries. If incremental compilation
  reports inaccessible classes that exist, rerun the affected Java tasks
  before cleaning. Keep the native source cache.
- Ahead-of-time binding rewrites compiled classes in place. Declare a stamp
  as the task output. Gradle must still see javac as the owner of the class
  directory. For a stale native-image input, regenerate the Showcase jar
  before rebuilding the executable.
- Use the dedicated native, GPU and benchmark lanes. Keep the CI matrix
  aligned with the artifacts that are published. Read all failures in a CI
  run, including public annotations, and reproduce the relevant lane.
  [Testing](docs/testing.md)

## Guide and Javadoc

- The user guide is `book/src/`, the landing page is `site/`, and working
  notes are in `docs/`. The decision log is in `book/src/adr/` and read on
  GitHub. The book describes current user-facing behavior. Keep project
  status, benchmark verification, implementation history and work plans in
  the repository notes.
- Use JDK 25 `///` doc comments. A type states what it is, gives a short
  usage example when useful, explains lifetime, ownership, threading,
  defaults and edge cases where relevant, then links the guide. A member
  describes its contract. A package describes its purpose and export
  audience. Published packages link a relevant section of the book.
- Use `https://goldberry.dev/docs/<page>.html#<heading>` for guide links.
  Use Javadoc references for linkable types on the compile path and code
  spans for cross-module names where a Javadoc reference would require a
  dependency. Keep ADRs and internal working document citations out of Java,
  Gradle, workflows and guide prose. Describe the rule in the comment.
- Document new markup with its real node name and a runnable KDL example.
  Wrap adjacent KDL and Java examples in `gb-tabs`. Use `kdl,ignore` for a
  sample that needs required application wiring. Preserve semantic headings
  and anchors. Generate screenshots from the toolkit's renderer.
  [Writing a doc comment](book/src/contributing/doc-comments.md)
- Between releases stage guide changes and decisions under `docs/snapshot/`,
  with destinations and merge order in its README. Keep source links on an
  existing guide anchor until the new section moves into the book. Retake
  test-pinned book images if a code change requires it.
  [Release staging](docs/snapshot/README.md)

## Preparing a release

1. Review all published and staged ADRs. Retain decisions that explain
   enduring tradeoffs. Retire minor fixes, one-off CI history and obsolete
   implementation notes whose rationale is covered elsewhere. Keep every
   assigned number stable, add retired numbers to the register, and rebuild
   the topic index. Find references across the repository. Point current
   references at retained decisions and use commit permalinks for historical
   material. Mark superseded decisions and update the reverse links.
   [Decision log](book/src/adr/README.md)
2. Merge staged documentation into the book. Install new pages in
   `SUMMARY.md`, update the catalogue and limitations, and replace
   placeholders and staging links. Test examples and regenerate relevant
   book images. Empty the staging manifest when the batch has been consumed.
3. Compare the public API, supported inputs, native ABIs, artifacts and
   defaults with the latest release tag. Add a section to `CHANGELOG.md` with
   the changes and an actionable **Breaking changes** section. Use
   `Unreleased` for preparation. Follow the release runbook when the user
   authorizes the numbered release.
4. Update `site/news.js`, relevant entries in `site/content.js`, downloads
   and links to the book. Keep announced versions and install coordinates
   tied to the numbered release. Replace any preview announcement and
   update the local preview version when cutting that release.
5. Audit Javadoc across modules, including packages added since the last
   release. Remove stale decisions and implementation claims, add docs for
   new API and move guide links to the promoted sections. Build Javadoc on
   JDK 25 and run `SourceDocsTest`, `BookTest`, `BookMarkupTest`,
   `DecisionLogTest` and the site checks. Run the full `:example:test` suite
   against a native library to check Showcase guide links, card coverage and
   the shipped search index.
6. Record verification results and open work in `docs/status.md`. Prepare in
   the working tree. A version bump, a tag, a push and publication each
   require the user to authorize the release action.
   [Release runbook](docs/releasing.md)
