package dev.goldberry.widgets.form.textarea;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.css.Theme;
import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.input.event.TextEvent;
import dev.goldberry.input.hit.Extent;
import dev.goldberry.input.key.Key;
import dev.goldberry.input.key.Mod;
import dev.goldberry.input.key.Modifiers;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.WidgetRenderer;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.TestHost;
import dev.goldberry.widgets.controls.TestFont;
import dev.goldberry.widgets.core.scroll.ScrollBar;

/// Past `max-rows`, a `text-area` draws a scrollbar over its own offset.
///
/// The bar exists only while the text is taller than what the area shows, its
/// thumb is sized to the proportion in view, and it moves with the text whether
/// the wheel, a drag on the thumb or the caret did the scrolling. The caret case
/// takes one rebuild to catch up, because the bar is built before the render
/// that moves the text.
///
/// Read more: [`text-area`](https://goldberry.dev/docs/components/forms.html#text-area).
class TextAreaScrollbarTest {

    private final TestHost host = new TestHost();

    private static String lines(int count) {
        var text = new StringBuilder();
        for (var line = 1; line <= count; line++) {
            text.append("line ").append(line);
            if (line < count) {
                text.append('\n');
            }
        }
        return text.toString();
    }

    private ElementTree mounted(TextArea area) {
        var tree = new ElementTree(area, host);
        render(tree);
        box(tree).measured(new Extent(240, 400), new Extent(240, 400));
        render(tree);
        render(tree);
        return tree;
    }

    private void render(ElementTree tree) {
        tree.flush();
        new WidgetRenderer(List.of(Controls.baseStylesheet(), Theme.NORD_DARK.load()), TestFont.get()).render(tree);
    }

    private static TextAreaBox box(ElementTree tree) {
        return (TextAreaBox) tree.root().children().getFirst().widget();
    }

    private static TextAreaState state(ElementTree tree) {
        return (TextAreaState) tree.root().state().orElseThrow();
    }

    private static ScrollBar bar(ElementTree tree) {
        for (var child : tree.root().children().getFirst().children()) {
            if (child.widget() instanceof ScrollBar found) {
                return found;
            }
        }
        return null;
    }

    private static Element barElement(ElementTree tree) {
        return tree.root().children().getFirst().children().getLast();
    }

    @Test
    @DisplayName("a text that fits has no scrollbar")
    void fits() {
        var tree = mounted(new TextArea(lines(2), null).rows(3, 5));

        assertNull(bar(tree));
    }

    @Test
    @DisplayName("past the maximum rows there is one, sized to the proportion on screen")
    void overflows() {
        var tree = mounted(new TextArea(lines(40), null).rows(3, 4));
        var bar = bar(tree);

        assertNotNull(bar);
        assertTrue(bar.vertical());
        assertEquals(10.0, bar.content() / bar.viewport(), 0.001, "forty lines, four on screen");
        assertEquals(0, bar.offset(), 0.001);
        assertEquals("scrollbar", barElement(tree).type());
    }

    @Test
    @DisplayName("the wheel moves the thumb with the text")
    void wheelMovesTheThumb() {
        var tree = mounted(new TextArea(lines(40), null).rows(3, 4));

        var event = PointerEvent.wheel(10, 10, 0, 1, null);
        event.localTo(new PointerEvent.Local(10, 10, 240, 100));
        box(tree).onPointer(event);
        render(tree);

        assertTrue(state(tree).scrolledBy() > 0);
        assertEquals(state(tree).scrolledBy(), bar(tree).offset(), 0.001);
    }

    @Test
    @DisplayName("a focused area keeps the wheel position until the caret moves")
    void wheelPausesCaretTracking() {
        var tree = mounted(new TextArea(lines(40), null).rows(3, 4));
        box(tree).onFocusChanged(true, true);
        render(tree);
        var bottom = state(tree).scrolledBy();
        var before = box(tree).edit();

        var event = PointerEvent.wheel(10, 10, 0, -1, null);
        event.localTo(new PointerEvent.Local(10, 10, 240, 100));
        box(tree).onPointer(event);
        var scrolled = state(tree).scrolledBy();
        assertTrue(scrolled < bottom);
        render(tree);
        assertEquals(before, box(tree).edit());
        assertEquals(scrolled, state(tree).scrolledBy(), 0.001);
        assertEquals(scrolled, bar(tree).offset(), 0.001);

        box(tree).onKey(new KeyEvent(KeyEvent.Kind.PRESSED, Key.LEFT, Modifiers.NONE, false, null));
        render(tree);
        assertEquals(bottom, state(tree).scrolledBy(), 0.001);
    }

    @Test
    @DisplayName("typing and undo bring the caret back after scrolling with the thumb")
    void thumbPausesCaretTracking() {
        var tree = mounted(new TextArea(lines(40), null).rows(3, 4));
        box(tree).onFocusChanged(true, true);
        render(tree);
        var bottom = state(tree).scrolledBy();

        bar(tree).onScroll().accept(0);
        render(tree);
        assertEquals(0, state(tree).scrolledBy(), 0.001);
        box(tree).onText(new TextEvent("!", null));
        render(tree);
        assertEquals(bottom, state(tree).scrolledBy(), 0.001);

        bar(tree).onScroll().accept(0);
        render(tree);
        assertTrue(state(tree).undo());
        render(tree);
        assertEquals(bottom, state(tree).scrolledBy(), 0.001);
    }

    @Test
    @DisplayName("dragging the thumb scrolls the text, clamped to what there is")
    void dragScrollsTheText() {
        var tree = mounted(new TextArea(lines(40), null).rows(3, 4));
        var bar = bar(tree);

        bar.onScroll().accept(bar.content() / 2);
        render(tree);
        assertEquals(bar.content() / 2, state(tree).scrolledBy(), 0.001);

        bar(tree).onScroll().accept(1e9);
        render(tree);
        assertEquals(bar.content() - bar.viewport(), state(tree).scrolledBy(), 0.001);
        assertEquals(state(tree).scrolledBy(), bar(tree).offset(), 0.001);
    }

    @Test
    @DisplayName("a caret that scrolls the text moves the thumb too, a rebuild later")
    void caretChaseMovesTheThumb() {
        var tree = mounted(new TextArea(lines(40), null).rows(3, 4));
        box(tree).onFocusChanged(true, true);
        render(tree);

        box(tree).onKey(new KeyEvent(KeyEvent.Kind.PRESSED, Key.END, Modifiers.of(Mod.CTRL), false, null));
        render(tree);
        render(tree);

        assertTrue(state(tree).scrolledBy() > 0, "the caret at the end scrolled the text");
        assertEquals(state(tree).scrolledBy(), bar(tree).offset(), 0.001, "and the thumb followed it");
    }
}
