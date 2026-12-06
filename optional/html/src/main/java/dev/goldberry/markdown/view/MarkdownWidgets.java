package dev.goldberry.markdown.view;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.content.FormulaRenderer;
import dev.goldberry.content.ImageSource;
import dev.goldberry.content.code.CodeLines;
import dev.goldberry.content.image.Picture;
import dev.goldberry.content.inline.Words;
import dev.goldberry.content.select.BlockMemo;
import dev.goldberry.content.select.ParagraphLine;
import dev.goldberry.content.select.word.WordMinter;
import dev.goldberry.markdown.model.Block;
import dev.goldberry.markdown.model.BulletList;
import dev.goldberry.markdown.model.CellAlignment;
import dev.goldberry.markdown.model.Code;
import dev.goldberry.markdown.model.CodeBlock;
import dev.goldberry.markdown.model.Document;
import dev.goldberry.markdown.model.Emphasis;
import dev.goldberry.markdown.model.Formula;
import dev.goldberry.markdown.model.Heading;
import dev.goldberry.markdown.model.HtmlBlock;
import dev.goldberry.markdown.model.Image;
import dev.goldberry.markdown.model.Inline;
import dev.goldberry.markdown.model.Inlines;
import dev.goldberry.markdown.model.Item;
import dev.goldberry.markdown.model.LineBreak;
import dev.goldberry.markdown.model.Link;
import dev.goldberry.markdown.model.NumberedList;
import dev.goldberry.markdown.model.Paragraph;
import dev.goldberry.markdown.model.Quote;
import dev.goldberry.markdown.model.RawHtml;
import dev.goldberry.markdown.model.Strong;
import dev.goldberry.markdown.model.Struck;
import dev.goldberry.markdown.model.Table;
import dev.goldberry.markdown.model.TableCell;
import dev.goldberry.markdown.model.TableRow;
import dev.goldberry.markdown.model.Text;
import dev.goldberry.markdown.model.ThematicBreak;
import dev.goldberry.markdown.model.Underlined;
import dev.goldberry.markdown.model.WikiLink;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.core.Row;
import dev.goldberry.widgets.core.scroll.Scroll;
import dev.goldberry.widgets.core.scroll.ScrollAxis;

/// The document, as widgets.
///
/// Every node of the model becomes `column`, `row` and `text` from the catalog, with
/// classes on them that `markdown.css` styles — so a rendered document is laid out by
/// Yoga, styled by the cascade and painted by the same painter as every button on the
/// screen. There is no engine here, no second text stack and nothing that a theme
/// cannot restyle, which is what made Markdown the toolkit's problem rather than an
/// application's.
///
/// ## What it does when the application has wired it
///
/// Three things that used to be on the list below and are not any more, each because
/// an application answered a question only it can:
///
/// - **A link is a `button.link`** when the view has an `onLink` — one widget for the
///   whole run, so it is a Tab stop and a hover rather than four coloured words.
///   Following it is still the application's, and a view with no handler draws the
///   link inert.
/// - **An image is drawn** when an [ImageSource] can find it, and is its alt text
///   otherwise. Nothing here fetches anything.
/// - **A task box is pressable** when the view has an `onTask`, which is handed the
///   task's **ordinal** — the nth task in the document. `Markdown.toggleTask` is the
///   other half: it flips that one marker in the source, and the binding brings the
///   new document back.
///
/// Paragraphs group adjacent words in the same style for shaping. A hard
/// break separates two paragraphs in the same block.
final class MarkdownWidgets implements BlockMemo.Fold<Block> {

    /// The `md-word` namespace, which is all this fold and
    /// `html-view`'s disagree about — see [Words]. Per fold rather than static,
    /// because the words it makes report where they land, and where they land is a
    /// fact about *this* document.
    private final Words words;

    /// Where the blocks are, which only the fold knows — see [WordMinter].
    private final WordMinter minter;

    /// What a link, a task box and an image reach the application through — one
    /// object for the life of the view, so a block built three keystrokes ago still
    /// presses the handler the application is holding now ([MarkdownWiring]).
    private final MarkdownWiring wiring;

    /// How many task items this fold has built, which is the **index** the next one
    /// reports.
    ///
    /// A field rather than a parameter threaded through nine methods, and the reason
    /// it is safe is that a fold is one walk of one document by one object: the
    /// counter is created with it and thrown away with it. It is also why this class
    /// stopped being static — see [MarkdownView#build].
    ///
    /// It is in [#mark()] too, because a fold that skipped a block has to carry on
    /// counting from where that block left off.
    private int tasksSeen;

