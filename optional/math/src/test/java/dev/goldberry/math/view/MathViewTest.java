package dev.goldberry.math.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.assets.BundledFont;
import dev.goldberry.bind.Property;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.math.Formula;
import dev.goldberry.text.Paragraph;
import dev.goldberry.text.font.Font;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.WidgetRenderer;
import dev.goldberry.widget.semantics.Role;

class MathViewTest {
    @Test
    void reusesInlineParagraphUntilTheFormulaOrLayoutChanges() {
        RendererRequirement.enforce();
        var source = Property.of("x^2");
        var view = new MathView("").bound(source);
        var tree = new ElementTree(view);
        var sheet = Stylesheet.parse(CascadeLayer.APPLICATION, ".red { color: #ff0000 } .wide { letter-spacing: 2px }");
        try (var font = Font.bundled(BundledFont.UI, 20)) {
            var renderer = new WidgetRenderer(List.of(sheet), font);
            var first = renderer.render(tree).text().paragraph();
            assertSame(first, renderer.render(tree).text().paragraph());
            tree.update(view.styled("red"));
            var red = renderer.render(tree).text();
            assertSame(first, red.paragraph());
            assertEquals(0xffff0000, red.argb());

            tree.update(view.styled("wide"));
            var wide = renderer.render(tree).text().paragraph();
            assertNotSame(first, wide);
            var scaled = renderer.textScale(1.5).render(tree).text().paragraph();
            assertNotSame(wide, scaled);
            source.set("x^3");
            tree.flush();
            assertNotSame(scaled, renderer.render(tree).text().paragraph());
        } finally {
            tree.unmount();
        }
    }

    @Test
    void semanticTextFollowsTheBoundFormula() {
        var source = Property.<String>of(null);
        var view = new MathView("x^2").bound(source);
        assertEquals(Role.TEXT, view.role());
        assertEquals("x^2", view.accessibleName());
        source.set("y_1");
        assertEquals("y_1", view.accessibleName());
    }

    @Test
    void unsupportedTexIsShapedAsLiteralText() {
        RendererRequirement.enforce();
        var source = "\\unknown{a<b}";
        var formula = Formula.of(source);
        assertTrue(formula.error().orElseThrow().startsWith("Unsupported command"));
        assertEquals(source, formula.source());
        var drawn = new ArrayList<String>();
        try (var font = Font.bundled(BundledFont.UI, 20)) {
            var layout = formula.layout(20, (text, _) -> {
                drawn.add(text);
                return Paragraph.of(font, text);
            });
            assertTrue(layout.width() > 0);
        }
        assertEquals(List.of(source), drawn);
    }
}
