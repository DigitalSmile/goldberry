package dev.goldberry.widgets.form.textinput;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.bind.Observable;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.log.Logs;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.attr.Bindable;
import dev.goldberry.widgets.controls.option.Suggested;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// A single-line text field: a caret, a selection, a clipboard, undo, a
/// placeholder, a maximum length, password masking, input filters and
/// autocomplete.
///
/// ```kdl
/// field label="Name" required=#true {
///     text-input bind="user.name" placeholder="Jane Doe" max-length=64
/// }
/// text-input password=#true placeholder="Password"
/// text-input filter="digits" placeholder="Port"
/// ```
///
/// ```java
/// TextInput.of(model.name(), model::rename).placeholder("Jane Doe")
/// ```
///
/// ## What it is made of
///
/// ```
/// text-input          this node. Stateful, styles nothing, holds the text
/// └── text-input      [TextField] — the styled node: clips, focuses, takes the keys
///     ├── text-selection  the highlight, behind the text
///     ├── text-value      the text, or the placeholder
///     └── text-caret      the insertion point
/// ```
///
/// Stateful and unstyled for `scroll`'s reason: a stateful widget that also
/// carried the CSS type would put two `text-input` nodes in the cascade, one
/// inside the other, and every rule would apply twice.
///
/// ## The field holds the text, and the model is told
///
/// The editing state lives in the element, not in the application's model, which
/// is the opposite of what `checkbox` and `select` do — and it has to be. A
/// checkbox's whole state is one bit that the model can hold; a field's includes
/// a caret, a selection and an undo stack, and a model that held those would have
/// to be told about every keystroke to keep them right. So the field owns the
/// edit and **reports** each new value through `change`: data flows down and
/// events flow up.
///
/// A `bind=` value therefore behaves as the *initial* text and as an override: a
/// value arriving that differs from what the field holds is somebody else's and
/// takes the field, and one that matches is the echo of the user's own keystroke
/// and is ignored. Without that test every `change` handler that wrote back to
/// its model would reset the caret to the end on every letter.
///
/// ## What is here
///
/// Caret, selection by mouse and keyboard with word operations, clipboard,
/// undo/redo, placeholder, maximum length, `password` masking with no
/// clipboard-out, input filters, and an input method's composition drawn
/// underlined at the caret until the user accepts it. Bidirectional text is
/// shaped and selected in visual order. Arrow motion follows the field's
/// resolved direction.
///
/// Read more: [Fields and forms](https://goldberry.dev/docs/components/forms.html#text-input).
///
/// @param value       the text when nothing is bound
/// @param source      the `bind=` value, or null
/// @param onChange    told the new text after every change the user makes
/// @param placeholder what to draw when the field is empty
/// @param maxLength   the most characters it will hold, or -1 for no limit
/// @param password    whether it masks what it holds and refuses to copy it out
/// @param readOnly    whether it takes focus and a caret but no edits
/// @param filter      what it will accept — see [TextFilter]
/// @param suggestions autocomplete: what to offer under the field **right
///                    now**, or empty for an ordinary field. See [#suggestions]
/// @param disabled    whether it refuses focus and matches `:disabled`
/// @param attributes  the `id`, classes and key the document wrote
@Markup("text-input")
public record TextInput(
        String value,
        @Nullable Observable<?> source,
        @Nullable Consumer<String> onChange,
        String placeholder,
        int maxLength,
        boolean password,
        boolean readOnly,
        TextFilter filter,
        java.util.List<dev.goldberry.widgets.controls.option.Option> suggestions,
        boolean disabled,
        Attributes attributes)
        implements Widget.Stateful, Attributed<TextInput>, Bindable<TextInput> {

    private static final org.slf4j.Logger LOG = Logs.of(TextInput.class);

    /// What [#maxLength] means when there is no limit.
    public static final int UNLIMITED = -1;

    /// The canonical constructor, written out because `value`, `placeholder`, `filter`, `suggestions`
    /// and `attributes` take null for a default.
    public TextInput(
            @Nullable String value,
            @Nullable Observable<?> source,
            @Nullable Consumer<String> onChange,
            @Nullable String placeholder,
            int maxLength,
            boolean password,
            boolean readOnly,
            @Nullable TextFilter filter,
            java.util.@Nullable List<dev.goldberry.widgets.controls.option.Option> suggestions,
            boolean disabled,
            @Nullable Attributes attributes) {
        suggestions = java.util.List.copyOf(
                suggestions == null ? java.util.List.<dev.goldberry.widgets.controls.option.Option>of() : suggestions);
        value = value == null ? "" : value;
        placeholder = placeholder == null ? "" : placeholder;
        filter = filter == null ? TextFilter.NONE : filter;
        attributes = attributes == null ? Attributes.NONE : attributes;
        if (maxLength < UNLIMITED) {
            throw new IllegalArgumentException("a maximum length is a count of characters or " + UNLIMITED
                    + " for no limit, and " + maxLength + " is neither");
        }
        this.value = value;
        this.source = source;
        this.onChange = onChange;
        this.placeholder = placeholder;
        this.maxLength = maxLength;
        this.password = password;
        this.readOnly = readOnly;
        this.filter = filter;
        this.suggestions = suggestions;
        this.disabled = disabled;
        this.attributes = attributes;
    }

    /// An empty field.
    public TextInput() {
        this("", null, null, "", UNLIMITED, false, false, TextFilter.NONE, java.util.List.of(), false, Attributes.NONE);
    }

    /// A field holding `value`, reporting every change.
    public TextInput(String value, Consumer<String> onChange) {
        this(
                value,
                null,
                onChange,
                "",
                UNLIMITED,
                false,
                false,
                TextFilter.NONE,
                java.util.List.of(),
                false,
                Attributes.NONE);
    }

    /// A field following a property. The Java spelling of `bind=`.
    ///
    /// @param source read-only by construction, so the field cannot write to the
    ///               model even by accident
    public static TextInput of(Observable<?> source, Consumer<String> onChange) {
        return new TextInput(
                "",
                Objects.requireNonNull(source, "source"),
                onChange,
                "",
                UNLIMITED,
                false,
                false,
                TextFilter.NONE,
                java.util.List.of(),
                false,
                Attributes.NONE);
    }

    /// This field with `text` shown when it is empty.
    public TextInput placeholder(String text) {
        return new TextInput(
                value,
                source,
                onChange,
                text,
                maxLength,
                password,
                readOnly,
                filter,
                suggestions,
                disabled,
                attributes);
    }

    /// This field holding at most `characters`, or [#UNLIMITED].
    public TextInput maxLength(int characters) {
        return new TextInput(
                value,
                source,
                onChange,
                placeholder,
                characters,
                password,
                readOnly,
                filter,
                suggestions,
                disabled,
                attributes);
    }

    /// This field masked, and refusing to copy its contents out.
    public TextInput password(boolean masked) {
        return new TextInput(
                value,
                source,
                onChange,
                placeholder,
                maxLength,
                masked,
                readOnly,
                filter,
                suggestions,
                disabled,
                attributes);
    }

    /// This field taking a caret and a selection but no edits.
    ///
    /// **Not the same as disabled.** A read-only field is still focusable, still
    /// selectable and still copyable, which is what a value somebody needs to read
    /// off the screen has to be; a disabled one is out of the tab order and out of
    /// the conversation.
    public TextInput readOnly(boolean value) {
        return new TextInput(
                this.value,
                source,
                onChange,
                placeholder,
                maxLength,
                password,
                value,
                filter,
                suggestions,
                disabled,
                attributes);
    }

    /// This field accepting only what `filter` allows.
    public TextInput filter(TextFilter value) {
        return new TextInput(
                this.value,
                source,
                onChange,
                placeholder,
                maxLength,
                password,
                readOnly,
                value,
                suggestions,
                disabled,
                attributes);
    }

    /// This field, disabled or not.
    public TextInput disabled(boolean value) {
        return new TextInput(
                this.value,
                source,
                onChange,
                placeholder,
                maxLength,
                password,
                readOnly,
                filter,
                suggestions,
                value,
                attributes);
    }

    /// What this field starts from — the bound value, or [#value()].
    ///
    /// The binding wins, and a binding that answers null is an empty field rather
    /// than a fall back to the literal: a bound field showing a stale literal
    /// because the model has not loaded yet is worse than one showing nothing.
    public String resolved() {
        if (source == null) {
            return value;
        }
        var current = source.get();
        return current == null ? "" : String.valueOf(current);
    }

    /// Tells the application what the field now holds.
    void report(String text) {
        if (onChange != null) {
            onChange.accept(text);
        }
    }

    @Override
    public TextInput bound(Observable<?> value) {
        return new TextInput(
                this.value,
                value,
                onChange,
                placeholder,
                maxLength,
                password,
                readOnly,
                filter,
                suggestions,
                disabled,
                attributes);
    }

    @Override
    public TextInput withAttributes(Attributes value) {
        return new TextInput(
                this.value,
                source,
                onChange,
                placeholder,
                maxLength,
                password,
                readOnly,
                filter,
                suggestions,
                disabled,
                value);
    }

    /// This field offering `options` under itself — autocomplete.
    ///
    /// ## The field's text is never rewritten without the user choosing
    ///
    /// That falls out of this shape rather than being enforced anywhere: the
    /// widget reports what was typed through `change` and offers back whatever
    /// it is handed, and choosing a suggestion reports *that* through the same
    /// `change`. Nothing here sets anything — so a handler that ignores a
    /// suggestion leaves the field exactly as the user typed it, which is the
    /// visible form of "the model did not change".
    ///
    /// **Filtering is the application's**, for the reason a combobox's is: a
    /// remote-backed autocomplete is then the same widget with a slower
    /// model, and nothing in the toolkit has to guess what "matches" means for a
    /// street address or a species name.
    ///
    /// Empty is an ordinary field with nothing under it, which is what every
    /// field that has never called this is.
    public TextInput suggesting(java.util.List<dev.goldberry.widgets.controls.option.Option> options) {
        return new TextInput(
                value,
                source,
                onChange,
                placeholder,
                maxLength,
                password,
                readOnly,
                filter,
                options,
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
        return new TextInputState();
    }

    /// Builds a `text-input` from markup.
    ///
    /// The `change` action takes the new text, which is the valued form
    /// `segmented` and `select` already use: a field's handler is useless without
    /// what was typed.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        var field = field(node, wiring);
        // `suggestions=` names the value the application's answer to `change`
        // lands in, which is the channel the comment below says a document did
        // not have.
        var suggestions = node.stringProperty("suggestions");
        return suggestions == null
                ? field
                : new Suggested(wiring.bindings().resolve(suggestions), field, TextInput::suggesting);
    }

    private static TextInput field(KdlNode node, Wiring wiring) {
        return new TextInput(
                node.stringProperty("value"),
                wiring.bound(node),
                wiring.valued(node, "change"),
                node.stringProperty("placeholder"),
                length(node),
                node.booleanProperty("password"),
                node.booleanProperty("read-only"),
                filter(node),
                // Not from markup, and deliberately. The *application* supplies
                // the list: the widget raises the query and the application
                // answers it, so the suggestions arrive by rebuilding this widget
                // with new ones in answer to `change`, which is a channel a
                // document does not have -- unless it names where the answer
                // lands, with `suggestions=`.
                java.util.List.of(),
                Wiring.disabled(node),
                Attributes.of(node));
    }

    private static int length(KdlNode node) {
        var declared = (int) node.numberProperty("max-length", UNLIMITED);
        // Zero is not a length a document means: a field that can hold nothing is
        // a field nobody wrote on purpose, and reading it as "no limit" is the
        // reading that leaves the document working.
        return declared <= 0 ? UNLIMITED : declared;
    }

    private static TextFilter filter(KdlNode node) {
        var name = node.stringProperty("filter");
        if (name == null || name.isEmpty()) {
            return TextFilter.NONE;
        }
        var filter = TextFilter.named(name);
        if (filter == null) {
            // Logged rather than thrown, exactly as an accelerator that does not
            // parse is: it is a typo already visible in the markup, and a field
            // that refused every keystroke is a worse way to find out about it.
            LOG.warn(
                    "text-input filter=\"{}\" names no filter this toolkit has;" + " the field will accept anything",
                    name);
            return TextFilter.NONE;
        }
        return filter;
    }
}
