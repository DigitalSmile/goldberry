package dev.goldberry.html.view;

import java.util.function.Consumer;

import dev.goldberry.content.ImageSource;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.css.cascade.ScopedRules;
import dev.goldberry.html.litehtml.HtmlNativeLibrary;
import dev.goldberry.html.litehtml.RetainedPane;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.style.StyleScope;

/// Displays prepared, offline HTML and embedded CSS using the optional litehtml engine.
///
/// ```java
/// Widget preview = HtmlLayoutView.isAvailable()
///         ? HtmlLayoutView.of(html).images(preparedImages::get).onLink(model::follow)
///         : HtmlView.of(html).images(preparedImages::get).onLink(model::follow);
/// ```
///
/// Mount the view in a bounded pane in a running Goldberry application. The pane
/// supplies the viewport. The engine retains the document on a virtual worker,
/// reflows it after resize and closes it after unmount. It supports offline
/// documents, with application-owned images and link handling. Text editing,
/// selection and a scrolling document surface are outside this renderer.
///
/// Use the matching `goldberry-html` native classifier and grant native access to
/// `dev.goldberry.html` in a named application. The application chooses a fallback.
///
/// Read more: [HTML view](https://goldberry.dev/docs/components/content.html#html-view).
public final class HtmlLayoutView implements Widget.Stateless {

    private static final ScopedRules FOCUS =
            ScopedRules.of(Stylesheet.parse(CascadeLayer.TOOLKIT_BASE, """
                litehtml-link:focus-visible { outline: 2px solid var(--gb-focus, #1642b0); }
                """).rules());

    private final RetainedPane pane;

    private HtmlLayoutView(RetainedPane pane) {
        this.pane = pane;
    }

    /// Whether a matching classifier or installed engine file is present.
    /// Library loading and layout errors are delivered through [#onFailure].
    public static boolean isAvailable() {
        return HtmlNativeLibrary.isAvailable();
    }

    /// Shows `html` with its embedded styles. Native layout begins after the pane is measured.
    public static HtmlLayoutView of(String html) {
        return new HtmlLayoutView(RetainedPane.of(html));
    }

    /// This view with a nonblocking resolver, called on the layout worker with original parsed image names.
    /// Return null for an unavailable image. The document retains lookups until the source or resolver changes.
    public HtmlLayoutView images(ImageSource source) {
        return new HtmlLayoutView(pane.images(source));
    }

    /// This view handing each activated link's original destination to `handler` on the UI thread.
    public HtmlLayoutView onLink(Consumer<String> handler) {
        return new HtmlLayoutView(pane.onLink(handler));
    }

    /// This view reporting current native load or layout failures to `handler` on the UI thread.
    /// A failed resize keeps the last raster visible and suspends its link actions.
    public HtmlLayoutView onFailure(Consumer<Throwable> handler) {
        return new HtmlLayoutView(pane.onFailure(handler));
    }

    @Override
    public Widget build(BuildContext context) {
        return new StyleScope(FOCUS, pane);
    }
}
