package dev.goldberry.math;

import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;

import org.jspecify.annotations.Nullable;

import dev.goldberry.math.layout.MathLayout;
import dev.goldberry.math.tex.Expression;
import dev.goldberry.math.tex.TexParser;
import dev.goldberry.paint.Frame;
import dev.goldberry.text.Paragraph;

/// An immutable TeX formula with reusable source and baseline-relative layout.
///
/// `Formula.of("\\frac{1}{2}")` parses a fraction. Unsupported or malformed
/// input can still be measured and painted as literal text. The layout uses the
/// supplied text shaper and carries its fonts, so paint it only while they are usable.
///
/// Read more: [Markdown view](https://goldberry.dev/docs/components/content.html#markdown-view).
public final class Formula {
    private final String source;
    private final Expression expression;
    private final @Nullable String error;

    private Formula(String source, Expression expression, @Nullable String error) {
        this.source = source;
        this.expression = expression;
        this.error = error;
    }

    /// Parses `source` once. If it is invalid, stashes the diagnostic and the literal text.
    public static Formula of(String source) {
        Objects.requireNonNull(source, "source");
        try {
            return new Formula(source, TexParser.parse(source), null);
        } catch (IllegalArgumentException ex) {
            return new Formula(source, new Expression.Text(preview(source)), ex.getMessage());
        }
    }

    private static String preview(String source) {
        if (source.length() > TexParser.MAX_LENGTH) {
            var end = TexParser.MAX_LENGTH - 1;
            if (Character.isHighSurrogate(source.charAt(end - 1))) {
                end--;
            }
            source = source.substring(0, end) + "…";
        }
        return source.replace('\r', ' ').replace('\n', ' ');
    }

    /// The original TeX source.
    public String source() {
        return source;
    }

    /// The parser diagnostic when the source is being displayed literally.
    public Optional<String> error() {
        return Optional.ofNullable(error);
    }

    /// Shapes the formula using `shaper`, which takes a text fragment and its
    /// font size in logical pixels. The returned layout shares the shaper's fonts.
    public Layout layout(double fontSize, BiFunction<String, Double, Paragraph> shaper) {
        return new Layout(MathLayout.measure(expression, fontSize, shaper));
    }

    /// A measured formula. Dimensions are in logical pixels.
    public static final class Layout {
        private final MathLayout measured;

        private Layout(MathLayout measured) {
            this.measured = measured;
        }

        /// The horizontal advance.
        public double width() {
            return measured.width();
        }

        /// The distance from the baseline to the top.
        public double ascent() {
            return measured.ascent();
        }

        /// The distance from the baseline to the bottom.
        public double descent() {
            return measured.descent();
        }

        /// Paints with `argb` at `x` and the baseline shared with adjacent text.
        public void paint(Frame frame, double x, double baseline, int argb) {
            measured.paint(frame, x, baseline, argb);
        }
    }
}
