# The Goldberry guide

The guide lives in [`book/src/`](../book/src/SUMMARY.md) and is published
under `/docs/`. The decision log lives beside it in
[`book/src/adr/`](../book/src/adr/README.md) and is read on GitHub.
Use [release staging](snapshot/README.md) for guide changes made between
releases.

## Preview locally

Use the mdBook version pinned in the
[Pages workflow](../.github/workflows/pages.yml).

```sh
mdbook serve book --open
```

See the [site runbook](site.md) for deployment and the
[site README](../site/README.md) to preview the assembled site.

## Structure

`book/src/SUMMARY.md` orders the guide's six parts. Add a chapter there
when it should appear in the rendered guide. Keep navigation in
`book/theme/goldberry.js` and guide links from the landing page aligned with
those paths.

| Part | Entry point |
|---|---|
| Overview | [Concept](../book/src/overview/concept.md) |
| Getting started | [Requirements](../book/src/getting-started/requirements.md) |
| Layout | [How layout works](../book/src/layout/index.md) |
| Components | [The catalogue](../book/src/components/index.md) |
| Performance | [What a frame costs](../book/src/performance/index.md) |
| Developer guide | [Building an application](../book/src/applications.md) |

## Style

Write for the developer using the current release. Lead with the task and a
runnable example. Use the actual node names, attributes and Java signatures.
Keep implementation history and test results in [status](status.md).

### Widget sections and samples

Use the exact KDL name in a backticked heading and add a catalogue row.
Show the widget, include a KDL example and its Java equivalent, then
describe its attributes, styling, keyboard behaviour and semantics where
they apply. Use `kdl,ignore` for fragments and examples that require
application wiring. `BookMarkupTest` inflates ordinary `kdl` fences and
checks staged examples. Java samples use the same real API names.

Wrap neighbouring KDL and Java examples in `gb-tabs`. Use a blank line
around each fenced block.

````markdown
<div class="gb-tabs">

```kdl
button "Save"
```

```java
new Button("Save");
```

</div>
````

Link to guide chapters with relative paths ending in `.md`. Include an
anchor for a specific heading. mdBook rewrites the link to the published
path. Source Javadoc uses the published URL.
[Writing a doc comment](../book/src/contributing/doc-comments.md)

### Pictures

Use renderer output from the sample. Store light and dark WebPs in
`book/src/images/` and show both with a `gb-shot` block. Use the logical
widget width for the image's `width` and describe the subject in the alt
text. The book theme switches colour variants and opens the full image in
the screenshot viewer.

```html
<div class="gb-shot"><img class="gb-light" src="../images/button-light.webp" width="363" alt="Five button variants in a row"><img class="gb-dark" src="../images/button-dark.webp" width="363" alt="Five button variants in a row"><p>The five variants.</p></div>
```

Run the picture tests on JDK 25 with the required native libraries to retake
affected pictures. `BookPicturesTest` uses widget samples,
`ScreenPicturesTest` uses Showcase screens, and `MediaPicturesTest` uses a
local clip. Pass `-Pgoldberry.media.libdir=/path/to/media` when testing an
installed media library.

```sh
./gradlew :example:test --tests '*PicturesTest*' -Dgoldberry.golden.update=true
./gradlew :optional:media:test --tests 'dev.goldberry.media.view.pictures.*' -Dgoldberry.golden.update=true
python3 tooling/tools/book/visuals.py
```

The Python helper places widget picture blocks and wraps sample pairs in
tabs. Diagrams are defined in `book/diagrams/diagrams.py`.
`python3 book/diagrams/draw.py` renders both themes.

## Checks

```sh
./gradlew :build-logic:test checkMarkdown
./gradlew :example:test --tests '*BookMarkupTest*' -Pgoldberry.skipNative=true
node --test "site/test/*.test.mjs" "book/test/*.test.mjs"
```

The included build checks links, anchors, catalogue headings and source
documentation. Pages checks the links from the assembled site. Run the
picture tests without the update flag to verify a visual change.
[Testing runbook](testing.md)
