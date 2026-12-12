package dev.goldberry.math.view;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.bind.Observable;
import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.Typography;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.math.Formula;
import dev.goldberry.paint.Box;
import dev.goldberry.text.Paragraph;
import dev.goldberry.text.bidi.Directionality;
import dev.goldberry.text.font.Font;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.attr.Bindable;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// A read-only TeX formula in the inherited face, text size and colour.
///
/// ```java
/// var equation = new MathView("\\frac{a}{b}");
/// ```
///
/// The view has no tab stop. Its semantic name is the TeX source unless the
/// application supplies a name. Invalid TeX is shown as literal text.
///
/// Read more: [Markdown view](https://goldberry.dev/docs/components/content.html#markdown-view).
@Markup("math-view")
public record MathView(Formula formula, @Nullable Observable<?> source, Attributes attributes)
        implements Widget.Leaf, Styled, Paints, Semantics, Attributed<MathView>, Bindable<MathView> {

    /// Displays one formula.
    public MathView(String tex) {
        this(Formula.of(tex), null, Attributes.NONE);
    }

    public MathView {
        Objects.requireNonNull(formula, "formula");
        Objects.requireNonNull(attributes, "attributes");
    }

    @Override
    public MathView bound(Observable<?> value) {
        return new MathView(formula, Objects.requireNonNull(value, "source"), attributes);
    }

    @Override
    public MathView withAttributes(Attributes value) {
        return new MathView(formula, source, value);
    }

    @Override
    public @Nullable Observable<?> binding() {
        return source;
    }

    @Override
    public String cssType() {
        return "math-view";
    }

    @Override
    public @Nullable String id() {
        return attributes.id();
    }

    @Override
    public Set<String> classes() {
        return attributes.classes();
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public Role role() {
        return Role.TEXT;
    }

    @Override
    public String accessibleName() {
        var name = attributes.name();
        return name == null ? tex() : name;
    }

    private String tex() {
        if (source == null) {
            return formula.source();
        }
        var value = source.get();
        return value == null ? formula.source() : String.valueOf(value);
    }

    private record Span(String tex, Font font, Typography typography, Directionality direction) {}

    @Override
    public Box render(ComputedStyle style, List<Box> children, Context context) {
        var key = new Span(tex(), context.font(style), style.typography(), style.directionality());
        var paragraph = context.inline(key, () -> {
            var current = formula.source().equals(key.tex()) ? formula : Formula.of(key.tex());
            var typography = key.typography();
            var font = key.font();
            var layout = current.layout(
                    font.size(),
                    (text, size) -> context.paragraph(
                            style.typography(typography.size(typography.size() * (size / font.size()))), text));
            return Paragraph.inline(
                    font, layout.width(), layout.ascent(), layout.descent(), key.direction(), layout::paint);
        });
        return Box.text(paragraph, style.color()).style(style);
    }

    /// Inflates `math-view` with one TeX argument or a `bind=` property.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        if (!children.isEmpty()) {
            throw new IllegalArgumentException("math-view does not take child nodes");
        }
        return new MathView(Formula.of(Wiring.label(node)), wiring.bound(node), Attributes.of(node));
    }
}
