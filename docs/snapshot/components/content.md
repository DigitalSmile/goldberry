# Markdown, HTML and the web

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
