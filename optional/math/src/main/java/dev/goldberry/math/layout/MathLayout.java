package dev.goldberry.math.layout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;

import dev.goldberry.math.tex.Expression;
import dev.goldberry.math.tex.Expression.Fraction;
import dev.goldberry.math.tex.Expression.Matrix;
import dev.goldberry.math.tex.Expression.Root;
import dev.goldberry.math.tex.Expression.Row;
import dev.goldberry.math.tex.Expression.Scripts;
import dev.goldberry.math.tex.Expression.Text;
import dev.goldberry.paint.Frame;
import dev.goldberry.paint.Path;
import dev.goldberry.paint.stroke.Stroke;
import dev.goldberry.text.Paragraph;

/// A formula measured in logical units relative to its baseline.
///
/// The measured formula borrows the font resources of its shaped text.
public final class MathLayout {

    @FunctionalInterface
    interface Painter {
        void paint(Frame frame, double x, double baseline, int argb);
    }

    private record Placement(MathLayout layout, double x, double baseline) {}

    private static final MathLayout EMPTY = new MathLayout(0, 0, 0, (_, _, _, _) -> {});

    private final double width;
    private final double ascent;
    private final double descent;
    private final Painter painter;

    MathLayout(double width, double ascent, double descent, Painter painter) {
        this.width = width;
        this.ascent = ascent;
        this.descent = descent;
        this.painter = painter;
    }

    /// Shapes the formula with text at `em` and smaller script sizes.
    /// The shaper takes single-line text and its requested size in logical units.
    public static MathLayout measure(Expression expression, double em, BiFunction<String, Double, Paragraph> shaper) {
        Objects.requireNonNull(shaper, "shaper");
        return arrange(expression, em, (text, size) -> {
            var paragraph = shaper.apply(text, size);
            var layout = paragraph.layout(Paragraph.UNCONSTRAINED);
            if (layout.lines().isEmpty()) {
                return EMPTY;
            }
            var line = layout.lines().getFirst();
            var ascent = paragraph.ascentOf(line);
            return new MathLayout(
                    layout.width(),
                    ascent,
                    paragraph.heightOf(line) - ascent,
                    (frame, x, baseline, argb) ->
                            paragraph.paint(frame, x, baseline - ascent, Paragraph.UNCONSTRAINED, argb));
        });
    }

    static MathLayout arrange(Expression expression, double em, BiFunction<String, Double, MathLayout> text) {
        if (!Double.isFinite(em) || em <= 0) {
            throw new IllegalArgumentException("a formula needs a positive, finite font size");
        }
        return new Typesetter(text, em * 0.52).measure(expression, em);
    }

    /// The horizontal advance of the formula.
    public double width() {
        return width;
    }

    /// How far the formula extends above the baseline.
    public double ascent() {
        return ascent;
    }

    /// How far the formula extends below the baseline.
    public double descent() {
        return descent;
    }

    /// The formula's full vertical extent.
    public double height() {
        return ascent + descent;
    }

    /// Draws at a baseline with a straight ARGB colour.
    public void paint(Frame frame, double x, double baseline, int argb) {
        painter.paint(frame, x, baseline, argb);
    }

    private static MathLayout group(double width, List<Placement> children) {
        var ascent = 0.0;
        var descent = 0.0;
        for (var child : children) {
            ascent = Math.max(ascent, child.layout.ascent - child.baseline);
            descent = Math.max(descent, child.layout.descent + child.baseline);
        }
        return new MathLayout(width, ascent, descent, (frame, x, baseline, ink) -> {
            for (var child : children) {
                child.layout.paint(frame, x + child.x, baseline + child.baseline, ink);
            }
        });
    }

    private static MathLayout outline(double width, double ascent, double descent, Path path, double thickness) {
        var stroke = Stroke.round(thickness);
        return new MathLayout(width, ascent, descent, (frame, x, y, ink) -> frame.strokePath(x, y, path, stroke, ink));
    }

    private static final class Typesetter {

        private static final double AXIS_HEIGHT = 0.25;
        private static final double RULE_THICKNESS = 0.055;

        private final BiFunction<String, Double, MathLayout> text;
        private final double smallest;

        private Typesetter(BiFunction<String, Double, MathLayout> text, double smallest) {
            this.text = text;
            this.smallest = smallest;
        }

        private double smaller(double em) {
            return Math.max(smallest, em * 0.72);
        }

        private MathLayout measure(Expression expression, double em) {
            return switch (expression) {
                case Text(var value) -> value.isEmpty() ? EMPTY : text.apply(value, em);
                case Row(var items) -> row(items, em);
                case Fraction(var numerator, var denominator) -> fraction(numerator, denominator, em);
                case Root(var radicand) -> root(measure(radicand, em), em);
                case Scripts scripts -> scripts(scripts, em);
                case Matrix matrix -> matrix(matrix, em);
            };
        }

        private MathLayout row(List<Expression> items, double em) {
            var children = new ArrayList<Placement>();
            var run = new StringBuilder();
            var x = 0.0;
            for (var item : items) {
                if (item instanceof Text(var value)) {
                    run.append(value);
                    continue;
                }
                x = appendText(children, run, em, x);
                var piece = measure(item, em);
                children.add(new Placement(piece, x, 0));
                x += piece.width;
            }
            x = appendText(children, run, em, x);
            return group(x, children);
        }

        private double appendText(List<Placement> children, StringBuilder run, double em, double x) {
            if (run.isEmpty()) {
                return x;
            }
            var piece = text.apply(run.toString(), em);
            children.add(new Placement(piece, x, 0));
            run.setLength(0);
            return x + piece.width;
        }

