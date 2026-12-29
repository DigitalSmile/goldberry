package dev.goldberry.widgets.form.textinput;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.input.event.PreeditEvent;
import dev.goldberry.input.event.TextEvent;
import dev.goldberry.input.hit.Extent;
import dev.goldberry.layout.FlexDirection;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.BoxPainter;
import dev.goldberry.paint.BoxPainter.Placed;
import dev.goldberry.paint.TestFrames;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.WidgetRenderer;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.TestHost;
import dev.goldberry.widgets.controls.TestFont;
import dev.goldberry.widgets.form.parts.Underline;

/// A `text-input` being typed into by an input method.
///
/// The claim under all of it is the one the canvas made first and the catalog's
/// own fields carry — **a composition is not an edit**. Every
/// test here is a way for that to be false: the value changing, the model being
/// told, the undo history growing, a ghost left after `Escape`.
///
/// The `password` case is the one decision in G16 that was not mechanical, and it
/// has its own test: a candidate window is a second, unmasked window showing what
/// is being typed, so a masked field refuses to compose exactly as Windows's and
/// macOS's secure fields do.
class TextInputPreeditTest {

    private final TestHost host = new TestHost();

    private ElementTree mounted(TextInput input) {
        var tree = new ElementTree(input, host);
        render(tree);
        field(tree).measured(new Extent(200, 32), new Extent(200, 32));
        field(tree).onFocusChanged(true, false);
        render(tree);
        return tree;
    }

    private void render(ElementTree tree) {
        tree.flush();
        new WidgetRenderer(List.of(Controls.baseStylesheet(), Theme.NORD_DARK.load()), TestFont.get()).render(tree);
    }

    private TextField field(ElementTree tree) {
        return (TextField) tree.root().children().getFirst().widget();
    }

    private String text(ElementTree tree) {
        return ((TextInputState) tree.root().state().orElseThrow()).heldText();
    }

    private void compose(ElementTree tree, String composition, int start, int length) {
        field(tree).onPreedit(new PreeditEvent(composition, start, length, null));
        render(tree);
    }

    private void compose(ElementTree tree, String composition) {
        compose(tree, composition, -1, -1);
    }

    private void type(ElementTree tree, String committed) {
        field(tree).onText(new TextEvent(committed, null));
        render(tree);
    }

    @Test
    @DisplayName("does not put the composition in the value")
    void doesNotEdit() {
        var tree = mounted(new TextInput());
        type(tree, "ab");

        compose(tree, "にほんご");

        assertEquals("ab", text(tree), "a composition the user has not accepted is not in the field's value");
    }

    @Test
    @DisplayName("draws it inside the text, so the characters after it move along")
    void splicesItIntoWhatIsDrawn() {
        var tree = mounted(new TextInput());
        type(tree, "ab");
        field(tree).editor().move(TextEditor.Motion.LEFT, false, false);
        render(tree);

        compose(tree, "XY");

        assertEquals("aXYb", field(tree).display());
        assertTrue(field(tree).composing().isActive());
        assertEquals(1, field(tree).composing().start());
        assertEquals(3, field(tree).composing().end());
    }

    @Test
    @DisplayName("puts the caret inside the composition, where the input method has it")
    void caretIsInsideTheComposition() {
        var tree = mounted(new TextInput());

        compose(tree, "XY", 2, 0);

        assertEquals(2, field(tree).edit().caret(), "a caret before the composition would sit behind the text");
    }

    @Test
    @DisplayName("never tells the model, however long the composition gets")
    void neverReportsACompositionx() {
        var seen = new java.util.ArrayList<String>();
        var tree = mounted(new TextInput("", seen::add));

        compose(tree, "に");
        compose(tree, "にほ");
        compose(tree, "にほん");

        assertEquals(List.of(), seen, "three keystrokes of composing is nothing an application should hear about");
    }

    @Test
    @DisplayName("the accepted candidate is one edit, and the composition goes with it")
    void commitIsOneEdit() {
        var seen = new java.util.ArrayList<String>();
        var tree = mounted(new TextInput("", seen::add));
        compose(tree, "にほんご");

        type(tree, "日本語");

        assertEquals("日本語", text(tree));
        assertEquals(List.of("日本語"), seen, "one change, for the conversion rather than for each keystroke");
        assertFalse(field(tree).composing().isActive(), "an accepted candidate must not also stay underlined");
        assertEquals("日本語", field(tree).display());
    }

    @Test
    @DisplayName("an abandoned composition leaves nothing behind")
    void abandonedCompositionClears() {
        var tree = mounted(new TextInput());
        type(tree, "ab");
        compose(tree, "にほんご");

        compose(tree, "");

        assertFalse(field(tree).composing().isActive());
        assertEquals("ab", field(tree).display(), "a ghost left on screen is what forgetting this looks like");
    }

    @Test
    @DisplayName("losing focus ends the composition, because the empty event goes elsewhere")
    void blurEndsTheComposition() {
        var tree = mounted(new TextInput());
        compose(tree, "にほ");

        field(tree).onFocusChanged(false, false);
        render(tree);

        assertFalse(field(tree).composing().isActive());
        assertEquals("", field(tree).display());
    }

