package dev.goldberry.math.markdown;

import dev.goldberry.content.FormulaRenderer;
import dev.goldberry.math.view.MathView;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;

/// Installs the TeX view in Markdown when both optional modules are present.
public final class TexRenderer implements FormulaRenderer {
    @Override
    public Widget formula(String tex, Attributes attributes) {
        return new MathView(tex).withAttributes(attributes);
    }
}