    private @Nullable String actionPrefix;
    private int actionsSeen;

    /// Whether the block being built drew alt text for an image the application could
    /// not find yet — see [BlockMemo.Fold#keep()].
    private boolean imageMissing;

    MarkdownWidgets(MarkdownWiring wiring, WordMinter minter) {
        this.wiring = wiring;
        this.minter = minter;
        this.words = Words.prefixed("md", minter);
    }

    /// The whole document, as one column.
    ///
    /// `attributes` is the view's own — an `id` and classes from a KDL document or
    /// from Java — merged with `markdown`, which is the class every rule in the
    /// stylesheet hangs off.
    ///
    /// The top-level blocks go through `memo`, which is what makes a keystroke cheap: a
    /// paragraph nobody typed in gets the **same widget instance** it had last frame,
    /// and `Element.update` stops at an identical description rather than walking
    /// under it.
    Widget document(Document document, Attributes attributes, Widget overlay, BlockMemo memo) {
        // The overlay first, because paint order is document order and the wash goes
        // behind the words. It is absolutely positioned, so it is in no
        // column and takes no gap.
        var children = new ArrayList<Widget>();
        children.add(overlay);
        children.addAll(memo.blocks(document.blocks(), this));
        return new Column(children, with(attributes, "markdown"));
    }

    Widget virtualDocument(Document document, Attributes attributes, Widget overlay, BlockMemo memo) {
        var prefix = wiring.actionPrefix();
        actionPrefix = prefix;
        var blocks = memo.blocks(document.blocks(), this);
        // A top-level widget can contain several selection blocks, such as a table's cells.
        var starts = new int[blocks.size() + 1];
        var actions = new int[starts.length];
        for (int i = 0; i < blocks.size(); i++) {
            var mark = (Mark) memo.before(i);
            starts[i] = mark.words().opened();
            actions[i] = mark.actions();
        }
        starts[blocks.size()] = minter.mark().opened();
        actions[blocks.size()] = actionsSeen;
        return new VirtualMarkdown(
                blocks,
                with(attributes, "markdown"),
                overlay,
                (first, past) -> minter.mounted(starts[first], starts[past]),
                new VirtualMarkdown.Actions(prefix, actions));
    }

    // --- what the memo asks -----------------------------------------------------

    /// Where this fold is standing.
    ///
    /// @param words where the minter is, so a skipped block's entries are kept
    /// @param tasks how many task boxes have been numbered
    /// @param actions how many keyboard targets have been numbered
    /// @param actionPrefix the scope of keyboard targets in a virtual document
    /// @param wiring what the view has been given, because a link with no handler is
    ///        drawn inert and is a different widget, and a picture is whatever this
    ///        build's [ImageSource] answered — see [MarkdownWiring#signature()]
    private record Mark(
            WordMinter.Mark words,
            int tasks,
            int actions,
            @Nullable String actionPrefix,
            int wiring) {}

    @Override
    public Widget build(Block source) {
        imageMissing = false;
        return block(source);
    }

    @Override
    public boolean keep() {
        return !imageMissing;
    }

    @Override
    public Object mark() {
        return new Mark(minter.mark(), tasksSeen, actionsSeen, actionPrefix, wiring.signature());
    }

    @Override
    public boolean canResume(Object mark) {
        return mark instanceof Mark(var minted, var _, var _, var _, var _) && minter.canResume(minted);
    }

    @Override
    public void resume(Object mark) {
        var resumed = (Mark) mark;
        minter.resume(resumed.words());
        tasksSeen = resumed.tasks();
        actionsSeen = resumed.actions();
    }

    private List<Widget> blocks(List<? extends Block> blocks) {
        var widgets = new ArrayList<Widget>(blocks.size());
        for (var block : blocks) {
            widgets.add(block(block));
        }
        return widgets;
    }

    private Widget block(Block block) {
        // Every block is where a copied selection gets a newline and where a
        // triple-click stops.
        minter.block();
        return switch (block) {
            case Document(var children) -> new Column(blocks(children), classes("markdown"));
            case Heading(var level, var content) -> prose(content, "md-heading", "md-h" + level);
            case Paragraph(var content) -> prose(content);
            case Quote(var children) -> quote(children);
            case BulletList(var tight, var items) -> bulletList(tight, items);
            case NumberedList(var start, var tight, var items) -> numberedList(start, tight, items);
            case Item item -> item("•", item);
            case CodeBlock codeBlock -> codeBlock(codeBlock);
            case ThematicBreak _ -> new Row(List.of(), classes("md-rule"));
            // The markup as the text it is. A widget renderer with no HTML engine
            // under it has no honest alternative, and showing nothing would lose
            // content the author meant to keep.
            case HtmlBlock(var html) ->
                new Row(List.of(words.whole(html, Set.of("md-raw"))), classes("md-prose", "md-line"));
            case Table table -> table(table);
            case TableRow row -> row(row, true);
            case TableCell cell -> cell(cell, false);
        };
    }

