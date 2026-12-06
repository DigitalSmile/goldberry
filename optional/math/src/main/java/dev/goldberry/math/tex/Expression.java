package dev.goldberry.math.tex;

import java.util.List;

import org.jspecify.annotations.Nullable;

/// A formula read from the supported TeX subset.
public sealed interface Expression {

    /// One printable literal or named symbol.
    record Text(String value) implements Expression {}

    /// A horizontal sequence of expressions. An empty group is an empty row.
    record Row(List<Expression> items) implements Expression {

        public Row {
            items = List.copyOf(items);
        }
    }

    /// A stacked fraction.
    record Fraction(Expression numerator, Expression denominator) implements Expression {}

    /// A square root.
    record Root(Expression radicand) implements Expression {}

    /// A base atom with one or both scripts.
    record Scripts(
            Expression base,
            @Nullable Expression subscript,
            @Nullable Expression superscript) implements Expression {}

    /// A rectangular grid with optional left and right delimiters. Empty strings omit them.
    record Matrix(List<List<Expression>> rows, String left, String right) implements Expression {

        public Matrix {
            rows = rows.stream().map(List::copyOf).toList();
        }
    }
}
