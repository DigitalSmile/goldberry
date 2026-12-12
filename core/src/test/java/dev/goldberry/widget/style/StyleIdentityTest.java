package dev.goldberry.widget.style;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.assets.BundledFont;
import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.css.select.Selector;
import dev.goldberry.paint.Box;
import dev.goldberry.text.font.Font;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.WidgetRenderer;

/// The style a node hands its children keeps its identity while it keeps its
/// value.
///
/// This is not a micro-optimisation with a test bolted on: the cache below it is
/// keyed on that identity, so without this **the cache does not work at all** for
/// any subtree under a widget that writes an inline value. In the showcase that
/// is every widget on the screen, because every screen is inside a `scroll` and
/// `ScrollContent.restyle` returns `resolved.flexShrink(0)` unconditionally — 56
/// of 72 elements re-resolving on a frame where nothing had changed, and 10ms of
/// cascade to arrive at last frame's answer.
///
/// The assertion is the mechanism itself rather than a timing: a child is handed
/// the **same instance** on the second frame, which is the fact the cache checks.
class StyleIdentityTest {

    /// A widget that writes an inline value, as `ScrollContent` and `Tab` do.
    ///
    /// `flexShrink(0)` allocates a new `ComputedStyle` every time it is called,
    /// which is the whole of what poisoned the cache.
    private record Poisoner(List<Widget> children) implements Widget.Leaf, Styled, Paints {

        @Override
        public String cssType() {
            return "poisoner";
        }

        @Override
        public Set<String> classes() {
            return Set.of();
        }

        @Override
        public ComputedStyle restyle(ComputedStyle resolved) {
            return resolved.flexShrink(0);
        }

        @Override
        public List<Widget> children() {
            return children;
        }

        @Override
        public Box render(ComputedStyle style, List<Box> children, Context context) {
            return Box.of().style(style).children(children.toArray(Box[]::new));
        }
    }

    /// A widget that moves a **transform** every frame, as a `scroll` does
    /// mid-gesture — and records the style it was actually handed to paint.
    ///
    /// The transform is the property that made the narrowing worth doing: nothing
    /// inherits it, and comparing whole records meant every node inside a
    /// scrolling viewport re-resolved for a change no child could see.
    private record Scroller(List<Widget> children, List<ComputedStyle> painted, double[] offset)
            implements Widget.Leaf, Styled, Paints {

        @Override
        public String cssType() {
            return "poisoner";
        }

        @Override
        public Set<String> classes() {
            return Set.of();
        }

        @Override
        public ComputedStyle restyle(ComputedStyle resolved) {
            offset[0] -= 7;
            return resolved.transform(
                    dev.goldberry.css.value.Transform.of(new dev.goldberry.css.value.Transform.Function.Translate(
                            dev.goldberry.css.value.Transform.Length.ZERO,
                            dev.goldberry.css.value.Transform.Length.px(offset[0]))));
        }

        @Override
        public List<Widget> children() {
            return children;
        }

        @Override
        public Box render(ComputedStyle style, List<Box> children, Context context) {
            painted.add(style);
            return Box.of().style(style).children(children.toArray(Box[]::new));
        }
    }

    /// A widget that changes an **inherited** property every frame.
    private record Recolourer(List<Widget> children, int[] shade) implements Widget.Leaf, Styled, Paints {

        @Override
        public String cssType() {
            return "poisoner";
        }

        @Override
        public Set<String> classes() {
            return Set.of();
        }

        @Override
        public ComputedStyle restyle(ComputedStyle resolved) {
            shade[0] += 1;
            return resolved.color(0xFF000000 | shade[0]);
        }

        @Override
        public List<Widget> children() {
            return children;
        }

        @Override
        public Box render(ComputedStyle style, List<Box> children, Context context) {
            return Box.of().style(style).children(children.toArray(Box[]::new));
        }
    }

    /// A leaf that records the exact style instance it was handed.
    private record Recorder(List<ComputedStyle> seen) implements Widget.Leaf, Styled, Paints {

        @Override
        public String cssType() {
            return "recorder";
        }

        @Override
        public Set<String> classes() {
            return Set.of();
        }

        @Override
        public Box render(ComputedStyle style, List<Box> children, Context context) {
            seen.add(style);
            return Box.of().style(style);
        }
    }

    private Font font;

    @BeforeEach
    void setUp() {
        RendererRequirement.enforce();
        font = Font.bundled(BundledFont.UI, 13);
    }

    @AfterEach
    void tearDown() {
        if (font != null) {
            font.close();
        }
    }