    private static final class Formulas {
        static final @Nullable FormulaRenderer RENDERER =
                ServiceLoader.load(FormulaRenderer.class).findFirst().orElse(null);
    }

    // --- prose -----------------------------------------------------------------

    /// Each hard line is a shaped paragraph and shares the block's style.
    private Widget prose(List<Inline> content, String... extra) {
        minter.block();
        var pieces = new ArrayList<Words.Piece>();
        inlines(pieces, content, Set.of());
        var lines = words.lines(pieces);
        var classes = new ArrayList<String>(extra.length + 2);
        classes.add("md-prose");
        if (content.size() == 1 && content.getFirst() instanceof Formula formula && formula.display()) {
            classes.add("md-formula-display");
        }
        classes.add(lines.size() == 1 ? "md-line" : "md-lines");
        classes.addAll(List.of(extra));
        var attributes = classes(classes.toArray(String[]::new));
        if (lines.size() == 1) {
            return ParagraphLine.of(lines.getFirst(), attributes);
        }
        var rows = new ArrayList<Widget>(lines.size());
        for (var line : lines) {
            rows.add(ParagraphLine.of(line, classes("md-line")));
        }
        return new Column(rows, attributes);
    }

    private static Words.Piece formula(Formula formula, Set<String> marks) {
        var renderer = Formulas.RENDERER;
        if (renderer == null) {
            return new Words.Fragment(formula.delimited(), Words.and(marks, "md-code"), true);
        }
        var style = Attributes.NONE.classes(marks.toArray(String[]::new));
        return new Words.Node(renderer.formula(formula.tex(), style), formula.delimited());
    }

    /// Walks the inline tree, carrying the marks a fragment is inside down with it.
    ///
    /// Fragments rather than widgets, because a word can span two of them: `*a*, b` is
    /// an emphasised fragment and then `, b`, and the comma belongs to the word in
    /// front of it. [Words#tokens] is what groups them.
    private void inlines(List<Words.Piece> out, List<? extends Inline> content, Set<String> marks) {
        for (var inline : content) {
            switch (inline) {
                case Text(var text) -> out.add(new Words.Fragment(text, marks, false));
                // Whitespace inside a code span is content, so the fragment is atomic:
                // `a  b` in backticks is two spaces the author wrote.
                case Code(var code) -> out.add(new Words.Fragment(code, Words.and(marks, "md-code"), true));
                case Formula formula -> out.add(formula(formula, marks));
                case Emphasis(var children) -> inlines(out, children, Words.and(marks, "md-em"));
                case Strong(var children) -> inlines(out, children, Words.and(marks, "md-strong"));
                case Struck(var children) -> inlines(out, children, Words.and(marks, "md-struck"));
                case Underlined(var children) -> inlines(out, children, Words.and(marks, "md-underline"));
                case Link(var href, var _, var _, var children) ->
                    link(out, href, children, Words.and(marks, "md-link"), wiring.links());
                case WikiLink(var target, var children) ->
                    link(out, target, children, Words.and(marks, "md-wikilink"), wiring.wikiLinks());
                case Image(var src, var _, var alt) -> image(out, src, alt, Words.and(marks, "md-image"));
                case RawHtml(var html) -> out.add(new Words.Fragment(html, Words.and(marks, "md-raw"), true));
                // **The two breaks are two different things, and this is where they
                // stop being the same one.** A soft break is a newline the author's
                // editor happened to put in, so it ends the token and the line reflows;
                // a hard break is a line they ended, so it is a boundary `prose` cuts
                // the paragraph at. No `spacer` with `flex-grow` anywhere
                // near it: that fills the rest of the line, which makes the line before
                // a break look justified.
                case LineBreak(var hard) -> out.add(hard ? Words.Break.HARD : Words.Fragment.SEPARATOR);
            }
        }
    }

