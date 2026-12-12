package dev.goldberry.widgets.controls.select;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.bind.Observable;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.attr.Bindable;
import dev.goldberry.widgets.controls.option.Option;
import dev.goldberry.widgets.controls.option.Suggested;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// A closed control that shows the chosen value and opens a list of choices in
/// a window of its own, so it is never clipped by the card it sits in.
///
/// ```kdl
/// select bind="app.theme" change="pickTheme" placeholder="Choose a theme" {
///     option value="nord-dark"  "Nord Dark"
///     option value="nord-light" "Nord Light"
/// }
/// select multiple=#true bind="prefs.tongues" change="prefs.toggle-tongue" { ... }
/// select autocomplete=#true free=#true query="places.search" options="places.matches" \
///        bind="places.chosen" change="places.choose"
/// ```
///
/// ```java
/// Select.of(model.theme(), model::pickTheme,
///         new Option("nord-dark", "Nord Dark"),
///         new Option("nord-light", "Nord Light"))
///     .placeholder("Choose a theme")
/// ```
///
/// `value=` is the written selection and `bind=` the value to follow; `change=`
/// is told the value chosen, or toggled when `multiple`. `placeholder=` is read
/// when nothing is selected. `multiple=#true` makes the selection a set drawn as
/// chips, `autocomplete=#true` makes the closed control a field you type in,
/// `query=` is told the typed text, `free=#true` accepts a typed value no option
/// offers, and `options=` names a bound list of options that replaces the
/// written ones. A tree-shaped popup is Java only, through [#tree].
///
/// ## It is `segmented`'s model with a popup instead of a bar
///
/// The value, the options, `change` and the exactly-one invariant are
/// [dev.goldberry.widgets.controls.segmented.Segmented]'s exactly, down to the
/// widget the options are — [Option], which the two controls share. What differs
/// is where the choices are: a bar shows all of them and this shows one, so the
/// rest have to be *somewhere*, and that somewhere is a platform window, so the
/// list escapes the window's bounds.
///
/// ## What it is made of
///
/// ```
/// select                 this node. Stateful, styles nothing, holds whether the list is open
/// └── select-field       the closed control: focusable, takes the click and the keys
///     ├── select-value   the chosen label, or the placeholder
///     └── select-chevron the mark saying there is a list under this
///
/// select-list            in a popup window of its own, when open
/// └── option × n         the same widget a `segmented` puts in a bar
/// ```
///
/// Stateful and unstyled for the reason
/// [dev.goldberry.widgets.core.scroll.Scroll] gives: a
/// stateful widget that also carried the CSS type would put two `select` nodes
/// in the cascade, one inside the other, and every rule would apply twice.
///
/// ## Controlled, like every other value in this toolkit
///
/// It **reads** its value through `bind` and reports what the user asked for
/// through `change`; it sets nothing, because data flows down and events flow
/// up. A select whose handler does nothing opens, closes and never changes its
/// label — which is the visible form of "the state did not change".
///
/// ## Opening one needs a window, and this has one
///
/// `menu` cannot open itself: opening needs a `Host`, and a widget is a value
/// rebuilt every frame. That reasoning holds and the conclusion does not
/// transfer, because opening a menu is something an *application* does and
/// opening a select is something the *control* does — a user who clicks a
/// dropdown has not asked the application anything. So the host arrives through
/// [dev.goldberry.widget.BuildContext#host()], the widget still holds nothing,
/// and a `select` built with no window behind it — a golden image, a layout
/// preview — draws its closed form and refuses to open.
///
/// Read more: [Choices](https://goldberry.dev/docs/components/choices.html#select).
///
/// @param value       the option selected when nothing is bound; ignored when
///                    `source` is set
/// @param children    the options, as written. Non-[Option] children are kept and
///                    shown in the list, so a heading between two groups survives
/// @param source      `bind=` — read-only, so this control cannot write to the
///                    model even by accident
/// @param onChange    what to tell the application, given the picked value
/// @param placeholder what the field shows when it has no selected label or
///                    accepted free text. Defaults to an empty string
/// @param multiple    `multiple=#true` — the selection is a *set*, drawn as
///                    chips in the closed control. See [#resolvedAll()]
/// @param autocomplete `autocomplete=#true` — the closed control becomes an
///                    editable `text-input` and typing raises [#onQuery]
/// @param free        whether a typed value the options do not offer is kept.
///                    False refuses it and restores the last committed one, which
///                    is the default: a combobox is a *set* of values
/// @param onQuery     what was typed, for the application to filter on. Filtering
///                    is deliberately not this control's — see [#onQuery]
/// @param tree        the roots of a tree-shaped popup — a
///                    [dev.goldberry.widgets.panel.tree.Tree]
///                    over these roots instead of a flat option list, or empty
/// @param disabled    whether the whole control refuses to open
/// @param attributes  `id` and `class`, exactly as on the primitives
@Markup("select")
public record Select(
        @Nullable String value,
        List<Widget> children,
        @Nullable Observable<?> source,
        @Nullable Consumer<String> onChange,
        String placeholder,
        boolean multiple,
        boolean autocomplete,
        boolean free,
        @Nullable Consumer<String> onQuery,
        List<dev.goldberry.widgets.panel.tree.TreeNode> tree,
        boolean disabled,
        Attributes attributes)
        implements Widget.Stateful, Attributed<Select>, Bindable<Select> {

    /// The canonical constructor, written out because `children`, `placeholder`, `tree` and `attributes`
    /// take null for a default.
    public Select(
            @Nullable String value,
            @Nullable List<Widget> children,
            @Nullable Observable<?> source,
            @Nullable Consumer<String> onChange,
            @Nullable String placeholder,
            boolean multiple,
            boolean autocomplete,
            boolean free,
            @Nullable Consumer<String> onQuery,
            @Nullable List<dev.goldberry.widgets.panel.tree.TreeNode> tree,
            boolean disabled,
            @Nullable Attributes attributes) {
        tree = List.copyOf(tree == null ? List.<dev.goldberry.widgets.panel.tree.TreeNode>of() : tree);
        children = List.copyOf(children == null ? List.of() : children);
        placeholder = placeholder == null ? "" : placeholder;
        attributes = attributes == null ? Attributes.NONE : attributes;
        this.value = value;
        this.children = children;
        this.source = source;
        this.onChange = onChange;
        this.placeholder = placeholder;
        this.multiple = multiple;
        this.autocomplete = autocomplete;
        this.free = free;
        this.onQuery = onQuery;
        this.tree = tree;
        this.disabled = disabled;
        this.attributes = attributes;
    }

    /// A select with a value and a handler, unbound — the Java spelling of
    /// `select value="…" change="…"`.
    public Select(@Nullable String value, Consumer<String> onChange, Option... options) {
        this(value, List.of(options), null, onChange, "", false, false, false, null, List.of(), false, Attributes.NONE);
    }

    /// A select that is not wired yet — what a layout preview builds.
    public Select(Option... options) {
        this(null, List.of(options), null, null, "", false, false, false, null, List.of(), false, Attributes.NONE);
    }

    /// A select that follows a property. The Java spelling of `bind=`.
    ///
    /// @param source read-only by construction: the control never writes the value it shows
    public static Select of(Observable<?> source, Consumer<String> onChange, Option... options) {
        return new Select(
                null,
                List.of(options),
                Objects.requireNonNull(source, "source"),
                onChange,
                "",
                false,
                false,
                false,
                null,
                List.of(),
                false,
                Attributes.NONE);
    }

    /// This select with the text its closed form reads when nothing is chosen.
    public Select placeholder(String value) {
        return new Select(
                this.value,
                children,
                source,
                onChange,
                value,
                multiple,
                autocomplete,
                free,
                onQuery,
                tree,
                disabled,
                attributes);
    }

    /// This select, disabled or not.
    public Select disabled(boolean value) {
        return new Select(
                this.value,
                children,
                source,
                onChange,
                placeholder,
                multiple,
                autocomplete,
                free,
                onQuery,
                tree,
                value,
                attributes);
    }

    /// Which option is selected **right now** — the bound value, or [#value()].
    ///
    /// Compared by `toString` for `segmented`'s reason: a property holding an
    /// enum, an `Integer` or a `String` all work against the strings a document
    /// wrote. A null, or a value no option carries, selects nothing rather than
    /// the first one — a control that guessed would report a value the user never
    /// picked, and this one would then show it as though they had.
    public @Nullable String resolved() {
        if (source == null) {
            return value;
        }
        var current = source.get();
        return current == null ? null : String.valueOf(current);
    }

    /// This select taking more than one value — the Java spelling of `multiple=#true`.
    public Select multiple(boolean value) {
        return new Select(
                this.value,
                children,
                source,
                onChange,
                placeholder,
                value,
                autocomplete,
                free,
                onQuery,
                tree,
                disabled,
                attributes);
    }

    /// This select with an editable closed control — the Java spelling of
    /// `autocomplete=#true`.
    ///
    /// ## Filtering is the application's
    ///
    /// The control raises what was typed through `query` and renders **whatever
    /// options it is handed back**; it filters nothing itself. A remote-backed
    /// autocomplete is then the same widget with a slower model, and nothing in
    /// the toolkit has to guess what "matches" means for a street address or a
    /// species name.
    ///
    /// So an application answers `query` by rebuilding this select with the
    /// options it wants offered — the same round trip `change` already makes, and
    /// the same one a free-text
    /// [dev.goldberry.widgets.form.textinput.TextInput#suggesting]
    /// makes.
    ///
    /// @param onQuery told what was typed, or null for a control nobody filters
    public Select autocomplete(Consumer<String> onQuery) {
        return new Select(
                value,
                children,
                source,
                onChange,
                placeholder,
                multiple,
                true,
                free,
                onQuery,
                tree,
                disabled,
                attributes);
    }

    /// This select keeping a typed value its options do not offer.
    ///
    /// By default, leaving the field restores the committed value when no
    /// option matches. An exact match for a disabled option's label or value
    /// always restores the committed value, even with `free=#true`.
    public Select free(boolean value) {
        return new Select(
                this.value,
                children,
                source,
                onChange,
                placeholder,
                multiple,
                autocomplete,
                value,
                onQuery,
                tree,
                disabled,
                attributes);
    }

    /// This select opening a **tree** instead of a flat list. Java only: a
    /// tree's model is nodes with suppliers under them, which a document has no
    /// way to write.
    ///
    /// The popup is a `tree` over these roots and a selection is a node. The
    /// closed control is unchanged: it still shows a label and a chevron, and
    /// still reports through `change`.
    ///
    /// Selection is **leaf-only** by default, because "Europe" is usually a
    /// heading and not an answer. A parent row is still navigable and openable;
    /// it is simply not a value.
    public Select tree(List<dev.goldberry.widgets.panel.tree.TreeNode> roots) {
        return new Select(
                value,
                children,
                source,
                onChange,
                placeholder,
                multiple,
                autocomplete,
                free,
                onQuery,
                roots,
                disabled,
                attributes);
    }

    /// Whether this select's popup is a tree.
    public boolean isTree() {
        return !tree.isEmpty();
    }

    /// The label of the node [#resolved()] names, searched depth-first — what the
    /// closed control reads when the popup is a tree.
    ///
    /// A tree's rows are not [Option]s, so [#selected()] cannot answer for one:
    /// the model is a different shape and the label has to be found in it.
    public @Nullable String treeLabel() {
        var current = resolved();
        return current == null ? null : labelIn(tree, current);
    }

    private static @Nullable String labelIn(List<dev.goldberry.widgets.panel.tree.TreeNode> nodes, String id) {
        for (var node : nodes) {
            if (node.id().equals(id)) {
                return node.label();
            }
            var found = labelIn(node.children(), id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /// Every value selected right now, in the order the options were written.
    ///
    /// [#resolved()]'s rule, applied to a set: a bound `Collection` becomes the
    /// strings its elements stringify to, and anything else becomes one value —
    /// so a property that starts as a single value and becomes a list, or the
    /// other way round, does not have to be a different kind of binding. A null
    /// is nothing selected rather than one null selected.
    ///
    /// Ordered by the **options** and not by the model, so removing a chip and
    /// putting the value back does not move it to the end of the row. Duplicates
    /// in the model collapse, because two chips saying the same word are two
    /// affordances doing one thing.
    public List<String> resolvedAll() {
        var wanted = boundValues();
        if (wanted.isEmpty()) {
            return List.of();
        }
        var out = LinkedHashSet.<String>newLinkedHashSet(wanted.size());
        for (var option : options()) {
            if (wanted.contains(option.value())) {
                out.add(option.value());
            }
        }
        return List.copyOf(out);
    }

    /// The values the model names, before the options have had a say — unordered
    /// and possibly naming options this select does not offer.
    private Set<String> boundValues() {
        if (source == null) {
            return value == null || value.isEmpty() ? Set.of() : Set.of(value);
        }
        return switch (source.get()) {
            case null -> Set.of();
            case Collection<?> many -> {
                var set = HashSet.<String>newHashSet(many.size());
                for (var element : many) {
                    if (element != null) {
                        set.add(String.valueOf(element));
                    }
                }
                yield set;
            }
            case Object one -> Set.of(String.valueOf(one));
        };
    }

    /// The values to mark and focus in the popup.
    Set<String> selectedValues() {
        if (multiple) {
            return boundValues();
        }
        var current = resolved();
        return current == null ? Set.of() : Set.of(current);
    }

    /// The options [#resolvedAll()] names, as options.
    public List<Option> selectedOptions() {
        var chosen = boundValues();
        var out = new ArrayList<Option>(chosen.size());
        for (var option : options()) {
            if (chosen.contains(option.value())) {
                out.add(option);
            }
        }
        return List.copyOf(out);
    }

    /// The options this select offers, in the order they were written.
    public List<Option> options() {
        var out = new ArrayList<Option>(children.size());
        for (var child : children) {
            if (child instanceof Option option) {
                out.add(option);
            }
        }
        return List.copyOf(out);
    }

    /// The option [#resolved()] names, or null when nothing is selected.
    public @Nullable Option selected() {
        var current = resolved();
        if (current == null) {
            return null;
        }
        for (var option : options()) {
            if (option.value().equals(current)) {
                return option;
            }
        }
        return null;
    }

    /// The selected label, an unmatched free-text value, or the placeholder.
    public String label() {
        return labelOr(placeholder);
    }

    /// The editor supplies an empty fallback because it draws its own placeholder.
    String labelOr(String fallback) {
        if (isTree()) {
            var found = treeLabel();
            return found == null ? fallback : found;
        }
        var option = selected();
        if (option != null) {
            return option.label();
        }
        var custom = autocomplete && free ? resolved() : null;
        return custom == null || custom.isEmpty() ? fallback : custom;
    }

    @Override
    public Select bound(Observable<?> source) {
        return new Select(
                value,
                children,
                source,
                onChange,
                placeholder,
                multiple,
                autocomplete,
                free,
                onQuery,
                tree,
                disabled,
                attributes);
    }

    @Override
    public Select withAttributes(Attributes attributes) {
        return new Select(
                value,
                children,
                source,
                onChange,
                placeholder,
                multiple,
                autocomplete,
                free,
                onQuery,
                tree,
                disabled,
                attributes);
    }

    @Override
    public @Nullable Observable<?> binding() {
        return source;
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public State<?> createState() {
        return new SelectState();
    }

    /// Builds a `select` from markup.
    ///
    /// The same valued action `segmented` and `radio-group` take: a set's handler
    /// is useless without the value picked.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        var select = control(node, children, wiring);
        // `options=` names a bound list that replaces the written options each
        // time it changes -- what an autocomplete's `query` is answered with.
        var options = node.stringProperty("options");
        return options == null
                ? select
                : new Suggested(wiring.bindings().resolve(options), select, Select::withOptions);
    }

    /// This control offering `options` in place of the options it was written with.
    public Select withOptions(List<Option> options) {
        var next = new ArrayList<Widget>(children.size());
        for (var child : children) {
            if (!(child instanceof Option)) {
                next.add(child);
            }
        }
        next.addAll(options);
        return new Select(
                value,
                next,
                source,
                onChange,
                placeholder,
                multiple,
                autocomplete,
                free,
                onQuery,
                tree,
                disabled,
                attributes);
    }

    private static Select control(KdlNode node, List<Widget> children, Wiring wiring) {
        return new Select(
                node.stringProperty("value"),
                children,
                wiring.bound(node),
                wiring.valued(node, "change"),
                node.stringProperty("placeholder"),
                node.booleanProperty("multiple"),
                node.booleanProperty("autocomplete"),
                node.booleanProperty("free"),
                wiring.valued(node, "query"),
                // Not from markup: a tree's model is nodes with suppliers under
                // them, which is a shape KDL has no way to write -- it is the
                // application's.
                List.of(),
                Wiring.disabled(node),
                Attributes.of(node));
    }
}
