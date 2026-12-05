package dev.goldberry.widgets.nav.steps;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.input.handler.Handles;
import dev.goldberry.input.key.Key;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;
import dev.goldberry.widgets.nav.steps.parts.StepBody;
import dev.goldberry.widgets.nav.steps.parts.StepMarker;

/// One entry of a [Steps] — a label, an optional description, and the two things
/// only the application can say about it.
///
/// ```kdl
/// step "Account" description="Who you are"
/// step error=#true "Payment"
/// step reachable=#true "Review"
/// step complete=#false "Grafana" description="Not signed in"
/// ```
///
/// ## What a document writes and what the list writes
///
/// A document writes `error`, `reachable` and `complete`; the list writes the
/// index, the count and the [StepState] on every build, and a document cannot.
/// That is
/// [dev.goldberry.widgets.nav.breadcrumbs.Crumb]'s
/// arrangement, and it is what keeps "one step is current" an invariant rather
/// than a hope.
///
/// A step is focusable and pressable only when the list handed it a handler —
/// which it does when it is `clickable` and the step is `reachable`. A step
/// with no handler is a picture: it takes no focus, because a row of Tab stops
/// that do nothing is worse than none.
///
/// ## Mirrored to `:checked`, and the state is a class
///
/// The current step is `:checked`, which is the pseudo-class every "one of the
/// set is the one" in this catalog uses. The five states are also classes —
/// `step.done`, `step.current`, `step.upcoming`, `step.incomplete`,
/// `step.error` — because a stylesheet wants to colour all of them and
/// `:checked` names one.
///
/// Read more: [Navigation](https://goldberry.dev/docs/components/navigation.html#step).
///
/// @param label       the step's name
/// @param description an optional second line, in `caption`
/// @param error       whether the application says this step failed
/// @param reachable   whether the application says a press may go here
/// @param complete    whether the application says this step is done; null
///                    leaves it to the position, so a step before the current
///                    one is done
/// @param index       supplied by [Steps] on every build; not an attribute
/// @param count       supplied by [Steps]; how many steps the list holds
/// @param state       supplied by [Steps]
/// @param onPress     supplied by [Steps] when this step may be pressed
/// @param attributes  `id` and `class`, exactly as on every other widget
@Markup("step")
public record Step(
        String label,
        @Nullable String description,
        boolean error,
        boolean reachable,
        @Nullable Boolean complete,
        int index,
        int count,
        StepState state,
        @Nullable Runnable onPress,
        Attributes attributes)
        implements Widget.Leaf, Styled, Paints, Handles, Attributed<Step>, Semantics {

    /// Written out so that the parameters taking null for a default can say so.
    public Step(
            String label,
            @Nullable String description,
            boolean error,
            boolean reachable,
            @Nullable Boolean complete,
            int index,
            int count,
            @Nullable StepState state,
            @Nullable Runnable onPress,
            @Nullable Attributes attributes) {
        Objects.requireNonNull(label, "label");
        if (label.isEmpty()) {
            throw new IllegalArgumentException(
                    "a step needs a label: a list of steps is read as a sequence, and a step with no"
                            + " word in it is a numbered circle nobody can name");
        }
        state = state == null ? StepState.UPCOMING : state;
        attributes = attributes == null ? Attributes.NONE : attributes;
        this.label = label;
        this.description = description;
        this.error = error;
        this.reachable = reachable;
        this.complete = complete;
        this.index = index;
        this.count = count;
        this.state = state;
        this.onPress = onPress;
        this.attributes = attributes;
    }

    /// A step with a name.
    public Step(String label) {
        this(label, null, false, false, null, 0, 0, StepState.UPCOMING, null, Attributes.NONE);
    }

    /// A step with a name and a second line.
    public Step(String label, @Nullable String description) {
        this(label, description, false, false, null, 0, 0, StepState.UPCOMING, null, Attributes.NONE);
    }

    /// This step, failed.
    public Step error(boolean value) {
        return new Step(label, description, value, reachable, complete, index, count, state, onPress, attributes);
    }

    /// This step, one the application allows a press to reach.
    public Step reachable(boolean value) {
        return new Step(label, description, error, value, complete, index, count, state, onPress, attributes);
    }

    /// This step, done or not done whatever the position says — or, given
    /// null, done exactly when it comes before the current one.
    ///
    /// A step that was passed and is not done is [StepState#INCOMPLETE]: a
    /// form skipped, an account not signed in. A step after the current one
    /// that says it is done is [StepState#DONE], which is what going back to
    /// an earlier page looks like.
    public Step complete(@Nullable Boolean value) {
        return new Step(label, description, error, reachable, value, index, count, state, onPress, attributes);
    }

    /// Used by [Steps] to tell a step where it stands.
    Step at(int position, int total, StepState where, @Nullable Runnable press) {
        return new Step(label, description, error, reachable, complete, position, total, where, press, attributes);
    }

    @Override
    public Step withAttributes(Attributes value) {
        return new Step(label, description, error, reachable, complete, index, count, state, onPress, value);
    }

    @Override
    public String cssType() {
        return "step";
    }

    @Override
    public @Nullable String id() {
        return attributes.id();
    }

    /// The document's classes plus the state's word.
    @Override
    public Set<String> classes() {
        var classes = new HashSet<>(attributes.classes());
        classes.add(state.word());
        return Set.copyOf(classes);
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public boolean isChecked() {
        return state == StepState.CURRENT;
    }

    @Override
    public boolean isFocusable() {
        return onPress != null;
    }

    @Override
    public List<Widget> children() {
        return List.of(new StepMarker(index, state), new StepBody(label, description));
    }

    @Override
    public void onPointer(PointerEvent event) {
        if (event.kind() == PointerEvent.Kind.CLICKED) {
            if (onPress != null) {
                onPress.run();
                event.consume();
            }
        }
    }

    /// `Space` and `Enter`, which is the rule for everything you press.
    @Override
    public void onKey(KeyEvent event) {
        if (event.kind() != KeyEvent.Kind.PRESSED
                || event.isRepeat()
                || !event.modifiers().none()
                || onPress == null) {
            return;
        }
        if (event.key() == Key.SPACE || event.key() == Key.ENTER) {
            onPress.run();
            event.consume();
        }
    }

    @Override
    public Box render(ComputedStyle style, List<Box> children, Context context) {
        return Box.of().style(style).children(children.toArray(Box[]::new));
    }

    /// [Role#ROW] — one item of a list. A step that can be pressed is still an
    /// item first: what the press does is go *to* it.
    @Override
    public Role role() {
        return Role.ROW;
    }

    /// The state is in each item's accessible name, since colour alone cannot
    /// carry `error`. So the name is `Payment, step 2 of 4, current`.
    @Override
    public String accessibleName() {
        return label + ", step " + (index + 1) + " of " + count + ", " + state.word();
    }

    /// Builds a `step` from markup.
    ///
    /// No index, no count, no state — the list writes those. `complete`
    /// written as neither `#true` nor `#false` is left to the position.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        return new Step(
                Wiring.label(node),
                node.stringProperty("description"),
                node.booleanProperty("error"),
                node.booleanProperty("reachable"),
                node.flagProperty("complete"),
                0,
                0,
                StepState.UPCOMING,
                null,
                Attributes.of(node));
    }
}