    @Test
    @DisplayName("an underline covers the composition, and only while there is one")
    void drawsAnUnderline() {
        var tree = mounted(new TextInput());

        assertFalse(underline(tree).visible(), "nothing is being composed, so there is nothing to underline");

        compose(tree, "にほ");

        assertTrue(underline(tree).visible());
    }

    private Map<String, Placed> placed(ElementTree tree, String css) {
        var sheets = new ArrayList<>(Controls.stylesheets(Theme.NORD_DARK));
        sheets.add(Stylesheet.parse(CascadeLayer.APPLICATION, css));
        tree.flush();
        var box = new WidgetRenderer(sheets, TestFont.get()).render(tree);
        var target = TestFrames.of(200, 100, 1);
        try {
            var parts = new HashMap<String, Placed>();
            BoxPainter.forEachPlacedBox(
                    target.frame(), Box.of().direction(FlexDirection.COLUMN).children(box), part -> {
                        if (part.box().owner() instanceof Element element) {
                            parts.put(element.type(), part);
                        }
                    });
            return parts;
        } finally {
            target.end();
        }
    }

    @Test
    void compositionRuleFollowsTheBottomOfTheCentredLine() {
        var tree = mounted(new TextInput());
        compose(tree, "MIME");
        var parts = placed(tree, "text-input { height: 64px }");
        var rule = parts.get("text-composition").layout();
        var caret = parts.get("text-caret").layout();
        assertEquals(caret.bottom(), rule.bottom(), 1);
        assertEquals(Underline.THICKNESS, rule.height(), 0.01);
        assertEquals(caret.left(), rule.right(), 1);
    }

    @Test
    void selectionAndCaretUseTheValueFont() {
        var tree = mounted(new TextInput("MIME", null));
        field(tree).editor().selectAll();
        var parts = placed(tree, "text-value { font-size: 30px; line-height: 20px }");
        var value = parts.get("text-value");
        var paragraph = value.box().text().paragraph();
        var selection = parts.get("text-selection").layout();
        var caret = parts.get("text-caret").layout();
        assertEquals(30, paragraph.font().size());
        assertEquals(value.layout().left(), selection.left(), 1);
        assertEquals(paragraph.widthBetween(0, 4), selection.width(), 1);
        assertEquals(selection.right(), caret.left(), 1);
        assertEquals(paragraph.font().naturalLineHeight(), selection.height(), 1);
        assertEquals(selection.height(), caret.height(), 1);
        assertTrue(parts.get("text-input").layout().height() > selection.height());
    }

    @Test
    void aStyledValueKeepsItsAlignmentAndHeightThroughTheFirstEdit() {
        for (var alignment : List.of("center", "right")) {
            var css = "text-value { font-size: 30px; text-align: " + alignment + " }";
            var tree = mounted(new TextInput());
            var empty = placed(tree, css);
            var anchor = empty.get("text-value");
            assertTrue(anchor.box().text().paragraph().text().isEmpty());
            var start = empty.get("text-caret").layout().left();
            assertEquals(alignment.equals("center") ? 100 : 191, start, 1);

            type(tree, "MIME");
            var filled = placed(tree, css);
            assertEquals(
                    empty.get("text-input").layout().height(),
                    filled.get("text-input").layout().height());
            assertEquals(
                    empty.get("text-caret").layout().height(),
                    filled.get("text-caret").layout().height());
            var value = filled.get("text-value");
            var paragraph = value.box().text().paragraph();
            assertEquals(
                    anchor.layout().top()
                            + anchor.box().text().paragraph().font().ascent(),
                    value.layout().top() + paragraph.font().ascent(),
                    0.01);
            var width = paragraph.widthBetween(0, 4);
            var left = start - (alignment.equals("center") ? width / 2 : width);
            assertEquals(left, value.layout().left(), 1);
            assertEquals(left + width, filled.get("text-caret").layout().left(), 1);
            field(tree).editor().pointerAt(left + paragraph.caretX(0, 4, 2), false, 1);
            tree.flush();
            assertEquals(2, field(tree).edit().caret());
        }
    }

    @Test
    void aCentredPlaceholderAndItsCaretShareTheLeadingEdge() {
        var tree = mounted(new TextInput().placeholder("MIME"));
        var parts = placed(tree, "text-input::placeholder { font-size: 30px; text-align: center }");
        var value = parts.get("text-value").layout();
        assertEquals(100, value.left() + value.width() / 2, 1);
        assertEquals(value.left(), parts.get("text-caret").layout().left(), 1);
    }

    @Test
    void aLongCompositionScrollsItsCaretIntoView() {
        var tree = mounted(new TextInput());
        compose(tree, "MIME".repeat(20));
        var parts = placed(tree, "text-value { font-size: 30px }");
        var rule = parts.get("text-composition").layout();
        assertTrue(rule.left() < 0);
        assertEquals(191, rule.right(), 1);
        assertEquals(rule.right(), parts.get("text-caret").layout().left(), 1);
    }

