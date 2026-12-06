package dev.goldberry.math.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.assets.BundledFont;
import dev.goldberry.bind.Property;
import dev.goldberry.math.Formula;
import dev.goldberry.text.Paragraph;
import dev.goldberry.text.font.Font;
import dev.goldberry.widget.semantics.Role;

class MathViewTest {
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
