package dev.goldberry.widgets.form;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.layout.Length;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.WidgetRenderer;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.controls.TestFont;
import dev.goldberry.widgets.form.parts.Caret;
import dev.goldberry.widgets.form.textarea.TextArea;
import dev.goldberry.widgets.form.textinput.TextInput;

/// `--gb-caret-width` — the same number for both controls that draw a caret.
///
/// A caret's box is set by the field **after** the cascade, so a
/// `caret { width: 3px }` would be overwritten rather than honoured. Read as a
/// custom property it resizes the caret, which is what an author writing one
/// meant — and a thicker caret is a real low-vision aid rather than a
/// preference, the kind of switch the accessibility baseline lists.
class CaretWidthTest {

    @BeforeEach
    void setUp() {
        RendererRequirement.enforce();
    }

    private static List<Length> caretWidths(Widget widget, String css) {
        var sheets = new ArrayList<>(List.of(Controls.baseStylesheet(), Theme.NORD_DARK.load()));
        if (!css.isEmpty()) {
            sheets.add(Stylesheet.parse(CascadeLayer.APPLICATION, css));
        }
        var tree = new ElementTree(widget);
        tree.flush();
        var root = new WidgetRenderer(sheets, TestFont.get()).render(tree);
        var out = new ArrayList<Length>();
        collectCaretWidths(root, out);
        return out;
    }

    private static void collectCaretWidths(Box box, List<Length> out) {
        if (box.owner() instanceof Element element && element.widget() instanceof Caret) {
            out.add(box.width());
        }
        box.children().forEach(child -> collectCaretWidths(child, out));
    }

    private static Stream<Arguments> fields() {
        return Stream.of(
                Arguments.of("text-input", new TextInput("hi", value -> {})),
                Arguments.of("text-area", new TextArea("hi", value -> {})));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fields")
    @DisplayName("renders a one-point caret by default")
    void defaultWidth(String type, Widget field) {
        assertEquals(List.of(Length.points(1)), caretWidths(field, ""));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fields")
    @DisplayName("renders the caret width specified by the application stylesheet")
    void overriddenWidth(String type, Widget field) {
        assertEquals(List.of(Length.points(3)), caretWidths(field, type + " { --gb-caret-width: 3px }"));
    }
}