    /// A link, as the one widget a reader can press.
    ///
    /// **This is what `markdown-view` could not do**, and the reason it can now is not
    /// an engine: it is that [Words.Piece] can carry a widget, so a link's whole run is
    /// a single `button.link` in the middle of a line rather than four words that would
    /// each have to hover on their own. The full stop after it
    /// stays against it, because the button is part of the same token.
    ///
    /// A link with **no text** — one wrapping only an image, or an empty destination —
    /// is folded inline instead, because a button with nothing on it has nothing to
    /// click and nothing to read out.
    ///
    /// **A hard break inside a link does not break the line**, and this is the one place
    /// a hard break is not a line ending: the whole run is one `button.link` — one Tab
    /// stop, one hover, one press — and two buttons for one destination is a worse lie
    /// to a reader than a line that did not end where they typed. So the break becomes
    /// a space in the label, which is also what a copy of it says. [Inlines#text] is
    /// where the newline comes from, and it is right to produce one: the `<br>` of the
    /// HTML writer is what it is for.
    private void link(
            List<Words.Piece> out,
            String destination,
            List<Inline> children,
            Set<String> marks,
            @Nullable Consumer<String> handler) {

        var label = Inlines.text(children).replace('\n', ' ');
        if (destination.isBlank() || label.isBlank()) {
            inlines(out, children, marks);
            return;
        }
        var target = destination;
        var press = handler == null ? null : (Runnable) () -> handler.accept(target);
        var classes = new LinkedHashSet<String>();
        // The `link` variant first, then the marks -- so a stylesheet restyling a
        // document's links does not have to restate the variant.
        classes.add("link");
        classes.addAll(marks);
        var attributes = Attributes.NONE.classes(classes.toArray(String[]::new));
        attributes = attributes.id(nextAction());
        out.add(new Words.Node(new Button(label, null, press, false, attributes), label));
    }

    /// An image: the picture when the application can find it, the alt text when it
    /// cannot.
    private void image(List<Words.Piece> out, String src, String alt, Set<String> marks) {
        var image = wiring.image(src);
        if (image == null) {
            // **Noted, so the memo does not keep this block.** An `ImageSource` answers
            // null while it loads and the picture arrives on a later frame,
            // and a block handed back unbuilt would never ask again.
            imageMissing = true;
        }
        if (image != null) {
            // Nothing for a copy, which is what a browser puts on the clipboard for an
            // image: the alt text is what a reader who cannot see it is told, not what
            // somebody copying the sentence round it wants in the middle of it.
            out.add(new Words.Node(new Picture(image, alt), ""));
            return;
        }
        if (!alt.isBlank()) {
            out.add(new Words.Fragment(alt, marks, false));
        }
    }

    /// A quotation: its blocks, in a box whose `border-left` is the bar.
    ///
    /// The bar was a widget beside the blocks while the toolkit's CSS subset had one
    /// border for a whole box and no way to ask for an edge. Now that a border has four
    /// sides it is a declaration in `markdown.css`.
    private Widget quote(List<Block> children) {
        var body = new Column(blocks(children), classes("md-quote-body"));
        return new Row(List.of(body), classes("md-quote"));
    }

    // --- lists -----------------------------------------------------------------

    private Widget bulletList(boolean tight, List<Item> items) {
        var rows = new ArrayList<Widget>(items.size());
        for (var item : items) {
            rows.add(item("•", item));
        }
        return new Column(rows, classes("md-list", tight ? "tight" : "loose"));
    }

    private Widget numberedList(int start, boolean tight, List<Item> items) {
        var rows = new ArrayList<Widget>(items.size());
        for (var i = 0; i < items.size(); i++) {
            rows.add(item((start + i) + ".", items.get(i)));
        }
        return new Column(rows, classes("md-list", tight ? "tight" : "loose"));
    }

    /// One item: its mark in the gutter, its blocks beside it.
    ///
    /// A task's mark is the drawn check box rather than the bullet, because a list of
    /// things to do is not a list of bullet points — and that is the one place a
    /// document's *state* shows in the rendering.
    ///
    /// **`bullet` is the text and not the widget**, so that a task's bullet is never
    /// built. Minting a word is not free of consequence — it registers what the word
    /// says with the selection geometry — so a version of this that took the widget
    /// and dropped it left a `•` per task in every Ctrl+A and every copy, invisible on
    /// the screen and in the clipboard of anybody who selected a list of things to do.
    private Widget item(String bullet, Item item) {
        // The ordinal is assigned **here**, in document order, and it is what
        // `Markdown.toggleTask` counts in the source: the nth task box on the screen
        // is the nth task marker in the text.
        var mark = item.task() ? taskMark(item.done()) : marker(bullet);
        var body = new Column(blocks(item.blocks()), classes("md-item-body"));
        return new Row(List.of(mark, body), classes("md-item"));
    }

