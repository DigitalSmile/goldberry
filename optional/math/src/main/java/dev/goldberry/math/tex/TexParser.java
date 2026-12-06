package dev.goldberry.math.tex;

import static java.util.Map.entry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.math.tex.Expression.Fraction;
import dev.goldberry.math.tex.Expression.Matrix;
import dev.goldberry.math.tex.Expression.Root;
import dev.goldberry.math.tex.Expression.Row;
import dev.goldberry.math.tex.Expression.Scripts;
import dev.goldberry.math.tex.Expression.Text;

/// Reads a bounded formula with one cursor. Groups and matrix cells recursively read rows.
public final class TexParser {

    /// The largest source accepted, in UTF-16 code units.
    public static final int MAX_LENGTH = 4_096;
    private static final int MAX_DEPTH = 64;

    private static final Map<String, String> SYMBOLS = Map.<String, String>ofEntries(
            entry("alpha", "α"),
            entry("beta", "β"),
            entry("gamma", "γ"),
            entry("delta", "δ"),
            entry("epsilon", "ϵ"),
            entry("varepsilon", "ε"),
            entry("zeta", "ζ"),
            entry("eta", "η"),
            entry("theta", "θ"),
            entry("iota", "ι"),
            entry("kappa", "κ"),
            entry("lambda", "λ"),
            entry("mu", "μ"),
            entry("nu", "ν"),
            entry("xi", "ξ"),
            entry("pi", "π"),
            entry("rho", "ρ"),
            entry("sigma", "σ"),
            entry("tau", "τ"),
            entry("upsilon", "υ"),
            entry("phi", "ϕ"),
            entry("varphi", "φ"),
            entry("chi", "χ"),
            entry("psi", "ψ"),
            entry("omega", "ω"),
            entry("Gamma", "Γ"),
            entry("Delta", "Δ"),
            entry("Theta", "Θ"),
            entry("Lambda", "Λ"),
            entry("Xi", "Ξ"),
            entry("Pi", "Π"),
            entry("Sigma", "Σ"),
            entry("Upsilon", "Υ"),
            entry("Phi", "Φ"),
            entry("Psi", "Ψ"),
            entry("Omega", "Ω"),
            entry("pm", "±"),
            entry("mp", "∓"),
            entry("times", "×"),
            entry("div", "÷"),
            entry("cdot", "⋅"),
            entry("le", "≤"),
            entry("leq", "≤"),
            entry("ge", "≥"),
            entry("geq", "≥"),
            entry("ne", "≠"),
            entry("neq", "≠"),
            entry("approx", "≈"),
            entry("infty", "∞"),
            entry("sum", "∑"),
            entry("prod", "∏"),
            entry("int", "∫"),
            entry("partial", "∂"),
            entry("to", "→"),
            entry("rightarrow", "→"),
            entry("leftarrow", "←"),
            entry("ldots", "…"));

    private final String source;
    private int index;

    private TexParser(String source) {
        this.source = source;
    }

    /// Reads an entire formula. Diagnostics report zero-based UTF-16 offsets.
    ///
    /// @throws IllegalArgumentException if the formula cannot be parsed
    public static Expression parse(String source) {
        Objects.requireNonNull(source, "source");
        if (source.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Formula exceeds " + MAX_LENGTH + " characters at index " + MAX_LENGTH);
        }
        var parser = new TexParser(source);
        var expression = parser.row(0, false);
        if (!parser.atEnd()) {
            throw parser.error("Unmatched '}'");
        }
        return expression;
    }

    private Expression row(int depth, boolean matrixCell) {
        var items = new ArrayList<Expression>();
        skipSpace();
        while (!atEnd() && !starts("}") && !(matrixCell && matrixBoundary())) {
            items.add(scripts(atom(depth), depth));
        }
        return items.size() == 1 ? items.getFirst() : new Row(items);
    }

    private Expression scripts(Expression base, int depth) {
        @Nullable Expression subscript = null;
        @Nullable Expression superscript = null;
        while (true) {
            skipSpace();
            if (starts("_")) {
                if (subscript != null) {
                    throw error("Duplicate subscript");
                }
                index++;
                subscript = atom(depth + 1);
            } else if (starts("^")) {
                if (superscript != null) {
                    throw error("Duplicate superscript");
                }
                index++;
                superscript = atom(depth + 1);
            } else {
                return subscript == null && superscript == null ? base : new Scripts(base, subscript, superscript);
            }
        }
    }

