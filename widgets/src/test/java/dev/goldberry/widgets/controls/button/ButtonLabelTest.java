package dev.goldberry.widgets.controls.button;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.icon.Icon;
import dev.goldberry.layout.FlexDirection;
import dev.goldberry.layout.Justify;
import dev.goldberry.layout.Length;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.BoxPainter;
import dev.goldberry.paint.TestFrames;
import dev.goldberry.paint.tree.RenderTree;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.text.Paragraph;
import dev.goldberry.text.font.Fonts;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.WidgetRenderer;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Density;

class ButtonLabelTest {
    private static final String EXPORT = "Export selected application settings";

    @BeforeEach
    void requireRenderer() {
        RendererRequirement.enforce();
    }

    @ParameterizedTest
    @EnumSource(Theme.class)
    void enlargedActionKeepsEvenTheEllipsisInside(Theme theme) {
        try (var fonts = Fonts.bundled();
                var icon = Icon.bundled("plus", 16)) {
            var renderer = new WidgetRenderer(Controls.stylesheets(theme, Density.COMPACT), fonts).textScale(1.5);
            var button = renderer.render(new ElementTree(new Button(EXPORT).withIcon(icon)));
            var scene = Box.of()
                    .direction(FlexDirection.COLUMN)
                    .justifyContent(Justify.CENTER)
                    .children(button.size(Length.points(48), button.height()));
            for (int dpi : List.of(1, 2)) {
                var target = TestFrames.of(80 * dpi, 100 * dpi, dpi);
                try {
                    BoxPainter.paint(target.frame(), scene);
                } finally {
                    target.end();
                }
                assertTrue(target.alphaAt(24 * dpi, 50 * dpi) > 0);
                for (var y = 0; y < 100 * dpi; y++) {
                    for (var x = 0; x < 80 * dpi; x++) {
                        if (x >= 48 * dpi || y < 33 * dpi || y >= 67 * dpi) {
                            assertEquals(0, target.alphaAt(x, y));
                        }
                    }
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Density.class)
    void iconOnlyButtonsStaySquareWhenTextGrows(Density density) {
        try (var fonts = Fonts.bundled();
                var icon = Icon.bundled("plus", 16);
                var tree = RenderTree.create()) {
            var renderer = new WidgetRenderer(Controls.stylesheets(Theme.NORD_DARK, density), fonts).textScale(1.5);
            var button = new Button("", icon, null, false, null);
            var size =
                    tree.measure(renderer.render(new ElementTree(button)), new DisplayScale(1), Float.NaN, Float.NaN);
            assertEquals(density == Density.REGULAR ? 32 : 28, size.height());
            assertEquals(size.height(), size.width());
        }
    }

    @ParameterizedTest
    @EnumSource(Theme.class)
    void labelFitsAtItsFinalWidth(Theme theme) {
        try (var fonts = Fonts.bundled();
                var icon = Icon.bundled("plus", 16);
                var tree = RenderTree.create()) {
            for (var density : Density.values()) {
                var renderer = new WidgetRenderer(Controls.stylesheets(theme, density), fonts);
                for (var scale : List.of(1f, 1.25f, 1.5f)) {
                    renderer.textScale(scale);
                    for (var dpi : List.of(1f, 1.25f, 2f)) {
                        var display = new DisplayScale(dpi);
                        checkLabel(renderer, tree, display, new Button(EXPORT), 160, false);
                        checkLabel(renderer, tree, display, new Button("Apply settings"), 140, false);
                        checkLabel(
                                renderer, tree, display, new Button("Сохранить настройки").withIcon(icon), 140, false);
                        checkLabel(renderer, tree, display, new Button("Export\nsettings"), 160, false);
                        checkLabel(renderer, tree, display, new Button(EXPORT).styled("multiline"), 160, true);
                        checkLabel(
                                renderer,
                                tree,
                                display,
                                new Button(EXPORT).withIcon(icon).styled("multiline"),
                                160,
                                true);
                        checkLabel(
                                renderer,
                                tree,
                                display,
                                new Button("Save").withIcon(icon).styled("multiline"),
                                240,
                                true);
                    }
                }
            }
        }
    }

    private static void checkLabel(
            WidgetRenderer renderer,
            RenderTree tree,
            DisplayScale display,
            Button button,
            int width,
            boolean multiline) {
        var root = renderer.render(new ElementTree(button));
        var size = tree.measure(root, display, width, Float.NaN);
        var placed = new ArrayList<BoxPainter.Placed>();
        tree.forEachPlacedBox(placed::add);
        var label = placed.getLast();
        var bounds = label.layout();
        var text = label.box().text();
        var flow = text.flow();
        var paragraph = text.paragraph();
        var layout = paragraph.layout(flow.wraps() ? bounds.width() : Paragraph.UNCONSTRAINED, flow);
        var height = paragraph.keptHeight(layout, flow);
        assertEquals(button.label(), button.accessibleName());
        assertEquals(button.label(), paragraph.text());
        assertEquals(multiline, flow.wraps());
        if (multiline) {
            if (button.label().equals(EXPORT)) {
                assertTrue(layout.lineCount() > 1);
            } else {
                var icon = placed.get(1).layout();
                var start =
                        bounds.left() + paragraph.indentOf(layout.lines().getFirst(), flow.textAlign(), bounds.width());
                assertEquals(6, start - icon.right(), 1);
                assertEquals(icon.left(), width - start - layout.width(), 1);
            }
            assertTrue(layout.width() <= bounds.width());
        } else {
            assertTrue(flow.ellipsises());
            assertEquals(1, flow.maxLines());
        }
        if (button.icon() != null) {
            assertEquals(16, placed.get(1).layout().width(), 1);
        }
        assertTrue(bounds.left() >= 0 && bounds.right() <= size.width());
        assertTrue(bounds.top() >= 0 && bounds.top() + height <= size.height() + 1);
        assertTrue(height <= bounds.height() + 0.01, () -> bounds + " for " + layout);
        assertEquals(List.of(), tree.overruns());
    }

    @Test
    void explicitWrappingWithoutRoomForItReportsTheCentredLabel() {
        var sheets = new ArrayList<>(Controls.stylesheets(Theme.NORD_DARK));
        sheets.add(Stylesheet.parse(
                CascadeLayer.APPLICATION,
                "button { white-space: normal; line-clamp: none; overflow: visible; height: 32px }"));
        try (var fonts = Fonts.bundled();
                var tree = RenderTree.create()) {
            var box = new WidgetRenderer(sheets, fonts).render(new ElementTree(new Button(EXPORT)));
            tree.measure(box, new DisplayScale(1), 160, Float.NaN);
            assertTrue(box.children().getFirst().text().flow().wraps());
            assertTrue(tree.overruns().getFirst().overrunY() > 2);
        }
    }
}