        private MathLayout fraction(Expression numerator, Expression denominator, double em) {
            var top = measure(numerator, smaller(em));
            var bottom = measure(denominator, smaller(em));
            var width = Math.max(top.width, bottom.width) + 0.28 * em;
            var axis = -AXIS_HEIGHT * em;
            var thickness = RULE_THICKNESS * em;
            var offset = thickness / 2 + 0.12 * em;
            var stroke = new MathLayout(
                    width,
                    thickness / 2,
                    thickness / 2,
                    (frame, x, y, ink) -> frame.fillRect(
                            (float) x, (float) (y - thickness / 2), (float) width, (float) thickness, ink));
            return group(
                    width,
                    List.of(
                            new Placement(top, (width - top.width) / 2, axis - offset - top.descent),
                            new Placement(stroke, 0, axis),
                            new Placement(bottom, (width - bottom.width) / 2, axis + offset + bottom.ascent)));
        }

        private static MathLayout root(MathLayout radicand, double em) {
            var thickness = RULE_THICKNESS * em;
            var width = 0.7 * em + radicand.width;
            var top = -Math.max(0.6 * em, radicand.ascent) - 0.09 * em;
            var bottom = radicand.descent;
            var path = Path.builder()
                    .moveTo(thickness / 2, bottom - 0.26 * em)
                    .lineTo(0.15 * em, bottom - 0.31 * em)
                    .lineTo(0.3 * em, bottom)
                    .lineTo(0.56 * em, top)
                    .lineTo(width - thickness / 2, top)
                    .build();
            return group(
                    width,
                    List.of(
                            new Placement(
                                    outline(width, -top + thickness / 2, bottom + thickness / 2, path, thickness),
                                    0,
                                    0),
                            new Placement(radicand, 0.62 * em, 0)));
        }

        private MathLayout scripts(Scripts scripts, double em) {
            var base = measure(scripts.base(), em);
            var subscript = scripts.subscript();
            var superscript = scripts.superscript();
            var sub = subscript == null ? EMPTY : measure(subscript, smaller(em));
            var sup = superscript == null ? EMPTY : measure(superscript, smaller(em));
            var up = Math.max(0.46 * em, base.ascent * 0.6);
            var down = Math.max(0.24 * em, base.descent + 0.08 * em);
            if (subscript != null && superscript != null) {
                down = Math.max(down, sup.descent + sub.ascent - up + 0.11 * em);
            }
            var x = base.width + 0.06 * em;
            var children = new ArrayList<Placement>(3);
            children.add(new Placement(base, 0, 0));
            if (subscript != null) {
                children.add(new Placement(sub, x, down));
            }
            if (superscript != null) {
                children.add(new Placement(sup, x, -up));
            }
            return group(x + Math.max(sub.width, sup.width), children);
        }

        private MathLayout matrix(Matrix matrix, double em) {
            var rowCount = matrix.rows().size();
            var columnCount = matrix.rows().getFirst().size();
            var cells = new MathLayout[rowCount][columnCount];
            var ascents = new double[rowCount];
            var descents = new double[rowCount];
            var widths = new double[columnCount];
            var rowGap = 0.22 * em;
            var columnGap = 0.5 * em;
            var height = rowGap * (rowCount - 1);
            for (var row = 0; row < rowCount; row++) {
                var expressions = matrix.rows().get(row);
                ascents[row] = 0.6 * em;
                descents[row] = 0.15 * em;
                for (var col = 0; col < columnCount; col++) {
                    var cell = measure(expressions.get(col), em);
                    cells[row][col] = cell;
                    ascents[row] = Math.max(ascents[row], cell.ascent);
                    descents[row] = Math.max(descents[row], cell.descent);
                    widths[col] = Math.max(widths[col], cell.width);
                }
                height += ascents[row] + descents[row];
            }

            var children = new ArrayList<Placement>();
            var top = -AXIS_HEIGHT * em - height / 2;
            var left = matrix.left().isEmpty() ? EMPTY : delimiter(matrix.left(), top, height, em);
            var right = matrix.right().isEmpty() ? EMPTY : delimiter(matrix.right(), top, height, em);
            children.add(new Placement(left, 0, 0));
            var y = top;
            var width = 0.0;
            for (var row = 0; row < rowCount; row++) {
                var x = left.width;
                var baseline = y + ascents[row];
                for (var col = 0; col < columnCount; col++) {
                    var cell = cells[row][col];
                    children.add(new Placement(cell, x + (widths[col] - cell.width) / 2, baseline));
                    x += widths[col] + columnGap;
                }
                width = x - columnGap;
                y += ascents[row] + descents[row] + rowGap;
            }
            children.add(new Placement(right, width, 0));
            return group(width + right.width, children);
        }

        private static MathLayout delimiter(String symbol, double top, double height, double em) {
            var thickness = RULE_THICKNESS * em;
            top -= 0.1 * em;
            var bottom = top + Math.max(height + 0.2 * em, 0.4 * em);
            var left = symbol.equals("(") || symbol.equals("[");
            var outer = (left ? 0.05 : 0.38) * em;
            var inner = (left ? 0.3 : 0.13) * em;
            var path = Path.builder().moveTo(inner, top);
            if (symbol.equals("[") || symbol.equals("]")) {
                path.lineTo(outer, top).lineTo(outer, bottom).lineTo(inner, bottom);
            } else {
                var mid = (top + bottom) / 2;
                path.cubicTo(outer, top + 0.18 * (bottom - top), outer, mid, outer, mid)
                        .cubicTo(outer, mid, outer, bottom - 0.18 * (bottom - top), inner, bottom);
            }
            return outline(
                    0.43 * em, -top + thickness / 2, Math.max(0, bottom + thickness / 2), path.build(), thickness);
        }
    }
}
