package dev.goldberry.widgets.panel.table;

import java.util.Objects;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.text.Text;

/// One column of a [Table]: a key, a header, a width and a cell-factory.
///
/// ```java
/// Column.of("name", "Name", Person::name).sortable(true)
/// Column.of("age", "Age", p -> "" + p.age()).fixed(64)
/// ```
///
/// ## The width is a number or a share, and flexbox already had both
///
/// A [#fixed] column is that many logical pixels. A column that is not fixed has
/// a **weight**, and the columns with weights share out what the fixed ones left
/// — which is `flex-grow`, so the layout engine does the arithmetic and there is
/// no second sizing model to keep in step with it.
///
/// ## The cell-factory is `list`'s item-factory, per column
///
/// A list takes any widget as a row; a table gives a column any widget as
/// *cell*, which is the same function with the same rules — called during build,
/// handed the item, and free to return anything. A column of buttons is a column
/// of buttons.
///
/// @param <T>     the row's item type
/// @param key     the column identity reported by sorting and resizing
/// @param header  the words at the top; empty for a column that has none
/// @param cell    what an item looks like in this column
/// @param width   logical pixels when [#fixed] is set, otherwise a flex weight
/// @param fixed   whether [#width] is a size or a share
/// @param sortable whether clicking the header asks for a sort
/// @param resizable whether the header has a grip that asks for a new width
/// @param headerId the header's CSS id, or null for an unnamed header
///
/// Read more: [Collections](https://goldberry.dev/docs/components/collections.html#table).
public record Column<T>(
        String key,
        String header,
        Function<T, Widget> cell,
        double width,
        boolean fixed,
        boolean sortable,
        boolean resizable,
        @Nullable String headerId) {

    /// Written out so that the parameters taking null for a default can say so.
    public Column(
            String key,
            @Nullable String header,
            Function<T, Widget> cell,
            double width,
            boolean fixed,
            boolean sortable,
            boolean resizable,
            @Nullable String headerId) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(cell, "cell");
        header = header == null ? "" : header;
        if (width <= 0 || Double.isNaN(width)) {
            throw new IllegalArgumentException(
                    "a column's width is a positive number of pixels or a positive" + " weight; got " + width);
        }
        this.key = key;
        this.header = header;
        this.cell = cell;
        this.width = width;
        this.fixed = fixed;
        this.sortable = sortable;
        this.resizable = resizable;
        this.headerId = headerId;
    }

    /// A column whose header can be styled as `table-header` without a CSS id.
    public Column(
            String key,
            @Nullable String header,
            Function<T, Widget> cell,
            double width,
            boolean fixed,
            boolean sortable,
            boolean resizable) {
        this(key, header, cell, width, fixed, sortable, resizable, null);
    }

    /// Names just this header for CSS and focus lookup. Use `headerId(key)` to
    /// address a header by its column key, or null to remove the name.
    public Column<T> headerId(@Nullable String id) {
        return new Column<>(key, header, cell, width, fixed, sortable, resizable, id);
    }

    /// A column of text, sharing the width equally with its neighbours.
    ///
    /// The common case, and the one a caller would otherwise write three times: a
    /// column whose cells are the item's own words.
    public static <T> Column<T> of(String key, String header, Function<T, String> text) {
        return new Column<>(key, header, item -> new Text(text.apply(item)), 1, false, false, false);
    }

    /// A column whose cells are whatever `cell` returns: any widget as a cell.
    public static <T> Column<T> widget(String key, String header, Function<T, Widget> cell) {
        return new Column<>(key, header, cell, 1, false, false, false);
    }

    /// This column at exactly `pixels` wide, whatever is left over.
    ///
    /// What a column of dates or of a fixed-width control wants: a share would
    /// make it grow with the window, and a date is the same width in a wide table
    /// as in a narrow one.
    public Column<T> fixed(double pixels) {
        return new Column<>(key, header, cell, pixels, true, sortable, resizable, headerId);
    }

    /// This column taking `share` of what the fixed columns left.
    ///
    /// Relative to the other weighted columns, exactly as `flex-grow` is: two
    /// columns of 1 and 3 split the space one part to three.
    public Column<T> weight(double share) {
        return new Column<>(key, header, cell, share, false, sortable, resizable, headerId);
    }

    /// This column's header asking for a sort when it is clicked.
    ///
    /// It asks and does not sort: the order of the rows is the application's, for
    /// [Table]'s reason.
    ///
    /// It takes the value rather than reading `sortable()` as "make it so",
    /// because a record's accessor already has that name — which is the same
    /// reason [Table#selection] and `tree`'s `checkable` take theirs.
    public Column<T> sortable(boolean value) {
        return new Column<>(key, header, cell, width, fixed, value, resizable, headerId);
    }

    /// This column's header carrying a grip at its trailing edge that asks for a
    /// new width when it is dragged. The drag is 1:1, like `split-pane`'s.
    ///
    /// It asks and does not resize, for [#sortable]'s reason: the widths are the
    /// application's, which is what lets one be saved and put back. The answer is
    /// in pixels, and a weighted column that is dragged is a column the
    /// application makes [#fixed] at that width.
    public Column<T> resizable(boolean value) {
        return new Column<>(key, header, cell, width, fixed, sortable, value, headerId);
    }
}
