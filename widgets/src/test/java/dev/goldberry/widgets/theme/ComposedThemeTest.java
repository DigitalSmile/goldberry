package dev.goldberry.widgets.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.css.cascade.StyleResolver;
import dev.goldberry.css.contrast.Contrast;
import dev.goldberry.css.select.Selector.PseudoClass;
import dev.goldberry.css.value.CssLength;
import dev.goldberry.golden.GoldenImage;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.render.Cursor;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Widgets;
import dev.goldberry.widgets.controls.badge.Badge;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.controls.chip.Chip;
import dev.goldberry.widgets.controls.option.Option;
import dev.goldberry.widgets.controls.segmented.Segmented;
import dev.goldberry.widgets.controls.toggle.Toggle;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.core.Row;
import dev.goldberry.widgets.form.textinput.TextInput;
import dev.goldberry.widgets.form.timepicker.columns.TimeCell;
import dev.goldberry.widgets.nav.steps.StepState;
import dev.goldberry.widgets.nav.steps.parts.StepMarker;
import dev.goldberry.widgets.panel.Panel;
import dev.goldberry.widgets.panel.calendar.grid.CalendarDay;
import dev.goldberry.widgets.panel.card.Card;
import dev.goldberry.widgets.panel.tabs.Tab;
import dev.goldberry.widgets.panel.tabs.Tabs;
import dev.goldberry.widgets.panel.tree.Checkable;
import dev.goldberry.widgets.panel.tree.Tree;
import dev.goldberry.widgets.panel.tree.TreeNode;

/// The resolved consumer, including the parent state that can override a shared part.
class ComposedThemeTest {
    private static ComputedStyle style(StyleResolver resolver, Element element) {
        return ComputedStyle.of(resolver.resolve(element), CssLength.Context.DEFAULT);
    }

    private static Stream<Element> elements(Element root) {
        return Stream.concat(Stream.of(root), root.children().stream().flatMap(ComposedThemeTest::elements));
    }

    private static List<Element> parts(Element root, String type) {
        return elements(root).filter(e -> type.equals(e.type())).toList();
    }

    private static void contrast(int ink, int fill, double floor) {
        assertTrue(
                Contrast.isOpaque(ink) && Contrast.isOpaque(fill) && Contrast.meets(ink, fill, floor),
                () -> "%08x on %08x is %.2f, expected %.1f".formatted(ink, fill, Contrast.ratio(ink, fill), floor));
    }

