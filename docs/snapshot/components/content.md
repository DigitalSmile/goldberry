# Markdown, HTML and the web

## Named document sources

Use `src=` on `markdown-view` or `html-view` to refer to a `DocumentSource`
registered by your application. Prepare the text ahead of inflation. The
inflater reads it once for that view.

<div class="gb-tabs">

```kdl,ignore
markdown-view src="help.markdown"
html-view src="help.html"
```

```java
var documents = Named.strict()
        .bind("help.markdown", (DocumentSource) () -> "# Help")
        .bind("help.html", (DocumentSource) () -> "<h1>Help</h1>");
var inflater = Widgets.inflater(Wiring.none().with(documents));
```

</div>

A view accepts either a positional document or `src=`. You can also use
`bind=` to show a live property. A null property value falls back to the
prepared document. An empty string clears the view. Strict wiring rejects an
unknown name or an object of the wrong type.

Showcase's **Markdown** and **HTML** screens each register the sample document
under a name and display the editor's bound value when it is available.

## Code highlighting

Register a `dev.goldberry.content.CodeHighlighter` implementation as a Java
service provider. Markdown passes the language tag on a code fence, such as
`java`. HTML reads `language-java` on a `code` element inside `pre`.
Provider ranges refer to UTF-16 offsets in the existing code text. Return an
empty list for languages the provider does not handle. With no matching
provider, the block uses its normal monospace colour.

Set `--gb-code-keyword`, `--gb-code-string`, `--gb-code-number` and
`--gb-code-comment` to theme the built-in colour categories. A provider can
name additional categories with matching custom properties. Highlighting
changes paint colour and preserves line layout, selection, and copied text.

Showcase registers a Java provider. Scroll to the code example in either
document screen to see it colour a named block.

## Large Markdown previews

Call `MarkdownView.of(text).virtualized()` for continuous scrolling through a
large document. Give the view a bounded width and height so it can supply its
own vertical scroll bar. It mounts nearby top-level blocks and measures their
heights as they come into view. A list or table is mounted as one block.
Selection and copy can span the whole document, including blocks between the
visible endpoints that were never mounted.

With focus in the document, use the arrow keys, Page Up, Page Down, Home and
End to scroll. Tab and Shift+Tab can reveal links and task checkboxes beyond
the mounted window. Use the usual selection and copy shortcuts in the text.

```java
MarkdownView.of(report).onLink(model::openLink).virtualized()
```

Call `MarkdownView.of(text).sectioned()` to browse a large document by section.
The preview displays a section chooser and builds the selected section. Each
section starts at a heading or continues after 24 top-level blocks. A single
large list or table stays together. The preview keeps the complete parsed
document, so a link reference can use a definition from another section.

Use **Previous**, **Next**, or the section chooser to move around. Selection
and copy cover the displayed section. The **Large Markdown preview** card on
Showcase's **Markdown** screen offers **Open scrolling preview** and **Browse
by section** for the same 240-section report.

## `html-view`

The Java HTML parser keeps up to 128 elements open at once. At the limit,
opening another element closes the innermost one and starts its sibling.
Text and elements stay in order, but rules that depend on ancestry can
match differently. Void and self-closing tags need no extra slot.

## Engine-backed HTML

Use the Java `HtmlLayoutView` for a prepared offline page that needs litehtml's
layout, such as a preview with embedded CSS and responsive rules. In a running
Goldberry application, mount it in a pane with a bounded width and height.
The view lays out to that pane and draws its viewport. It owns a layout
worker while mounted and reflows the document when the pane changes size.

Add the HTML module and its matching `natives-<target>` classifier at the same
version. For example, a Gradle build using the Goldberry BOM can declare the
Linux x64 dependencies this way.

```groovy
implementation 'dev.goldberry:goldberry-html'
runtimeOnly 'dev.goldberry:goldberry-html::natives-linux-x64'
```

For a modular application, require `dev.goldberry.html` and include it in
`--enable-native-access=dev.goldberry.natives,dev.goldberry.html` alongside
any other native modules in the application. Check `HtmlLayoutView.isAvailable()`
when choosing between the engine view and a fallback. The check looks for the
engine on this platform without loading native code. `HtmlView` is a fallback
that also supports selecting and copying text.

```java
import java.util.List;

import dev.goldberry.content.ImageSource;
import dev.goldberry.html.view.HtmlLayoutView;
import dev.goldberry.html.view.HtmlView;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.core.Column;

var html = """
        <style>
            main { color: #172433; background: #eaf3f7; padding: 16px; }
            @media (max-width: 360px) { main { padding: 8px; } }
        </style>
        <main aria-label="Shift notes">
            <h1>Shift notes</h1>
            <img src="diagram.png" alt="Generator wiring" width="72">
            <p><a href="checklist.html">Open checklist</a></p>
        </main>
        """;
ImageSource images = preparedImages::get;
Widget preview = HtmlLayoutView.isAvailable()
        ? HtmlLayoutView.of(html).images(images).onLink(app::open).onFailure(app::showError)
        : HtmlView.of(html).images(images).onLink(app::open);
var pane = new Column(List.of(preview), Attributes.NONE.classes("offline-preview"));
```

Set `.offline-preview { width: 480px; height: 280px; }` in your application's
stylesheet. Supply `preparedImages` as a lookup over preloaded Goldberry
images, with `diagram.png` as a key. The application supplies any file and
network access and decides what `app::open` does with a destination.

`ImageSource` runs on the layout worker. Return a prepared image or null for
the HTML or CSS name exactly as parsed. Keep the resolver safe to call on that
worker and keep its work nonblocking. If an image wraps a `PixelBuffer`, keep
its storage valid and its pixels immutable while the document retains it.
The view remembers resolutions and misses for the retained document. Supply
new HTML or a new resolver when the prepared assets change. A missing `img`
shows its alt text. A missing CSS image leaves the other paint layers visible.
Supply author styles through `<style>` or `style=` in the prepared HTML.

Tab and Shift+Tab move through projected links. Enter or a primary click
activates a link and gives its original destination to `onLink` on the UI
thread. The pointer follows stacking and overflow clips. The focus indicator
uses the visible fragments' rectangular bounds and follows the theme's
`--gb-focus` colour. During a resize the last frame stays visible while link
activation waits for the current layout.
If the request fails, `onFailure` receives the cause on the UI thread so the
application can report the error or replace the view.

The renderer uses a bundled face and one raster pixel per logical pixel.
It paints solid fills, uniform solid borders with matching radii, linear
gradients, non-repeating images and nested clips. Radial and conic gradients,
nonuniform or dashed borders, repeating backgrounds, list markers and text
transforms can fail a layout request. The prepared HTML is limited to
1,048,576 UTF-16 code units and must be free of NUL characters. A snapshot can
contain up to 4,194,304 raster pixels, 4,096 semantic nodes and 4,096 link
regions. A callback record or pointer reply can contain up to 4,096 bytes.
A paint batch can contain up to 8 MiB.

Open Showcase's **HTML** screen and choose **Open offline preview** to see a
bounded pane with a prepared image and links handled by the application.
