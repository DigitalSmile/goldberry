package dev.goldberry.markdown.view;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.bind.Observable;
import dev.goldberry.content.DocumentSource;
import dev.goldberry.content.ImageSource;
import dev.goldberry.content.select.SelectableDocument;
import dev.goldberry.content.source.DocumentInputs;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.markdown.Markdown;
import dev.goldberry.markdown.MarkdownExtension;
import dev.goldberry.markdown.MarkdownSyntax;
import dev.goldberry.markdown.model.Document;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.attr.Bindable;
import dev.goldberry.widgets.core.scroll.Scroll;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// Renders a Markdown document as Goldberry widgets.
///
/// ```java
/// var preview = MarkdownView.of(document).onLink(app::open);
/// var live = MarkdownView.following(model.source());
/// ```
///
/// ```kdl
/// split-pane {
///     text-area class="mono" bind="note.source" change="note.set-source"
///     scroll { markdown-view bind="note.source" }
/// }
/// ```
///
/// Use `markdown-view` in markup with a literal document or a `bind=` property.
/// A bound view parses the property's current text at build time and reuses
/// widgets for unchanged blocks. Add [MarkdownStyles#stylesheet()] beside the
/// widget stylesheets. Wrap the view in `scroll` to give the reader a viewport.
///
/// [#of(String)] parses text for display. Pass a [Document] to [#of(Document)]
/// when the application also uses the parsed model, for example to build an outline.
///
/// [#onLink(Consumer)] and [#onWikiLink(Consumer)] deliver destinations to the
/// application. [#onTask(IntConsumer)] reports the zero-based index of a task
/// when the reader presses its checkbox. Images use the application's
/// [ImageSource] and show their alt text when unresolved.
///
/// Drag to select text, double-click to select a word, triple-click to select
/// a block, or press `Ctrl+A` to select the document. Press `Ctrl+C` to copy.
///
/// Styles can justify wrapped prose and enable automatic hyphenation with
/// `hyphens: auto` and an English `lang`. Soft hyphens provide explicit
/// breaks in any language. Copying a selection preserves its source text.
///
/// Read more: [Markdown view](https://goldberry.dev/docs/components/content.html#markdown-view).
///
/// @param document what to render when nothing is bound — and what a bound view
///        falls back to before its property has a value, which is what a lenient
///        inflater produces for a path nothing answers
/// @param source the property the text comes from, or null
/// @param syntax the dialect used to parse a bound source
/// @param onLink handler for regular link destinations, or null to leave links inert
/// @param onWikiLink handler for wiki link targets, or null to leave wiki links inert
/// @param images resolver for image sources, or null to display alt text
/// @param onTask handler for task indices, or null to display read-only checkboxes
/// @param attributes the view's own `id`, classes and key. They land on the column
///        this builds, beside the `markdown` class every rule hangs off
@Markup("markdown-view")
public record MarkdownView(
        Document document,
        @Nullable Observable<?> source,
        MarkdownSyntax syntax,
        @Nullable Consumer<String> onLink,
        @Nullable Consumer<String> onWikiLink,
        @Nullable ImageSource images,
        @Nullable IntConsumer onTask,
        Attributes attributes)
        implements Widget.Stateless, Attributed<MarkdownView>, Bindable<MarkdownView> {

    /// Creates a view with optional binding and handlers. A null `syntax`
    /// uses [MarkdownSyntax#gitHub()] and a null `attributes` uses [Attributes#NONE].
    public MarkdownView(
            Document document,
            @Nullable Observable<?> source,
            @Nullable MarkdownSyntax syntax,
            @Nullable Consumer<String> onLink,
            @Nullable Consumer<String> onWikiLink,
            @Nullable ImageSource images,
            @Nullable IntConsumer onTask,
            @Nullable Attributes attributes) {
        Objects.requireNonNull(document, "document");
        syntax = syntax == null ? MarkdownSyntax.gitHub() : syntax;
        attributes = attributes == null ? Attributes.NONE : attributes;
        this.document = document;
        this.source = source;
        this.syntax = syntax;
        this.onLink = onLink;
        this.onWikiLink = onWikiLink;
        this.images = images;
        this.onTask = onTask;
        this.attributes = attributes;
    }

    /// A view of `document`.
    public MarkdownView(Document document) {
        this(document, null, MarkdownSyntax.gitHub(), null, null, null, null, Attributes.NONE);
    }

    /// The same, for a caller with a document, a source and a dialect and no handlers.
    public MarkdownView(
            Document document, @Nullable Observable<?> source, MarkdownSyntax syntax, Attributes attributes) {
        this(document, source, syntax, null, null, null, null, attributes);
    }

    /// This view, handing every link's destination to `handler`.
    ///
    /// What makes a link a `button.link` a reader can press rather than a coloured
    /// word. **Following it is still the application's**: nothing
    /// here opens a browser or resolves a relative path.
    public MarkdownView onLink(Consumer<String> handler) {
        return new MarkdownView(
                document,
                source,
                syntax,
                Objects.requireNonNull(handler, "handler"),
                onWikiLink,
                images,
                onTask,
                attributes);
    }

    /// The same for `[[wiki links]]`, which hand over their **target**.
    ///
    /// A separate handler because a target is a different kind of string: an href
    /// points somewhere, and a target names something in the application's own
    /// collection — which is the reason the extension exists at all. A view
    /// with an `onLink` and no `onWikiLink` draws its wiki links inert, which is
    /// honest: this application does not know what `[[Meeting]]` means.
    public MarkdownView onWikiLink(Consumer<String> handler) {
        return new MarkdownView(
                document,
                source,
                syntax,
                onLink,
                Objects.requireNonNull(handler, "handler"),
                images,
                onTask,
                attributes);
    }

    /// This view, drawing the images `source` can find.
    ///
    /// An unresolved image displays its alt text.
    public MarkdownView images(ImageSource source) {
        return new MarkdownView(
                document,
                this.source,
                syntax,
                onLink,
                onWikiLink,
                Objects.requireNonNull(source, "source"),
                onTask,
                attributes);
    }

    /// This view, with check boxes a reader can tick.
    ///
    /// `handler` is given the task's **ordinal** — the nth task in the document, from
    /// zero — and
    /// [dev.goldberry.markdown.Markdown#toggleTask(String, int)] is
    /// what turns that into a one-character edit of the source. The application owns
    /// the text throughout; the new document arrives through the binding that was
    /// already there.
    ///
    /// ```java
    /// MarkdownView.following(model.source())
    ///         .onTask(index -> notes.setSource(Markdown.toggleTask(notes.source(), index)));
    /// ```
    public MarkdownView onTask(IntConsumer handler) {
        return new MarkdownView(
                document,
                source,
                syntax,
                onLink,
                onWikiLink,
                images,
                Objects.requireNonNull(handler, "handler"),
                attributes);
    }

    /// A view of `document`.
    public static MarkdownView of(Document document) {
        return new MarkdownView(document);
    }

    /// Parses `markdown` in [MarkdownSyntax#gitHub()] and shows it.
    ///
    /// For the caller who has text and wants a preview and nothing else. An
    /// application that also wants an outline or a summary parses once itself and
    /// uses [#of(Document)].
    public static MarkdownView of(String markdown) {
        return of(Markdown.parse(markdown));
    }

    /// The same, in a dialect of the application's choosing.
    public static MarkdownView of(String markdown, MarkdownSyntax syntax) {
        return of(Markdown.parse(markdown, syntax));
    }

    /// A view that **follows** `source`, re-parsing whatever text it holds.
    ///
    /// The Java spelling of `bind=`. What an editor's preview is: the property is
    /// the document, and this node rebuilds when it changes.
    public static MarkdownView following(Observable<?> source) {
        return new MarkdownView(
                Document.EMPTY, Objects.requireNonNull(source, "source"), MarkdownSyntax.gitHub(), Attributes.NONE);
    }

    /// The same, in a dialect of the application's choosing.
    public static MarkdownView following(Observable<?> source, MarkdownSyntax syntax) {
        return new MarkdownView(
                Document.EMPTY,
                Objects.requireNonNull(source, "source"),
                Objects.requireNonNull(syntax, "syntax"),
                Attributes.NONE);
    }

    /// This view, reading a different dialect.
    public MarkdownView syntax(MarkdownSyntax value) {
        return new MarkdownView(document, source, value, onLink, onWikiLink, images, onTask, attributes);
    }

    /// Shows a large document one section at a time, with a keyboard-accessible
    /// section chooser and its own vertical viewport. Give the preview a bounded
    /// height in its parent layout.
    ///
    /// A top-level heading begins a section. Long runs are split between blocks,
    /// so one large table, list or code block is still rendered as a whole. Links,
    /// images and task handlers follow this view's configuration. Task indices
    /// still refer to the full document.
    ///
    /// Selection and copy operate within the current section. Use [#virtualized()]
    /// for continuous scrolling and whole-document selection in a bounded viewport.
    public Widget sectioned() {
        return new SectionedMarkdown(this);
    }

    /// Scrolls through a large document in its own vertical viewport. Give the
    /// viewport a bounded width and height. Top-level blocks near the viewport
    /// are mounted together with their contents. Selection and copy can span
    /// the complete document.
    ///
    /// ```java
    /// MarkdownView.of(report).onLink(model::openLink).virtualized()
    /// ```
    ///
    /// Read more: [Markdown view](https://goldberry.dev/docs/components/content.html#markdown-view).
    public Widget virtualized() {
        return new Virtualized(this);
    }

    /// Returns the document to render using the current value of the binding.
    ///
    /// An absent binding or a null value falls back to the original document.
    /// An empty string produces [Document#EMPTY].
    public Document resolved() {
        if (source == null) {
            return document;
        }
        var value = source.get();
        if (value == null) {
            return document;
        }
        var text = String.valueOf(value);
        return text.isEmpty() ? Document.EMPTY : Markdown.parse(text, syntax);
    }

    @Override
    public MarkdownView bound(Observable<?> value) {
        return new MarkdownView(document, value, syntax, onLink, onWikiLink, images, onTask, attributes);
    }

    @Override
    public @Nullable Observable<?> binding() {
        return source;
    }

    @Override
    public MarkdownView withAttributes(Attributes attributes) {
        return new MarkdownView(document, source, syntax, onLink, onWikiLink, images, onTask, attributes);
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public Widget build(BuildContext context) {
        return buildDocument(false);
    }

    private Widget buildDocument(boolean virtualized) {
        var document = resolved();
        // **Wrapped rather than returned bare**, because a rendered document is
        // something a reader selects text in — and a selection is state that has to
        // survive the re-parse a keystroke causes.
        //
        // A fold per build, because it counts the tasks and the words it has seen as
        // it walks — and a build is exactly one walk of one document.
        var selectable = new SelectableDocument(
                (minter, memo, overlay) -> {
                    // The wiring is the memo's, not this build's: a block handed back from an
                    // earlier keystroke still has to reach the handler the application is
                    // holding now, and an application that writes `onLink(this::open)` in its
                    // own build hands over a new object every frame.
                    var wiring = memo.<MarkdownWiring>held(MarkdownWiring::new);
                    wiring.of(onLink, onWikiLink, images, onTask);
                    var widgets = new MarkdownWidgets(wiring, minter);
                    return virtualized
                            ? widgets.virtualDocument(document, attributes, overlay, memo)
                            : widgets.document(document, attributes, overlay, memo);
                },
                virtualized ? VirtualMarkdown::tab : null);
        return virtualized ? new Scroll(selectable).tabStopOnlyWhenScrollable() : selectable;
    }

    private record Virtualized(MarkdownView view) implements Widget.Stateless {

        @Override
        public @Nullable Observable<?> binding() {
            return view.binding();
        }

        @Override
        public @Nullable Object key() {
            return view.key();
        }

        @Override
        public Widget build(BuildContext context) {
            return view.buildDocument(true);
        }
    }

    /// Builds a `markdown-view` from markup.
    ///
    /// The node's argument is the **Markdown source** and `bind=` is a property to
    /// follow; a node with both keeps the argument as what is shown until the
    /// property answers, which is what a lenient registry does everywhere else.
    ///
    /// ```kdl
    /// markdown-view "A *little* document."
    /// markdown-view bind="note.source" syntax="commonmark"
    /// markdown-view bind="note.source" link="app.open" images="app.assets" task="note.toggle-task"
    /// ```
    ///
    /// To display a file, load its text in the application and pass it to the view.
    /// Set `math=#true` to recognize `$…$` and `$$…$$` formulas.
    /// The `images=` handle names the [ImageSource] used within the document.
    /// Without a positional document argument, `src=` may name a [DocumentSource].
    ///
    /// @throws IllegalArgumentException if the node has children, invalid source markup or an unknown dialect
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        if (!children.isEmpty()) {
            throw new IllegalArgumentException("markdown-view takes its document through an argument, src= or bind=;"
                    + " it has " + children.size() + " child node(s)");
        }
        var syntax = syntax(node.stringProperty("syntax"));
        if (node.booleanProperty("math")) {
            syntax = syntax.with(MarkdownExtension.MATH);
        }
        var text = DocumentInputs.text(node, wiring);
        var task = wiring.valued(node, "task");
        return new MarkdownView(
                text.isEmpty() ? Document.EMPTY : Markdown.parse(text, syntax),
                wiring.bound(node),
                syntax,
                wiring.valued(node, "link"),
                wiring.valued(node, "wikilink"),
                // `images=` names an **object** rather than an action, because what it
                // names is neither a value nor a method -- the third registry's whole
                // job.
                wiring.handle(node, "images", ImageSource.class),
                // The ordinal crosses as the string a document would have written,
                // which is the one shape a valued action takes: an application that
                // wants an `int` parses it in Java, where a bad value is a bug it can
                // see.
                task == null ? null : index -> task.accept(String.valueOf(index)),
                Attributes.of(node));
    }

    /// The dialect a document named.
    ///
    /// Two words rather than a list of extensions, because a document choosing bit
    /// by bit is a document that has opinions about md4c's flags — and Java is where
    /// a `MarkdownSyntax` is composed. Absent is [MarkdownSyntax#gitHub()], which is
    /// what people mean by Markdown; a *misspelt* one is refused, because that is a
    /// document saying something it does not mean.
    private static MarkdownSyntax syntax(@Nullable String name) {
        if (name == null || name.isBlank()) {
            return MarkdownSyntax.gitHub();
        }
        return switch (name.trim().toLowerCase(Locale.ROOT)) {
            case "github" -> MarkdownSyntax.gitHub();
            case "commonmark" -> MarkdownSyntax.commonMark();
            default ->
                throw new IllegalArgumentException(
                        "a markdown-view's syntax is \"github\" or \"commonmark\", not \"" + name + "\"");
        };
    }
}