    /// A task's check box, pressable when the view was told what a press means.
    private Widget taskMark(boolean done) {
        var index = tasksSeen++;
        var handler = wiring.tasks();
        return handler == null ? new TaskMark(done) : new TaskMark(done, () -> handler.accept(index), nextAction());
    }

    private @Nullable String nextAction() {
        return actionPrefix == null ? null : actionPrefix + actionsSeen++;
    }

    /// A marker in the gutter — a bullet or a number — as a **word** of the document,
    /// which is why nothing may call this for an item that turns out not to want one:
    /// the word is registered with the selection geometry here, whatever becomes of
    /// the widget afterwards.
    private Widget marker(String text) {
        minter.block();
        return new Row(List.of(words.whole(text, Set.of())), classes("md-marker"));
    }

    // --- code ------------------------------------------------------------------

    /// A fence, as one `text` per line.
    ///
    /// One per line and not one `text` holding the newlines, because a `text` wraps
    /// and a program does not: the lines are boxes in a column, each clipped at the
    /// fence's edge. The language names a highlighter and appears as a caption.
    private Widget codeBlock(CodeBlock block) {
        var parts = new ArrayList<Widget>(2);
        var language = block.language();
        if (language != null && !language.isBlank()) {
            minter.block();
            parts.add(words.whole(language, Set.of("md-code-language")));
        }
        var lines = CodeLines.render(block.code(), block.lines(), language, "md-code-line", words);
        parts.add(sideways(new Column(lines, classes("md-code-lines")), "md-code-scroll"));
        return new Column(parts, classes("md-code-block"));
    }

    /// The lines of a fence in a viewport that moves sideways, so a line longer
    /// than the pane is scrolled to rather than cut short. One child, because a
    /// horizontal viewport lays its children out in a row. A Tab stop only while
    /// something is out of sight, so a fence that fits costs the keyboard nothing.
    private static Widget sideways(Widget lines, String name) {
        return new Scroll(List.of(lines), ScrollAxis.HORIZONTAL, classes(name)).tabStopOnlyWhenScrollable();
    }

    // --- tables ----------------------------------------------------------------

    private Widget table(Table table) {
        var rows = new ArrayList<Widget>(table.head().size() + table.body().size());
        table.head().forEach(row -> rows.add(row(row, rows.isEmpty())));
        table.body().forEach(row -> rows.add(row(row, rows.isEmpty())));
        return new Column(rows, classes("md-table"));
    }

    /// One row, and whether it is the table's top one — which draws no rule above
    /// it, because the table's own border is already there.
    private Widget row(TableRow row, boolean first) {
        var cells = new ArrayList<Widget>(row.cells().size());
        for (var i = 0; i < row.cells().size(); i++) {
            cells.add(cell(row.cells().get(i), i == 0));
        }
        var kind = row.header() ? "head" : "body";
        return new Row(cells, first ? classes("md-row", kind, "first") : classes("md-row", kind));
    }

    /// One cell — shaped text, like a paragraph, with the column's
    /// alignment and the border-suppressing `first` class on the leftmost one.
    private Widget cell(TableCell cell, boolean first) {
        minter.block();
        var fragments = new ArrayList<Words.Piece>();
        inlines(fragments, cell.content(), Set.of());
        var classes = new ArrayList<String>(4);
        classes.add("md-cell");
        if (cell.header()) {
            classes.add("head-cell");
        }
        if (first) {
            classes.add("first");
        }
        switch (cell.alignment()) {
            case CellAlignment.CENTER -> classes.add("center");
            case CellAlignment.END -> classes.add("end");
            // The start edge is what a cell does anyway, so `start` and `default` are
            // the same rendering -- and saying so here is cheaper than a rule that
            // repeats the default.
            case CellAlignment.START, CellAlignment.DEFAULT -> {}
        }
        return ParagraphLine.of(words.tokens(fragments), classes(classes.toArray(String[]::new)));
    }

    // --- attributes ------------------------------------------------------------

    private static Attributes classes(String... names) {
        return Attributes.NONE.classes(names);
    }

    /// `attributes` with `first` added to its classes, keeping its id and key.
    private static Attributes with(Attributes attributes, String first) {
        var classes = new ArrayList<String>(attributes.classes().size() + 1);
        classes.add(first);
        classes.addAll(attributes.classes());
        return attributes.classes(classes.toArray(String[]::new));
    }
}