    @Test
    @DisplayName("the highlight draws the converting clause, because there is no selection to draw")
    void highlightsTheClause() {
        var tree = mounted(new TextInput());

        compose(tree, "にほんご", 0, 2);

        assertTrue(field(tree).composing().hasClause());
        assertEquals(0, field(tree).composing().clauseStart());
        assertEquals(2, field(tree).composing().clauseEnd());
        assertTrue(highlight(tree).visible());
    }

    /// The bug this caught: `compose` compared the composition, the caret and the
    /// clause's *start*, and not how much of the composition the clause covered.
    /// An input method that takes in the next character with `Shift+Right` —
    /// which is how a Japanese IME grows the clause it is converting — moves
    /// neither the text nor the start, so the field answered that nothing had
    /// happened and went on highlighting the clause before last.
    ///
    /// Driven through the editor seam rather than through a `PreeditEvent`,
    /// because the event derives its caret from the clause's own end: the two
    /// move together there, and what the seam promises is four independent
    /// numbers ([TextEditor#compose]).
    @Test
    @DisplayName("growing the clause without moving its start moves the highlight")
    void resizesTheClause() {
        var tree = mounted(new TextInput());
        field(tree).editor().compose("にほんご", 0, 0, 2);
        render(tree);
        assertEquals(2, field(tree).composing().clauseEnd());

        var changed = field(tree).editor().compose("にほんご", 0, 0, 3);
        render(tree);

        assertTrue(changed, "an unchanged answer here is an unconsumed event, which leaves the key to the field");
        assertEquals(0, field(tree).composing().clauseStart(), "the clause still begins where it began");
        assertEquals(3, field(tree).composing().clauseEnd(), "and now covers the character the user just took in");
    }

    @Test
    @DisplayName("and shrinking it back is a change too")
    void shrinksTheClause() {
        var tree = mounted(new TextInput());
        field(tree).editor().compose("にほんご", 0, 0, 3);
        render(tree);

        var changed = field(tree).editor().compose("にほんご", 0, 0, 1);
        render(tree);

        assertTrue(changed);
        assertEquals(1, field(tree).composing().clauseEnd());
    }

    @Test
    @DisplayName("no clause reported is a composition underlined and not highlighted")
    void noClauseNoHighlight() {
        var tree = mounted(new TextInput());

        compose(tree, "にほんご");

        assertFalse(field(tree).composing().hasClause());
        assertFalse(highlight(tree).visible());
        assertTrue(underline(tree).visible());
    }

    @Test
    @DisplayName("a placeholder gives way to a composition, because a field being composed into is not empty")
    void compositionHidesThePlaceholder() {
        var tree = mounted(new TextInput().placeholder("Search"));
        assertTrue(field(tree).placeholder());

        compose(tree, "にほ");

        assertFalse(field(tree).placeholder());
        assertEquals("にほ", field(tree).display());
    }

    @Test
    @DisplayName("a password refuses to compose, so the candidate window cannot show it")
    void passwordRefuses() {
        var tree = mounted(new TextInput().password(true));
        type(tree, "hunter2");

        var event = new PreeditEvent("にほんご", -1, -1, null);
        field(tree).onPreedit(event);
        render(tree);

        assertFalse(event.isConsumed(), "an unconsumed event is how a field says it is not composing");
        assertFalse(field(tree).composing().isActive());
        assertEquals("•••••••", field(tree).display(), "still bullets, and not one character of the composition");
    }

    @Test
    @DisplayName("a read-only field refuses too, on the same terms as an edit")
    void readOnlyRefuses() {
        var tree = mounted(new TextInput().readOnly(true));

        var event = new PreeditEvent("にほ", -1, -1, null);
        field(tree).onPreedit(event);
        render(tree);

        assertFalse(event.isConsumed());
        assertFalse(field(tree).composing().isActive());
    }

    @Test
    @DisplayName("reports where the line is, so the platform can place a candidate window")
    void publishesTheCaretArea() {
        var tree = mounted(new TextInput());
        type(tree, "abc");

        var area = field(tree).caretArea().orElseThrow();

        assertTrue(area.width() > 0, "a zero-width area lets a candidate window sit over the text");
        assertTrue(area.height() > 0);
        assertTrue(field(tree).caretOffsetIn(area) > 0, "the caret is three characters in, not at the left edge");
    }

    @Test
    @DisplayName("an unfocused field has no caret to place one against")
    void noAreaWhenUnfocused() {
        var tree = mounted(new TextInput());
        field(tree).onFocusChanged(false, false);
        render(tree);

        assertTrue(field(tree).caretArea().isEmpty());
    }

    private Underline underline(ElementTree tree) {
        var parts = field(tree).children();
        return (Underline) parts.get(parts.size() - 1);
    }

    private dev.goldberry.widgets.form.parts.Highlight highlight(ElementTree tree) {
        return (dev.goldberry.widgets.form.parts.Highlight)
                field(tree).children().getFirst();
    }
}
