package dev.goldberry.widgets.overlay.dialog;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;

import org.jspecify.annotations.Nullable;

import dev.goldberry.Host;
import dev.goldberry.Overlay;
import dev.goldberry.render.event.EventLoop;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.root.WindowRoot;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.core.presence.Departure;
import dev.goldberry.widgets.core.presence.Phase;

/// A [Dialog]'s opening, its closing, and the one thing it has to ask the window
/// for.
///
/// ## Closing runs before the application is told
///
/// An overlay runs `opening → open → closing → removed`: the element stays
/// mounted through `closing`, **input is disabled the instant closing starts**
/// so there are no ghost clicks, and removal fires when the animation ends.
/// That is the whole of this class, and it is the same order
/// [dev.goldberry.widgets.overlay.message.MessageState] uses:
/// nothing outside a dialog is holding it, so a dialog that told the application
/// first would be asking to be removed before it had faded.
///
/// So every route out — a button, `Esc`, a press on the scrim, the × — goes
/// through [#close], which starts the exit, stops taking input, and runs the
/// application's handler when the animation ends.
///
/// ## And then it takes itself off the window
///
/// When the fade is over the dialog describes nothing, and it removes the
/// [Overlay] it is sitting in, which it finds from inside with
/// [WindowRoot#overlayOf]. A handler that forgets to remove it no longer
/// leaves a scrim over the window, and one that remembers is harmless,
/// because removing is idempotent. The same state is what
/// [Overlay#dismiss()] runs, so an application that closes the dialog itself
/// gets the fade too.
///
/// ## And the one thing it asks for
///
/// A dialog that opens without the keyboard is a dialog a keyboard user has to
/// Tab into from wherever they were, through the window behind it. So this asks
/// the host to focus it on its first build, which
/// [dev.goldberry.Host#focus] resolves to the first focusable
/// thing inside — the panel itself takes no focus.
///
/// The **trap** is not asked for: [dev.goldberry.input.handler.Handles#isModal]
/// on the panel is a fact about the tree, and the router reads it.
///
/// Read more: [The design system](https://goldberry.dev/docs/guide/design-system.html#motion).
final class DialogState extends State<Dialog> {

    /// The overlay duration, which a dialog's entrance takes: 240ms.
    private static final double ENTER_MILLIS = 240;

    /// The exit is the **base** duration, run in reverse: 160ms. Shorter than the entrance, because
    /// a dialog that took as long to go as it took to arrive feels stuck.
    private static final double EXIT_MILLIS = 160;

    private final Phase opening = new Phase(Phase.Kind.ENTERING, ENTER_MILLIS);

    /// The `closing → removed` half of the lifecycle, and the two flags it needs
    /// — see [Departure], which `message` shares.
    ///
    /// **Two flags, and they mean different things**: `hasBegun` means *input is
    /// off*, from the instant an answer is given, so there are no ghost clicks,
    /// and `isOver` means *there is nothing left to draw*. Using the first for
    /// both would stop a closing dialog asking for frames on the frame it
    /// started closing, so it would never fade at all.
    private final Departure closing = new Departure(EXIT_MILLIS, this::setState);

    /// Captured in `build` for the handlers that run later.
    private @Nullable Host host;

    /// Whether the focus request has been made. Once per mount: asking again on
    /// every build would drag focus back out of whatever the user tabbed to.
    private boolean focusAsked;

    private boolean reducedMotion;

    /// The zero-delay timer that asks for focus — see [#askForFocus].
    ///
    /// Held only so it can be cancelled. A dialog dismissed in the same turn it
    /// opened would otherwise leave one pointing at a tree that is gone; nothing
    /// bad would happen, because the id resolves to nothing, but a timer nobody
    /// can account for is how a leak looks before it is one.
    private EventLoop.@Nullable Timer focusing;

    /// The overlay this dialog is on, or null when it is not on one — a test
    /// tree, or a dialog an application put in its own content.
    private @Nullable Overlay overlay;

    @Override
    protected void dispose() {
        closing.cancel();
        if (focusing != null) {
            focusing.cancel();
            focusing = null;
        }
        onOverlay(null);
        super.dispose();
    }

    @Override
    public Widget build(BuildContext context) {
        host = context.host().orElse(null);
        onOverlay(WindowRoot.overlayOf(context).orElse(null));
        if (closing.isOver()) {
            // Nothing at all, rather than a scrim that draws nothing: a scrim
            // is a hit target the size of the window. See [DialogScrim].
            return Widget.nothing();
        }
        var dialog = widget();
        askForFocus();

        var buttons = new ArrayList<Widget>(dialog.actions().size());
        for (var action : ordered(dialog.actions())) {
            buttons.add(button(action));
        }
        var dismiss = dialog.onDismiss();
        var phase = closing.phaseOr(opening);
        var panel = new DialogPanel(
                dialog.title(),
                dialog.content(),
                buttons,
                this::escape,
                this::confirm,
                dismiss == null ? null : () -> close(dismiss),
                phase,
                closing.hasBegun(),
                this::motion,
                dialog.attributes());
        return new DialogScrim(panel, this::escape, phase, closing.hasBegun());
    }

