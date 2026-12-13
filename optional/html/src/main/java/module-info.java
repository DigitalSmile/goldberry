/// Parses Markdown and HTML into document models and renders them as widgets.
///
/// Applications opt in through the `goldberry-html` artifact. Each format has
/// its own parser, model and stylesheet. Both views share text shaping,
/// selection and image handling through the toolkit.
///
/// Read more:
/// [Markdown, HTML and the web](https://goldberry.dev/docs/components/content.html).
module dev.goldberry.html {

    /// The widget catalog. `markdown-view` is built from `column`, `row` and
    /// `text`, so a rendered document is ordinary widgets under the ordinary
    /// cascade — `transitive` because a [dev.goldberry.markdown.view.MarkdownView]
    /// is a [dev.goldberry.widget.Widget] and whoever holds one
    /// has to be able to say so.
    requires transitive dev.goldberry.widgets;

    /// The md4c wrapper and platform classifier discovery. Foreign memory and
    /// native call types stay behind the toolkit's document and widget APIs.
    requires dev.goldberry.natives;

    /// Finds the optional HTML engine beside a dynamically packaged executable.
    requires dev.goldberry.common;

    /// JSpecify's nullness annotations, for the packages under NullAway.
    requires transitive static org.jspecify;

    /// The furniture: [dev.goldberry.markdown.Markdown] parses,
    /// and [dev.goldberry.markdown.MarkdownSyntax] says which
    /// dialect it parses. An application names one of these and then works in the
    /// model.
    exports dev.goldberry.markdown;

    /// The document, as a tree of records — a sealed hierarchy an application
    /// pattern-matches over. This is the module's real surface: brd's note
    /// preview, an outline, a word count and a table of contents are all walks of
    /// it.
    exports dev.goldberry.markdown.model;

    /// Markdown out as HTML, which is what a document served over HTTP needs — and
    /// what `html-view` reads back in, which is the round trip a preview of served
    /// output is tested with.
    exports dev.goldberry.markdown.html;

    /// `markdown-view` — the widget. Its parts stay in here, because a part is
    /// styleable and not constructible.
    exports dev.goldberry.markdown.view;

    /// Marked text, the value a `rich-input` edits, as Markdown and back.
    exports dev.goldberry.markdown.marked;

    /// What the two content views share as **API**: today
    /// [dev.goldberry.content.ImageSource], which an application
    /// implements to say where a document's images come from — because a `src` is a
    /// string whose meaning is the application's and nothing here fetches anything.
    ///
    /// Its neighbours — `content.inline`, `content.image`, `content.entity` — are how
    /// the views are built and are exported to nobody: a part is styleable and not
    /// constructible.
    exports dev.goldberry.content;

    /// HTML in: [dev.goldberry.html.Html] parses, and its own
    /// documentation carries the list of what this is **not** — no browser, no
    /// scripting, no CSS engine, no HTML5 parsing algorithm.
    exports dev.goldberry.html;

    /// The page, as a tree of records: sealed over four node kinds, with an open
    /// tag name on an element so that `<my-callout>` is representable. An
    /// application's outline, link check and word count are walks of this.
    exports dev.goldberry.html.model;

    /// The widget-backed [dev.goldberry.html.view.HtmlView], optional
    /// [dev.goldberry.html.view.HtmlLayoutView] and their styling API.
    exports dev.goldberry.html.view;

    /// Marked text as HTML and back, and the `text/html` clipboard format a
    /// `rich-input` installs to keep a browser paste's formatting.
    exports dev.goldberry.html.marked;

    /// So the toolkit can read `markdown.css`.
    ///
    /// JPMS encapsulates **resources** as well as classes: a file inside a package
    /// of a named module is invisible to other modules unless the package is open,
    /// and `exports` is not enough — it governs types, not bytes. The
    /// reader is [dev.goldberry.css.Stylesheet#resource], which
    /// lives in `:core`, so that is the one module this is opened to.
    ///
    /// It is also the one thing about this module that **no test on the class path
    /// can catch**, because module encapsulation does not apply there: the first
    /// thing to find it missing was the showcase, on the module path, at its first
    /// frame. `MarkdownStylesTest` reads this descriptor from disk rather than
    /// trusting a call that happens to work under the test runner.
    opens dev.goldberry.markdown.view to dev.goldberry.core;

    /// And the same for `html.css`, which is the other half's master stylesheet and
    /// has the same problem: a resource beside a class is invisible to `:core` on the
    /// module path unless its package is open, and no class-path test can notice.
    /// `HtmlStylesTest` reads this descriptor from disk for exactly that reason.
    opens dev.goldberry.html.view to dev.goldberry.core;

    /// Every widget module announces its node names through a `WidgetCatalog`, and
    /// the build patches the `provides` into this descriptor from the `@Markup`
    /// annotations rather than asking anybody to keep a list.
    uses dev.goldberry.widgets.markup.WidgetCatalog;

    /// Applications can supply syntax colours for code blocks in either view.
    uses dev.goldberry.content.CodeHighlighter;

    /// Optional TeX layout for the Markdown view.
    uses dev.goldberry.content.FormulaRenderer;
}
