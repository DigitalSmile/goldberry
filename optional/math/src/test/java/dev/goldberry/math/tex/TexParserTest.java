package dev.goldberry.math.tex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.math.tex.Expression.Fraction;
import dev.goldberry.math.tex.Expression.Matrix;
import dev.goldberry.math.tex.Expression.Root;
import dev.goldberry.math.tex.Expression.Row;
import dev.goldberry.math.tex.Expression.Scripts;
import dev.goldberry.math.tex.Expression.Text;

class TexParserTest {

    @Test
    void groupsArgumentsAndAttachesScriptsInEitherOrder() {
        var term = new Scripts(new Text("x"), new Text("i"), new Text("2"));
        assertEquals(term, TexParser.parse("x_{i} ^2"));
        assertEquals(term, TexParser.parse("x^2_i"));
        assertEquals(new Scripts(new Text("x"), null, new Text("2")), TexParser.parse("x^2"));
        assertEquals(new Fraction(new Root(term), new Text("α")), TexParser.parse("\\frac{\\sqrt{x_i^2}}\\alpha"));
        assertEquals(new Fraction(new Text("1"), new Text("2")), TexParser.parse("\\frac12"));
    }

    @Test
    void preservesUnicodeAndEscapedCharactersAndIgnoresSourceWhitespace() {
        assertEquals(
                new Row(List.of(new Text("𝑥"), new Text("+"), new Text("π"), new Text("&"), new Text("%"))),
                TexParser.parse("𝑥 + \\pi\n \\& \\%"));
        assertEquals(new Row(List.of(new Text("1"), new Text("\u2009"), new Text("2"))), TexParser.parse("1\\,2"));
        assertEquals(new Row(List.of()), TexParser.parse(" \n "));
    }

    @ParameterizedTest
    @CsvSource({
        "gamma,γ",
        "Gamma,Γ",
        "epsilon,ϵ",
        "varepsilon,ε",
        "phi,ϕ",
        "varphi,φ",
        "le,≤",
        "leq,≤",
        "to,→",
        "rightarrow,→",
        "ldots,…"
    })
    void parsesSymbolCommandsAndAliases(String command, String symbol) {
        assertEquals(new Text(symbol), TexParser.parse("\\" + command));
    }

    @Test
    void parsesRectangularMatricesWithOptionalBracketsAndTrailingRowBreak() {
        var rows =
                List.<List<Expression>>of(List.of(new Text("1"), new Text("2")), List.of(new Text("3"), new Text("4")));
        assertEquals(new Matrix(rows, "", ""), TexParser.parse("\\begin{matrix}1&2\\\\3&4\\end{matrix}"));
        assertEquals(new Matrix(rows, "(", ")"), TexParser.parse("\\begin{pmatrix}1&2\\\\3&4\\\\ \\end{pmatrix}"));
        var matrix = assertInstanceOf(Matrix.class, TexParser.parse("\\begin{bmatrix}1& \\end{bmatrix}"));
        assertEquals(new Matrix(List.of(List.of(new Text("1"), new Row(List.of()))), "[", "]"), matrix);
        assertThrows(
                UnsupportedOperationException.class,
                () -> matrix.rows().getFirst().clear());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "x^",
                "_x",
                "x_i_j",
                "x^2^3",
                "x{y",
                "x}",
                "x&y",
                "\\frac{x}",
                "\\sqrt[3]{x}",
                "\\begin{matrix}x&y\\\\z\\end{matrix}",
                "\\begin{pmatrix}x\\end{bmatrix}",
                "\\begin{matrix}x",
                "\\begin{align}x\\end{align}"
            })
    void rejectsMalformedOrUnsupportedSyntax(String source) {
        var error = assertThrows(IllegalArgumentException.class, () -> TexParser.parse(source));
        assertTrue(error.getMessage().contains("at index "));
    }

    @Test
    void reportsTheUnsupportedCommandAtItsSourceOffset() {
        var error = assertThrows(IllegalArgumentException.class, () -> TexParser.parse("x + \\unknown{y}"));
        assertEquals("Unsupported command \\unknown at index 4", error.getMessage());
    }

    @Test
    void capsFormulaSizeAndNesting() {
        var longFormula = assertThrows(IllegalArgumentException.class, () -> TexParser.parse("x".repeat(4_097)));
        assertTrue(longFormula.getMessage().contains("4096 characters"));
        var deepFormula = "{".repeat(65) + "x" + "}".repeat(65);
        var error = assertThrows(IllegalArgumentException.class, () -> TexParser.parse(deepFormula));
        assertTrue(error.getMessage().contains("64 levels of nesting"));
    }
}
