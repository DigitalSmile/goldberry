package dev.goldberry.widgets.menu;

import static dev.goldberry.widgets.TestAttributes.id;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.css.select.Selector;
import dev.goldberry.golden.GoldenImage;
import dev.goldberry.paint.BoxPainter;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.WidgetRenderer;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.controls.TestFont;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.menu.bar.MenuBarRow;
import dev.goldberry.widgets.menu.bar.MenuTitle;

/// What a menu bar looks like.
///
/// [MenuBarTest] pins the model — which headings are described, what opens, what
/// is registered. These are the images that say the *drawing* adds up, and there
/// are two things here no assertion reaches: a heading has to read as part of a
/// bar rather than as a row of small buttons, and the heading whose menu is
/// showing has to be distinguishable from the one merely under the pointer,
/// which is two very similar overlays next to each other.
///
/// `./gradlew :widgets:test -Dgoldberry.golden.update=true` rewrites them.
class MenuBarGoldenTest {

    @BeforeEach
    void setUp() {
        RendererRequirement.enforce();
    }

    private void paint(String name, Theme theme, int width, int height, Widget bar, PseudoState... states) {

        var scene = new Column(List.of(bar), id("scene"));
        var tree = new ElementTree(scene);
        for (var state : states) {
            state.applyTo(tree);
        }
        var renderer = new WidgetRenderer(
                List.of(Controls.baseStylesheet(), theme.load(), Stylesheet.parse(CascadeLayer.APPLICATION, """
                                #scene { padding: 12px; background: var(--gb-bg) }
                                """)),
                TestFont.get());

        GoldenImage.assertMatches(name, width, height, 1.0f, frame -> BoxPainter.paint(frame, renderer.render(tree)));
    }

    /// Which heading gets which pseudo-class, set by hand for `TabsGoldenTest`'s
    /// reason: an image is about what a state looks like, and the router's tests
    /// are about whether input reaches it.
    ///
    /// The bar is a composition node over a `menubar`, whose children are the
    /// headings — so a heading is two levels down from the scene.
    private record PseudoState(int heading, Selector.PseudoClass pseudoClass) {

        void applyTo(ElementTree tree) {
            tree.root()
                    .children()
                    .getFirst() // MenuBar, the composition node
                    .children()
                    .getFirst() // the menubar row it describes
                    .children()
                    .get(heading)
                    .setPseudoClass(pseudoClass, true);
        }
    }

    private static MenuBar bar() {
        return new MenuBar(
                new Item("File")
                        .submenu(
                                new Item("Open…", () -> {}).accelerator("Ctrl+O"),
                                new Separator(),
                                new Item("Quit", () -> {}).accelerator("Ctrl+Q")),
                new Item("Edit").submenu(new Item("Undo", () -> {}).accelerator("Ctrl+Z")),
                new Item("View").submenu(new Item("Zoom In", () -> {})),
                new Item("Help").submenu(new Item("About", () -> {})));
    }

    /// The image this widget exists to be checked by: four headings in a row on a
    /// surface, with the page behind them.
    @Test
    @DisplayName("a bar of four headings, on dark")
    void restingDark() {
        paint("menubar-dark", Theme.NORD_DARK, 360, 60, bar());
    }

    @Test
    @DisplayName("the same bar on the light theme")
    void restingLight() {
        paint("menubar-light", Theme.NORD_LIGHT, 360, 60, bar());
    }

    @Test
    @DisplayName("hover on a heading")
    void hover() {
        paint("menubar-hover", Theme.NORD_DARK, 360, 60, bar(), new PseudoState(1, Selector.PseudoClass.HOVER));
    }

    /// The focus ring, which is what says the bar is one tab stop that the arrows
    /// then move within.
    @Test
    @DisplayName("the keyboard is on a heading")
    void focusRing() {
        paint("menubar-focus", Theme.NORD_DARK, 360, 60, bar(), new PseudoState(2, Selector.PseudoClass.FOCUS_VISIBLE));
    }

    /// The same ring on the light theme, because the focus ring is the one mark in
    /// the system with **no second means of being seen**.
    ///
    /// A hover has a wash, a checked control has a fill, a disabled one has its
    /// opacity — each is a state whose colours other goldens already cover. A
    /// focus ring is only a ring, and `--gb-focus` resolves differently per
    /// theme, so a ring photographed on one theme is a ring unwatched on the
    /// other. That is not hypothetical: the ring sat below the contrast floor on
    /// every light surface, and fixing it moved **no golden at all** — which is
    /// the gap saying so out loud.
    ///
    /// `FocusGoldenPairTest` is the rule rather than this comment: every
    /// `*-focus.png` in the corpus must have a `-light` twin.
    @Test
    @DisplayName("and the same on the light theme, where the ring had no picture")
    void focusRingOnLight() {
        paint(
                "menubar-focus-light",
                Theme.NORD_LIGHT,
                360,
                60,
                bar(),
                new PseudoState(2, Selector.PseudoClass.FOCUS_VISIBLE));
    }

    /// The heading whose menu is showing.
    ///
    /// Built by hand rather than by opening a menu, because opening one needs a
    /// platform window and this test has none — and because what is being checked
    /// is that `.open` is *visibly different from* `:hover`, which is a question
    /// about two stylesheet rules rather than about a popup. [MenuBarTest] is
    /// what says the class arrives when a menu is actually down.
    @Test
    @DisplayName("the heading whose menu is showing is marked, and not as a hover")
    void open() {
        paint(
                "menubar-open",
                Theme.NORD_DARK,
                360,
                60,
                new MenuBarRow(
                        List.of(
                                new MenuTitle(
                                        "File",
                                        null,
                                        false,
                                        Attributes.NONE.id("t0").classes("open"),
                                        () -> {},
                                        () -> {}),
                                new MenuTitle("Edit", null, false, Attributes.NONE.id("t1"), () -> {}, () -> {}),
                                new MenuTitle("View", null, false, Attributes.NONE.id("t2"), () -> {}, () -> {}),
                                new MenuTitle("Help", null, false, Attributes.NONE.id("t3"), () -> {}, () -> {})),
                        Attributes.NONE));
    }

    /// A heading that cannot be opened, which is the one state a bar shares with
    /// every other control in the catalog.
    @Test
    @DisplayName("a disabled heading")
    void disabled() {
        paint(
                "menubar-disabled",
                Theme.NORD_DARK,
                360,
                60,
                new MenuBar(
                        new Item("File").submenu(new Item("Open…", () -> {})),
                        new Item("Edit").submenu(new Item("Undo", () -> {})).disabled(true),
                        new Item("Help").submenu(new Item("About", () -> {}))));
    }
}
