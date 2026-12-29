package dev.goldberry.widgets.panel.table;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.core.affix.Affix;
import dev.goldberry.widgets.core.affix.Edge;
import dev.goldberry.widgets.markup.Bound;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;
import dev.goldberry.widgets.panel.list.ListView;
import dev.goldberry.widgets.panel.list.Selection;
import dev.goldberry.widgets.panel.list.rows.ListBox;

/// A list with columns: one row per item, a header per column, and a sort and
/// a selection the application holds.
///
/// ```java
/// new Table<>(people, Person::id, List.of(
///         Column.of("name", "Name", Person::name).sortable(),
///         Column.of("age", "Age", p -> "" + p.age()).fixed(64)))
///     .sorted(sort, this::sortBy)
///     .selected(chosen, this::pick)
/// ```
///
/// ```kdl
/// table bind="app.people" id="people"
/// ```
///
/// A document can only place a table and name the model value that holds one,
/// because a cell factory is code: the `Table` comes from the application,
/// through `bind=`.
///
/// ## It is a `list`, composed rather than reimplemented
///
/// A table's rows *are* a list's rows with more than one thing in them. So this
/// builds a [ListView] whose item-factory returns a row of cells, and the
/// selection models, the typeahead, `Home`/`End`, the item context menus and the
/// ten-thousand-row window are **inherited rather than written twice** — a bug
/// fixed in one is fixed in both.
///
/// ## Sorting is the application's
///
/// A click on a sortable header reports the column and **what the sort would
/// become**; the rows arrive in whatever order the application hands back, and
/// the caret is drawn for whatever [Sort] it is given. The same split `select`'s
/// autocomplete draws, and for the same reason: a table over a database sorts in
/// the query, and one that sorted its own copy would be showing a different
/// answer from the one the query would give.
///
/// ## What it is made of
///
/// ```
/// table                this node
/// ├── affix            the sticky header: pinned while the table is in view
/// │   ├── table-head   the header row
/// │   │   └── table-header × columns   label, and a caret on the sorted one
/// │   └── table-rule   the line under it
/// └── list             a real `list`, with everything that means
///     └── list-row × n
///         └── table-cells
///             └── table-cell × columns
/// ```
///
/// A header and the cells under it are sized by one piece of code, which is what
/// guarantees they line up; and both lists are `columns().size()` long, so there
/// is no way to draw four headers over five cells.
///
/// The table owns its CSS id. Use `table#people list` for its body and
/// `table#people table-header` for its headers. [Column#headerId] gives a
/// particular header its own name. Rows keep focus names such as `people-sam`.
///
/// @param <T>        the row's item type
/// @param items      the model, in the order it is drawn — already sorted
/// @param identity   an item's id: its key, its focus name, how a selection names it
/// @param columns    what to show of each item, in order
/// @param sort       what the rows are ordered by, or null for the model's order
/// @param onSort     asked for a sort, with what a click on that header means next
/// @param selected   the ids of the chosen rows; empty for none
/// @param onSelect   the selection the user asked for, whole
/// @param selection  how many rows may be chosen at once
/// @param rowHeight  a row's height in logical pixels, or zero to build every row
/// @param onResize   asked for a column's new width in pixels when a resizable
///                   column's grip is dragged, or null
/// @param attributes `id` and `class`, exactly as on the primitives
///
/// Read more: [Collections](https://goldberry.dev/docs/components/collections.html#table).
@Markup("table")
public record Table<T>(
        List<T> items,
        Function<T, String> identity,
        List<Column<T>> columns,
        @Nullable Sort sort,
        @Nullable Consumer<Sort> onSort,
        Set<String> selected,
        @Nullable Consumer<Set<String>> onSelect,
        Selection selection,
        double rowHeight,
        @Nullable BiConsumer<String, Double> onResize,
        Attributes attributes)
        implements Widget.Leaf, Styled, Paints, Attributed<Table<T>> {

    /// Written out so that the parameters taking null for a default can say so.
    public Table(
            @Nullable List<T> items,
            Function<T, String> identity,
            @Nullable List<Column<T>> columns,
            @Nullable Sort sort,
            @Nullable Consumer<Sort> onSort,
            @Nullable Set<String> selected,
            @Nullable Consumer<Set<String>> onSelect,
            @Nullable Selection selection,
            double rowHeight,
            @Nullable BiConsumer<String, Double> onResize,
            @Nullable Attributes attributes) {
        items = List.copyOf(items == null ? List.of() : items);
        columns = List.copyOf(columns == null ? List.of() : columns);
        Objects.requireNonNull(identity, "identity");
        selected = selected == null ? Set.of() : Set.copyOf(selected);
        selection = selection == null ? Selection.SINGLE : selection;
        attributes = attributes == null ? Attributes.NONE : attributes;
        this.items = items;
        this.identity = identity;
        this.columns = columns;
        this.sort = sort;
        this.onSort = onSort;
        this.selected = selected;
        this.onSelect = onSelect;
        this.selection = selection;
        this.rowHeight = rowHeight;
        this.onResize = onResize;
        this.attributes = attributes;
    }

    /// A table over `items` with `columns`, choosing one row at a time.
    public Table(List<T> items, Function<T, String> identity, List<Column<T>> columns) {
        this(items, identity, columns, null, null, Set.of(), null, Selection.SINGLE, 0, null, Attributes.NONE);
    }

    /// This table sorted by `sort`, and `onSort` told what a header click means.
    ///
    /// The callback is handed the sort the click **asks for** rather than the
    /// column it landed on: which way a second click on the same column goes is a
    /// rule about tables ([Sort#next]) and not something every application should
    /// have to restate.
    public Table<T> sorted(Sort sort, Consumer<Sort> onSort) {
        return new Table<>(
                items, identity, columns, sort, onSort, selected, onSelect, selection, rowHeight, onResize, attributes);
    }

    /// This table with `values` selected and `onSelect` told what was asked for.
    public Table<T> selected(Set<String> values, @Nullable Consumer<Set<String>> onSelect) {
        return new Table<>(
                items, identity, columns, sort, onSort, values, onSelect, selection, rowHeight, onResize, attributes);
    }

    /// The same, for the caller that holds one value.
    public Table<T> selected(@Nullable String value, @Nullable Consumer<@Nullable String> onSelect) {
        return selected(
                value == null ? Set.of() : Set.of(value),
                onSelect == null
                        ? null
                        : chosen -> onSelect.accept(
                                chosen.isEmpty() ? null : chosen.iterator().next()));
    }

    /// This table's resizable columns asking `listener` for a new width, in
    /// pixels, as their grips are dragged.
    public Table<T> resized(BiConsumer<String, Double> listener) {
        return new Table<>(
                items, identity, columns, sort, onSort, selected, onSelect, selection, rowHeight, listener, attributes);
    }

    /// This table with a different selection model.
    public Table<T> selection(Selection value) {
        return new Table<>(
                items, identity, columns, sort, onSort, selected, onSelect, value, rowHeight, onResize, attributes);
    }

    /// This table building only the rows its viewport can see — `list`'s
    /// virtualization, with `list`'s precondition: every row is this tall.
    ///
    /// The header is **not** part of the window and never was: it is outside the
    /// list entirely, so it is built on every frame and costs one row.
    public Table<T> virtualized(double height) {
        return new Table<>(
                items, identity, columns, sort, onSort, selected, onSelect, selection, height, onResize, attributes);
    }

    @Override
    public String cssType() {
        return "table";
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
    public List<Widget> children() {
        var parts = new ArrayList<Widget>(2);
        // The header and its rule in an affix, so a table on a page that scrolls
        // keeps its column names in view -- and, because an affix stays inside the
        // box it is in, gives them up when the table itself has gone.
        // At rest the affix is where the header was, so nothing moves.
        parts.add(new Affix(
                List.of(new TableHead(columns, sort, this::askForSort, this::askForWidth), new TableRule()),
                Edge.TOP,
                0,
                Attributes.NONE));
        var id = attributes.id();
        var rows = new ListView<>(
                items,
                identity,
                item -> new TableCells<>(item, columns),
                null,
                null,
                selected,
                onSelect,
                selection,
                rowHeight,
                false,
                id == null ? Attributes.NONE : Attributes.NONE.key(new ListBox.RowScope(id)));
        parts.add(rows);
        return List.copyOf(parts);
    }

    /// The line under the header — a **node**, the same answer `separator`
    /// gives: a box one pixel tall with a background.
    ///
    /// It is a node rather than a `border-bottom` on `table-head` because the
    /// header is 36 tall by its token, and a border on a box of a fixed size
    /// takes its room from inside it: the rule would sit inside the 36 rather
    /// than under it, and the header's text would move up half a pixel for a
    /// picture that is already right.
    record TableRule() implements Widget.Leaf, Styled, Paints {

        @Override
        public String cssType() {
            return "table-rule";
        }

        @Override
        public Set<String> classes() {
            return Set.of();
        }

        @Override
        public Box render(ComputedStyle style, List<Box> children, Context context) {
            return Box.of().style(style);
        }
    }

    /// Turns "this header was clicked" into "this is what the sort becomes".
    private void askForWidth(String column, double width) {
        if (onResize != null) {
            onResize.accept(column, width);
        }
    }

    private void askForSort(String column) {
        if (onSort != null) {
            onSort.accept(Sort.next(sort, column));
        }
    }

    @Override
    public Table<T> withAttributes(Attributes value) {
        return new Table<>(
                items, identity, columns, sort, onSort, selected, onSelect, selection, rowHeight, onResize, value);
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public Box render(ComputedStyle style, List<Box> boxes, Context context) {
        return Box.of().style(style).children(boxes.toArray(Box[]::new));
    }

    /// Builds a `table` from markup: a [Bound] over the `Table` a model's `bind=`
    /// value holds, since a cell factory is code a document cannot write.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        return new Bound(wiring.bound(node), Table.class, Attributes.of(node));
    }
}