    private static WidgetRenderer renderer(Font font) {
        return new WidgetRenderer(List.of(Stylesheet.parse(CascadeLayer.APPLICATION, """
                poisoner { color: #d8dee9; padding: 4px }
                recorder { width: 10px; height: 10px }
                """)), font);
    }

    @Test
    @DisplayName("a child is handed the same style instance while nothing has changed")
    void identityIsStable() {
        var seen = new ArrayList<ComputedStyle>();
        var tree = new ElementTree(new Poisoner(List.of(new Recorder(seen))));
        var renderer = renderer(font);

        renderer.render(tree);
        renderer.render(tree);

        assertSame(
                seen.get(0),
                seen.get(1),
                "the parent re-ran `restyle` and produced an equal style;"
                        + " handing down a new instance is what disabled the cache");
    }

    /// `transform: inherit` reads a property nothing inherits, so the
    /// hand-down cannot stop at the inherited half for a sheet that writes it:
    /// a child keyed on last frame's instance would keep last frame's
    /// transform while its parent moved.
    @Test
    @DisplayName("a child that inherits a property that does not inherit sees it move")
    void explicitInheritanceSeesTheWholeParent() {
        var painted = new ArrayList<ComputedStyle>();
        var seen = new ArrayList<ComputedStyle>();
        var tree = new ElementTree(new Scroller(List.of(new Recorder(seen)), painted, new double[1]));
        var renderer = new WidgetRenderer(
                List.of(Stylesheet.parse(
                        CascadeLayer.APPLICATION, "poisoner { color: #d8dee9 }\nrecorder { transform: inherit }\n")),
                font);

        renderer.render(tree);
        renderer.render(tree);

        assertNotEquals(painted.get(0).transform(), painted.get(1).transform(), "the parent moved");
        assertEquals(
                painted.get(1).transform().functions(), seen.get(1).transform().functions());
    }

    /// **A state invalidates what a rule can reach, and no more.**
    ///
    /// The hover and active chains run from the deepest node to the root, so a
    /// click on empty space marks every ancestor. Each of those used to throw its
    /// whole subtree's styles away on the chance that some rule read the state
    /// through a descendant combinator — which, for a node near the root, is the
    /// whole screen: 74 of 78 elements re-resolving per click, 12 ms of cascade.
    ///
    /// Nothing in any sheet here says `poisoner:hover recorder`, so the child
    /// keeps its style — asserted by identity, which is what the cache is keyed
    /// on.
    @Test
    @DisplayName("a state no rule reads through leaves the subtree's styles alone")
    void unreachableStateDoesNotInvalidate() {
        var seen = new ArrayList<ComputedStyle>();
        var tree = new ElementTree(new Poisoner(List.of(new Recorder(seen))));
        var renderer = renderer(font);

        renderer.render(tree);
        tree.root().setPseudoClass(Selector.PseudoClass.HOVER, true);
        renderer.render(tree);

        assertSame(
                seen.get(0), seen.get(1), "no rule reaches through :hover on a `poisoner`, so nothing under it moved");
    }

    /// The other half, and the half that makes the narrowing safe: a rule that
    /// **does** read the state through a descendant combinator gets its subtree
    /// re-resolved. `checkbox:hover check-indicator` is the real one; this is the
    /// same shape.
    @Test
    @DisplayName("a state a descendant rule reads through invalidates the subtree")
    void reachableStateInvalidates() {
        var seen = new ArrayList<ComputedStyle>();
        var tree = new ElementTree(new Poisoner(List.of(new Recorder(seen))));
        var renderer = new WidgetRenderer(
                List.of(Stylesheet.parse(
                        CascadeLayer.APPLICATION,
                        "poisoner { color: #d8dee9; padding: 4px }\n"
                                + "recorder { width: 10px; height: 10px }\n"
                                + "poisoner:hover recorder { background: #bf616a }\n")),
                font);

        renderer.render(tree);
        tree.root().setPseudoClass(Selector.PseudoClass.HOVER, true);
        renderer.render(tree);

        assertNotSame(seen.get(0), seen.get(1), "the rule applies, so the child re-resolved");
        assertEquals(0xFFBF616A, seen.get(1).background(), "and it took the rule's background");
    }

