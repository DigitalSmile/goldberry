package dev.goldberry.math.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.math.tex.Expression;
import dev.goldberry.math.tex.Expression.Fraction;
import dev.goldberry.math.tex.Expression.Matrix;
import dev.goldberry.math.tex.Expression.Root;
import dev.goldberry.math.tex.Expression.Row;
import dev.goldberry.math.tex.Expression.Scripts;
import dev.goldberry.math.tex.Expression.Text;

class MathLayoutTest {

    private static final double EM = 20;
    private static final double EPSILON = 0.0001;

    @Test
    void placesTextAndFractionsOnOneBaselineAtBothSizes() {
        var term = new Fraction(new Text("1"), new Text("24"));
        var expression = new Row(List.of(new Text("before"), term, new Text("after")));
        for (var em : new double[] {EM, 1.5 * EM}) {
            var fraction = MathLayout.arrange(term, em, MathLayoutTest::text);
            var line = MathLayout.arrange(expression, em, MathLayoutTest::text);

            assertEquals(fraction.ascent(), line.ascent());
            assertEquals(fraction.descent(), line.descent());
            assertEquals(fraction.width() + em * (6 + 5) / 2, line.width(), EPSILON);
            assertTrue(line.ascent() > 0.75 * em);
            assertTrue(line.descent() > 0.25 * em);
        }
    }

    @Test
    void joinsAdjacentTextAndKeepsDeepScriptsReadable() {
        var shaped = new ArrayList<String>();
        var sizes = new ArrayList<Double>();
        Expression script = new Text("2");
        for (var i = 0; i < 10; i++) {
            script = new Scripts(new Text("x"), null, script);
        }
        var expression = new Row(List.of(new Text("a"), new Text("b"), script));
        var line = MathLayout.arrange(expression, EM, (value, size) -> {
            shaped.add(value);
            sizes.add(size);
            return text(value, size);
        });

        assertEquals("ab", shaped.getFirst());
        assertEquals(3L, sizes.stream().distinct().count());
        assertEquals(EM * 0.52, sizes.getLast(), EPSILON);
        assertTrue(line.ascent() > 0.75 * EM);
    }

    @Test
    void stacksMatrixRowsAndFitsTheDelimitersAroundThem() {
        var cells = List.<List<Expression>>of(
                List.of(new Text("long"), new Text("1")), List.of(new Text("2"), new Text("wide")));
        var bare = MathLayout.arrange(new Matrix(cells, "", ""), EM, MathLayoutTest::text);
        var wrapped = MathLayout.arrange(new Matrix(cells, "[", "]"), EM, MathLayoutTest::text);
        var withEmptyRow = MathLayout.arrange(
                new Matrix(
                        List.of(cells.getFirst(), List.of(new Row(List.of()), new Row(List.of())), cells.getLast()),
                        "",
                        ""),
                EM,
                MathLayoutTest::text);

        assertTrue(bare.height() > 2 * EM);
        assertTrue(bare.width() > 4 * EM);
        assertTrue(wrapped.width() > bare.width());
        assertTrue(wrapped.ascent() > bare.ascent());
        assertTrue(wrapped.descent() > bare.descent());
        assertTrue(withEmptyRow.height() - bare.height() > EM / 2);
        assertEquals(bare.width(), withEmptyRow.width());
    }

    @Test
    void extendsRootOverAStackedFraction() {
        var radicand = new Fraction(new Text("12"), new Text("3"));
        var fraction = MathLayout.arrange(radicand, EM, MathLayoutTest::text);
        var root = MathLayout.arrange(new Root(radicand), EM, MathLayoutTest::text);

        assertTrue(root.width() > fraction.width());
        assertTrue(root.ascent() > fraction.ascent());
        assertTrue(root.descent() > fraction.descent());
    }

    private static MathLayout text(String text, double em) {
        return new MathLayout(text.length() * em / 2, em * 0.75, em * 0.25, (_, _, _, _) -> {});
    }
}