    @ParameterizedTest
    @EnumSource(Theme.class)
    void selectedAndSemanticPairs(Theme theme) {
        var resolver = new StyleResolver(Controls.stylesheets(theme));
        for (var widget : List.of(
                new TimeCell("09", 9, true, true, value -> {}),
                new CalendarDay(
                        LocalDate.of(2026, 6, 9),
                        "9",
                        true,
                        false,
                        true,
                        false,
                        false,
                        false,
                        true,
                        false,
                        null,
                        date -> {}),
                new StepMarker(1, StepState.CURRENT),
                new StepMarker(2, StepState.DONE),
                new StepMarker(3, StepState.ERROR))) {
            var element = new ElementTree(widget).root();
            element.setPseudoClass(PseudoClass.CHECKED, widget instanceof CalendarDay);
            for (boolean hover : List.of(false, true)) {
                element.setPseudoClass(PseudoClass.HOVER, hover);
                var result = style(resolver, element);
                contrast(result.color(), result.background(), 4.5);
                if (!(widget instanceof StepMarker)) {
                    assertTrue(result.decoration().hasOutline());
                    contrast(result.decoration().outlineColor(), result.background(), 3);
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Theme.class)
    void everyChipVariantKeepsSelectionAndStatus(Theme theme) {
        var resolver = new StyleResolver(Controls.stylesheets(theme));
        var surface = style(resolver, new ElementTree(new Card()).root()).background();
        for (String status : List.of("", "danger", "success", "info", "warning")) {
            for (boolean outlined : List.of(false, true)) {
                var classes = Stream.of(status, outlined ? "outlined" : "")
                        .filter(s -> !s.isEmpty())
                        .toArray(String[]::new);
                var chip = new Chip("Ready", true, () -> {}).withDot(true).styled(classes);
                var node = new ElementTree(chip).root();
                var plain = style(resolver, node);
                node.setPseudoClass(PseudoClass.CHECKED, true);
                var selected = style(resolver, node);
                assertNotEquals(
                        plain.decoration().border(), selected.decoration().border());
                if (!status.isEmpty()) {
                    var badge = new ElementTree(new Badge("7").styled(status)).root();
                    assertEquals(style(resolver, badge).background(), selected.background());
                }
                int previous = 0;
                for (var state : List.of(PseudoClass.CHECKED, PseudoClass.HOVER, PseudoClass.ACTIVE)) {
                    node.setPseudoClass(state, true);
                    var result = style(resolver, node);
                    assertNotEquals(previous, result.background());
                    previous = result.background();
                    contrast(result.color(), result.background(), 4.5);
                    contrast(result.decoration().border().top().argb(), result.background(), 3);
                    contrast(style(resolver, node.children().getFirst()).background(), result.background(), 3);
                }
                if (outlined) {
                    node.setPseudoClass(PseudoClass.CHECKED, false);
                    node.setPseudoClass(PseudoClass.HOVER, false);
                    node.setPseudoClass(PseudoClass.ACTIVE, false);
                    contrast(style(resolver, node.children().getFirst()).background(), surface, 3);
                }
                node.setPseudoClass(PseudoClass.DISABLED, true);
                assertEquals(0.45, style(resolver, node).opacity());
                assertEquals(Cursor.NOT_ALLOWED, style(resolver, node).cursor());
            }
        }
    }

    private static Row controls() {
        return new Row(
                new Button("Apply"),
                new Button("Ghost").styled("ghost"),
                new Badge("9"),
                new Toggle("Sync", false),
                new Toggle("Live", true),
                new Segmented("day", new Option("day", "Day"), new Option("week", "Week")),
                new TextInput("Åland", s -> {}),
                new Chip("Ready", true, () -> {}).styled("success"));
    }

    @ParameterizedTest
    @EnumSource(Theme.class)
    void sameControlsOnEachSurface(Theme theme) {
        RendererRequirement.enforce();
        var sheets = new ArrayList<>(Controls.stylesheets(theme));
        sheets.add(Stylesheet.parse(CascadeLayer.APPLICATION, """
                #surfaces { background: var(--gb-bg); gap: 8px; padding: 12px }
                #surfaces panel { padding: 12px }
                #surfaces row { align-items: center; gap: 12px }
                #surfaces text-input { width: 108px }
                """));
        var scene = new Column(controls(), new Panel(controls()), new Card(controls())).id("surfaces");
        GoldenImage.assertMatches(
                "control-surfaces-" + theme.name().substring(5).toLowerCase(Locale.ROOT),
                820,
                200,
                1,
                (size, scale) ->
                        Offscreen.of(size).scale(scale).stylesheets(sheets).render(scene));
        var resolver = new StyleResolver(sheets);
        try (var session = Offscreen.of(820, 200).stylesheets(sheets).session(scene)) {
            var root = session.byId("surfaces").orElseThrow();
            for (var parent : List.of(
                    root, parts(root, "panel").getFirst(), parts(root, "card").getFirst())) {
                var fill = style(resolver, parent).background();
                for (var type : List.of("button", "badge", "toggle-track", "segmented")) {
                    var part = parts(parent, type).getFirst();
                    assertNotEquals(fill, style(resolver, part).background(), type);
                }
                var field = parts(parent, "text-input").getFirst();
                contrast(style(resolver, field).decoration().border().top().argb(), fill, 3);
                var on = parts(parent, "toggle").get(1);
                var track = parts(on, "toggle-track").getFirst();
                var thumb = parts(track, "toggle-thumb").getFirst();
                session.hover(on).advance(Duration.ofMillis(250));
                assertTrue(on.hasState(PseudoClass.HOVER));
                contrast(
                        style(resolver, thumb).background(),
                        style(resolver, track).background(),
                        3);
                var chip = parts(parent, "chip").getFirst();
                session.hover(chip).advance(Duration.ofMillis(250));
                assertTrue(chip.hasState(PseudoClass.CHECKED));
                contrast(style(resolver, chip).color(), style(resolver, chip).background(), 4.5);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Theme.class)
    void pressedSegmentsAndSelectedTabKeepReadableInk(Theme theme) {
        RendererRequirement.enforce();
        var sheets = Controls.stylesheets(theme);
        var resolver = new StyleResolver(sheets);
        var scene = new Card(
                        new Tabs("a", new Tab("a", "First"), new Tab("b", "Second")),
                        new Segmented("day", new Option("day", "Day"), new Option("week", "Week")))
                .id("scene");
        try (var session = Offscreen.of(340, 180).stylesheets(sheets).session(scene)) {
            var root = session.byId("scene").orElseThrow();
            var tab = parts(root, "tab").getFirst();
            assertTrue(tab.hasState(PseudoClass.CHECKED));
            var options = parts(root, "option");
            assertEquals(2, options.size());
            for (var target : List.of(tab, options.getFirst(), options.getLast())) {
                var area = session.regions().stream()
                        .filter(region -> region.owner() == target)
                        .findFirst()
                        .orElseThrow()
                        .painted();
                var x = area.left() + area.width() / 2;
                var y = area.top() + area.height() / 2;
                session.hover(target);
                session.router().pointerPressed(x, y, PointerEvent.Button.PRIMARY, 1);
                var frame = session.advance(Duration.ofMillis(250)).frame();
                assertTrue(target.hasState(PseudoClass.ACTIVE));
                contrast(style(resolver, target).color(), frame.argb((int) area.left() + 5, (int) y), 4.5);
                session.router().pointerReleased(x, y, PointerEvent.Button.PRIMARY, 1);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Theme.class)
    void editingCueFollowsPointerAndKeyboard(Theme theme) {
        RendererRequirement.enforce();
        var sheets = Controls.stylesheets(theme);
        var resolver = new StyleResolver(sheets);
        var scene = Widgets.inflater().inflate(KdlParser.parse("""
                column id="edit" {
                    field label="Name" { text-input id="name" }
                    text-input id="locked" read-only=#true "Read only"
                    text-area read-only=#true
                    rich-input disabled=#true
                }
                """).getFirst());
        try (var session = Offscreen.of(420, 360).stylesheets(sheets).session(scene)) {
            var root = session.byId("edit").orElseThrow();
            var editor = session.byId("name").orElseThrow();
            var before = style(resolver, editor).decoration();
            session.click("name").hover("locked").advance(Duration.ofMillis(600));
            assertTrue(editor.hasState(PseudoClass.FOCUS));
            assertFalse(editor.hasState(PseudoClass.FOCUS_VISIBLE));
            var editing = style(resolver, editor).decoration();
            assertNotEquals(before.border(), editing.border());
            var field = parts(root, "field").getFirst();
            field.setPseudoClass(PseudoClass.INVALID, true);
            var error = style(resolver, editor).decoration();
            assertNotEquals(editing.border(), error.border());
            assertTrue(error.hasOutline());
            assertTrue(session.router().focusById("name", true));
            assertTrue(editor.hasState(PseudoClass.FOCUS_VISIBLE));
            assertTrue(style(resolver, editor).decoration().hasOutline());
            assertEquals(
                    0, style(resolver, session.byId("locked").orElseThrow()).background());
            assertEquals(0, style(resolver, parts(root, "text-area").getFirst()).background());
            assertEquals(
                    0.45, style(resolver, parts(root, "rich-input").getFirst()).opacity());
        }
    }

    @ParameterizedTest
    @EnumSource(Theme.class)
    void rowHoverPreservesCheckedAndMixedMarks(Theme theme) {
        RendererRequirement.enforce();
        var sheets = Controls.stylesheets(theme);
        var resolver = new StyleResolver(sheets);
        var nodes = List.of(
                TreeNode.leaf("one", "One"),
                TreeNode.of("both", "Group", TreeNode.leaf("two", "Two"), TreeNode.leaf("three", "Three")));
        var tree =
                new Tree(nodes, null, value -> {}).checkable(Checkable.CASCADE).checked(Set.of("one", "two"), v -> {});
        try (var session = Offscreen.of(300, 180).stylesheets(sheets).session(new Column(tree).id("scene"))) {
            var rows = parts(session.byId("scene").orElseThrow(), "tree-row");
            assertEquals(2, rows.size());
            for (var row : rows) {
                session.hover(row).advance(Duration.ofMillis(250));
                assertTrue(row.hasState(PseudoClass.HOVER));
                var indicator = parts(row, "check-indicator").getFirst();
                assertTrue(
                        indicator.hasState(row == rows.getFirst() ? PseudoClass.CHECKED : PseudoClass.INDETERMINATE));
                var result = style(resolver, indicator);
                contrast(result.color(), result.background(), 3);
            }
        }
    }
}