    private Expression atom(int depth) {
        skipSpace();
        if (depth >= MAX_DEPTH) {
            throw error("Formula exceeds " + MAX_DEPTH + " levels of nesting");
        }
        if (atEnd()) {
            throw error("Expected a formula term");
        }
        var codePoint = source.codePointAt(index);
        return switch (codePoint) {
            case '{' -> {
                index++;
                var group = row(depth + 1, false);
                expect("}");
                yield group;
            }
            case '\\' -> command(depth);
            case '^', '_' -> throw error("A script needs a base");
            case '}', '&' -> throw error("Unexpected '" + (char) codePoint + "'");
            case '#', '$', '%', '~' -> throw error("Unsupported character '" + (char) codePoint + "'");
            default -> {
                if (Character.isISOControl(codePoint)) {
                    throw error("Unsupported control character");
                }
                var start = index;
                index += Character.charCount(codePoint);
                yield new Text(source.substring(start, index));
            }
        };
    }

    private Expression command(int depth) {
        var start = index++;
        var name = readWord();
        if (name.isEmpty()) {
            return escaped(start);
        }
        return switch (name) {
            case "frac" -> new Fraction(atom(depth + 1), atom(depth + 1));
            case "sqrt" -> {
                skipSpace();
                if (starts("[")) {
                    throw error("Only square roots are supported");
                }
                yield new Root(atom(depth + 1));
            }
            case "begin" -> matrix(depth + 1);
            default -> {
                var symbol = SYMBOLS.get(name);
                if (symbol == null) {
                    throw new IllegalArgumentException("Unsupported command \\" + name + " at index " + start);
                }
                yield new Text(symbol);
            }
        };
    }

    private Text escaped(int start) {
        if (atEnd()) {
            throw error("Expected a command after '\\'");
        }
        return switch (source.charAt(index++)) {
            case '{', '}', '^', '_', '&', '#', '$', '%' -> new Text(source.substring(index - 1, index));
            case ',' -> new Text("\u2009");
            case ':' -> new Text("\u205f");
            case ';' -> new Text("\u2005");
            case ' ' -> new Text(" ");
            default ->
                throw new IllegalArgumentException(
                        "Unsupported command " + source.substring(start, index) + " at index " + start);
        };
    }

    private Matrix matrix(int depth) {
        var environment = environmentName();
        var delimiters = switch (environment) {
            case "matrix" -> "";
            case "pmatrix" -> "()";
            case "bmatrix" -> "[]";
            default -> throw error("Unsupported environment " + environment);
        };
        var rows = new ArrayList<List<Expression>>();
        while (true) {
            var cells = new ArrayList<Expression>();
            do {
                cells.add(row(depth, true));
            } while (take("&"));
            if (!rows.isEmpty() && cells.size() != rows.getFirst().size()) {
                throw error("Matrix rows must have the same number of columns");
            }
            rows.add(cells);
            if (!take("\\\\")) {
                break;
            }
            skipSpace();
            if (matrixEnd()) {
                break;
            }
        }
        expect("\\end");
        if (!environment.equals(environmentName())) {
            throw error("Expected \\end{" + environment + "}");
        }
        var middle = delimiters.length() / 2;
        return new Matrix(rows, delimiters.substring(0, middle), delimiters.substring(middle));
    }

    private String environmentName() {
        skipSpace();
        expect("{");
        var name = readWord();
        expect("}");
        return name;
    }

    private boolean matrixBoundary() {
        return starts("&") || starts("\\\\") || matrixEnd();
    }

    private boolean matrixEnd() {
        var after = index + "\\end".length();
        return starts("\\end") && (after == source.length() || !letter(source.charAt(after)));
    }

    private String readWord() {
        var start = index;
        while (!atEnd() && letter(source.charAt(index))) {
            index++;
        }
        return source.substring(start, index);
    }

    private static boolean letter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private void skipSpace() {
        while (!atEnd() && Character.isWhitespace(source.charAt(index))) {
            index++;
        }
    }

    private void expect(String token) {
        if (!take(token)) {
            throw error("Expected '" + token + "'");
        }
    }

    private boolean take(String token) {
        if (!starts(token)) {
            return false;
        }
        index += token.length();
        return true;
    }

    private boolean starts(String token) {
        return source.startsWith(token, index);
    }

    private boolean atEnd() {
        return index == source.length();
    }

    private IllegalArgumentException error(String message) {
        return new IllegalArgumentException(message + " at index " + index);
    }
}