    /// A node **no selector can name** — a composition node, or a bare painter
    /// with no type, id or classes — cannot be read through either, and the hover
    /// chain is full of them. Treating those as "unknown, be conservative" is
    /// what made the narrowing worthless on the first attempt.
    @Test
    @DisplayName("a typeless node's state reaches nothing, because nothing can name it")
    void typelessNodeReachesNothing() {
        var resolver = new dev.goldberry.css.cascade.StyleResolver(List.of(
                Stylesheet.parse(CascadeLayer.APPLICATION, "checkbox:hover check-indicator { background: #bf616a }")));

        assertTrue(resolver.reachesDescendants(Selector.PseudoClass.HOVER, "checkbox"));
        assertFalse(resolver.reachesDescendants(Selector.PseudoClass.HOVER, null));
        assertFalse(resolver.reachesDescendants(Selector.PseudoClass.HOVER, "column"));
        assertFalse(resolver.reachesDescendants(Selector.PseudoClass.ACTIVE, "checkbox"));
    }

    /// An ancestor compound that names **no type** cannot be narrowed, so it
    /// makes its state conservative everywhere. `.section:affixed > affix-content`
    /// is the real one, in the showcase's own sheet.
    @Test
    @DisplayName("an untyped ancestor compound keeps its state conservative")
    void untypedAncestorIsConservative() {
        var resolver = new dev.goldberry.css.cascade.StyleResolver(List.of(Stylesheet.parse(
                CascadeLayer.APPLICATION, ".section:affixed > affix-content { background: #bf616a }")));

        assertTrue(resolver.reachesDescendants(Selector.PseudoClass.AFFIXED, "anything"));
        assertTrue(resolver.reachesDescendants(Selector.PseudoClass.AFFIXED, null));
    }

    /// The other half, and the reason this cannot simply cache `restyle`'s
    /// output: when the value really moves, the instance must move with it, or
    /// the subtree would keep a style that no longer describes it.
    @Test
    @DisplayName("a style that actually changes is handed down as a new instance")
    void identityFollowsTheValue() {
        var seen = new ArrayList<ComputedStyle>();
        var tree = new ElementTree(new Poisoner(List.of(new Recorder(seen))));

        renderer(font).render(tree);
        // A different stylesheet is a different answer for the parent, so the
        // child has to see it.
        new WidgetRenderer(List.of(Stylesheet.parse(CascadeLayer.APPLICATION, """
                poisoner { color: #bf616a; padding: 4px }
                recorder { width: 10px; height: 10px }
                """)), font).render(tree);

        assertNotSame(seen.get(0), seen.get(1));
        assertTrue(seen.get(0).color() != seen.get(1).color(), "and it is a different colour");
    }

    /// The comparison is on the **inherited half**, not the whole record.
    ///
    /// A `scroll` moves a transform on every frame of a gesture, and nothing
    /// inherits a transform — so under `equals` every node inside the viewport
    /// re-resolved for a change none of them could see. `color` and `typography`
    /// are the whole of what a child reads from its parent, so two parents that
    /// agree on those are indistinguishable from below.
    @Test
    @DisplayName("a parent whose transform moved still hands down the same instance")
    void aMovedTransformIsNotInherited() {
        var seen = new ArrayList<ComputedStyle>();
        var tree = new ElementTree(new Scroller(List.of(new Recorder(seen)), new ArrayList<>(), new double[1]));
        var renderer = renderer(font);

        renderer.render(tree);
        renderer.render(tree);

        assertSame(seen.get(0), seen.get(1), "a transform inherits nothing, so a child had no reason to re-resolve");
    }

    /// The half that keeps the narrowing honest, and the bug it would have been.
    /// What `stableStyle` returns is a **cache key for children**; the node still
    /// has to paint what it actually resolved. Folding the two together would
    /// have left a scrolling viewport painting last frame's offset for ever.
    @Test
    @DisplayName("and paints the transform it actually resolved, which is the trap")
    void theParentStillPaintsItsOwnTransform() {
        var painted = new ArrayList<ComputedStyle>();
        var tree = new ElementTree(new Scroller(List.of(new Recorder(new ArrayList<>())), painted, new double[1]));
        var renderer = renderer(font);

        renderer.render(tree);
        renderer.render(tree);

        assertNotEquals(
                painted.get(0).transform(),
                painted.get(1).transform(),
                "the node handed its children a stable instance and then painted with it");
    }

    /// And the other direction: an inherited property that really moved must
    /// still invalidate, or the cache is not cold but wrong.
    @Test
    @DisplayName("but a parent whose colour moved hands down a new one")
    void aChangedColourStillInvalidates() {
        var seen = new ArrayList<ComputedStyle>();
        var tree = new ElementTree(new Recolourer(List.of(new Recorder(seen)), new int[] {0x10}));
        var renderer = renderer(font);

        renderer.render(tree);
        renderer.render(tree);

        assertNotSame(
                seen.get(0), seen.get(1), "`color` inherits, so a child that kept its style would be drawn wrong");
        assertNotEquals(seen.get(0).color(), seen.get(1).color());
    }
}