    /// Tells the overlay this dialog is on how it leaves, so
    /// [Overlay#dismiss()] runs the fade, and takes that back from one it has
    /// left.
    private void onOverlay(@Nullable Overlay found) {
        if (found == overlay) {
            return;
        }
        if (overlay != null) {
            overlay.dismissWith(null);
        }
        overlay = found;
        if (found != null) {
            found.dismissWith(this::dismiss);
        }
    }

    /// The canonical order: neutral, then dismissive, then **affirmative last**.
    ///
    /// Affirmative-right is macOS' and Linux' order and is what ships; Windows
    /// puts it first, and a theme flips the whole bar with one declaration —
    /// see [DialogPanel.DialogActions]. A stable sort, so two neutrals stay in
    /// the order the document wrote them.
    private static List<DialogAction> ordered(List<DialogAction> actions) {
        return actions.stream()
                .sorted(Comparator.comparingInt(action -> switch (action.role()) {
                    case NEUTRAL -> 0;
                    case DISMISSIVE -> 1;
                    case DESTRUCTIVE -> 2;
                    case AFFIRMATIVE -> 3;
                }))
                .toList();
    }

    private Widget button(DialogAction action) {
        var classes = new LinkedHashSet<>(action.attributes().classes());
        boolean destructive = action.role() == DialogAction.Role.DESTRUCTIVE;
        if (destructive) {
            classes.add("danger");
        }
        switch (action.emphasis()) {
            case PRIMARY -> {
                if (!destructive) classes.add("primary");
            }
            case SECONDARY -> {
                if (destructive) classes.add("outlined");
            }
            case QUIET -> classes.add("ghost");
        }
        return new Button(action.label(), () -> close(action.onPress()))
                .withAttributes(action.attributes().classes(classes.toArray(String[]::new)));
    }

    /// `Esc`, and a press on the scrim, which mean the same thing: the ×, when
    /// the dialog has one, and otherwise the dismissive button. A dialog with
    /// neither is not dismissible by either, which is what a question that must
    /// be answered wants.
    private void escape() {
        var dismiss = widget().onDismiss();
        if (dismiss != null) {
            close(dismiss);
            return;
        }
        var action = widget().actionFor(DialogAction.Role.DISMISSIVE);
        if (action != null) {
            close(action.onPress());
        }
    }

    /// [Overlay#dismiss()]: the application closing the dialog itself. The
    /// same fade as every other way out, and no handler, because nothing was
    /// pressed.
    private void dismiss() {
        close(null);
    }

    /// `Enter`, which presses the default button if there is one.
    private void confirm() {
        var action = widget().actions().stream()
                .filter(DialogAction::defaultAction)
                .findFirst()
                .orElse(null);
        if (action != null) {
            close(action.onPress());
        }
    }

    /// Starts the exit and runs `then` when it is over.
    ///
    /// Idempotent: a second press during the closing animation is not a second
    /// answer, which matters more here than anywhere else in the catalog — two
    /// handlers on a save dialog is two saves.
    private void close(@Nullable Runnable then) {
        // The rules are [Departure]'s: idempotent, two flags, stop drawing
        // before telling the application, and gone at once when there is no
        // window or the reader asked for no motion.
        closing.begin(host, reducedMotion, () -> leave(then));
    }

    /// The end of the fade: the application's handler, then the overlay off
    /// the window.
    ///
    /// **In a `finally`**, because a handler that throws must not leave a
    /// scrim behind it — that is the window locked with nothing on screen.
    private void leave(@Nullable Runnable then) {
        try {
            if (then != null) {
                then.run();
            }
        } finally {
            var on = overlay;
            if (on != null) {
                on.remove();
            } else if (isMounted()) {
                // No overlay to take away, so this element stays, and it has
                // to hear that the fade is over. Without a window the departure
                // ends inside `begin`, where nothing asks for the rebuild.
                setState(() -> {});
            }
        }
    }

    /// Asks the window to put the keyboard in here, once.
    ///
    /// **Through a zero delay**, because this runs *during* the build that
    /// describes the dialog: the elements it is asking about do not exist yet.
    /// The next turn of the event loop is the first moment they do.
    private void askForFocus() {
        var window = host;
        if (focusAsked || window == null) {
            return;
        }
        focusAsked = true;
        var id = widget().attributes().id();
        if (id == null) {
            // Nothing to name. A dialog with no id opens without the keyboard,
            // which is a document's omission rather than a fault to throw over --
            // and `Dialogs.show` gives one to every dialog that arrives without.
            return;
        }
        focusing = window.after(Duration.ZERO, () -> window.focus(id, false));
    }

    private void motion(boolean reduced) {
        reducedMotion = reduced;
    }
}
