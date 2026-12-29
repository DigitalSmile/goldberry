package dev.goldberry.widgets.overlay.dialog;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.kdl.KdlNode;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// One button in a [Dialog]. The role determines order and cancellation.
/// Emphasis controls styling. At most one action accepts unconsumed Enter.
///
/// ```kdl
/// dialog title="Unsaved changes" {
///     action role="destructive" press="app.discard" "Discard"
///     action role="dismissive" press="app.stay" "Cancel"
///     action role="affirmative" press="app.save" "Save"
/// }
/// ```
///
/// [Overlays](https://goldberry.dev/docs/components/overlays.html#action)
///
/// @param label the button label
/// @param role the meaning of the action
/// @param emphasis visual prominence, independent of the keyboard default
/// @param defaultAction whether unconsumed Enter invokes this action
/// @param onPress the callback after closing, or null to close without a callback
/// @param attributes the id and classes applied to the button
@Markup("action")
public record DialogAction(
        String label,
        Role role,
        Emphasis emphasis,
        boolean defaultAction,
        @Nullable Runnable onPress,
        Attributes attributes)
        implements Widget.Leaf, Attributed<DialogAction> {

    /// What pressing a button means. The short constructors use the role's usual emphasis.
    public enum Role {
        /// Accept the proposal. The default action unless explicitly opted out.
        AFFIRMATIVE,
        /// Cancel, also used by Escape and the scrim unless the dialog has a close handler.
        DISMISSIVE,
        /// An auxiliary action such as Help.
        NEUTRAL,
        /// Discard or remove data. Uses danger styling and requires explicit opt-in to Enter.
        DESTRUCTIVE;

        /// Parses a markup role, defaulting to neutral when omitted.
        public static Role of(@Nullable String text) {
            if (text == null || text.isBlank()) {
                return NEUTRAL;
            }
            try {
                return valueOf(text.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "Expected affirmative, dismissive, destructive or neutral for dialog role, got " + text, e);
            }
        }

        private Emphasis emphasis() {
            return switch (this) {
                case AFFIRMATIVE -> Emphasis.PRIMARY;
                case NEUTRAL -> Emphasis.QUIET;
                case DISMISSIVE, DESTRUCTIVE -> Emphasis.SECONDARY;
            };
        }
    }

    /// How prominently an action appears in the bar.
    public enum Emphasis {
        /// A solid accent or danger button.
        PRIMARY,
        /// A regular button, outlined for destructive actions.
        SECONDARY,
        /// A button without a resting fill.
        QUIET
    }

    /// Creates an action with independent visual and keyboard choices.
    public DialogAction {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(emphasis, "emphasis");
        attributes = Objects.requireNonNullElse(attributes, Attributes.NONE);
    }

    /// Uses the role defaults. Only affirmative actions accept Enter.
    public DialogAction(
            String label, @Nullable Role role, @Nullable Runnable onPress, @Nullable Attributes attributes) {
        this(
                label,
                Objects.requireNonNullElse(role, Role.NEUTRAL),
                Objects.requireNonNullElse(role, Role.NEUTRAL).emphasis(),
                role == Role.AFFIRMATIVE,
                onPress,
                Objects.requireNonNullElse(attributes, Attributes.NONE));
    }

    /// Uses the role defaults and no additional attributes.
    public DialogAction(String label, Role role, Runnable onPress) {
        this(label, role, onPress, Attributes.NONE);
    }

    /// Creates an action with explicit emphasis and Enter behavior.
    public DialogAction(String label, Role role, Emphasis emphasis, boolean defaultAction, Runnable onPress) {
        this(label, role, emphasis, defaultAction, onPress, Attributes.NONE);
    }

    @Override
    public DialogAction withAttributes(Attributes value) {
        return new DialogAction(label, role, emphasis, defaultAction, onPress, value);
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    /// Reads an `action` node, using role defaults for omitted choices.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        var role = Role.of(node.stringProperty("role"));
        var emphasis = node.stringProperty("emphasis");
        var enter = node.flagProperty("default");
        if (enter == null && node.properties().containsKey("default")) {
            throw new IllegalArgumentException("An action default must be #true or #false");
        }
        return new DialogAction(
                Wiring.label(node),
                role,
                emphasis == null
                        ? role.emphasis()
                        : Emphasis.valueOf(emphasis.trim().toUpperCase(Locale.ROOT)),
                enter == null ? role == Role.AFFIRMATIVE : enter,
                wiring.action(node, "press"),
                Attributes.of(node));
    }
}
