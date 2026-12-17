package dev.goldberry;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.goldberry.css.Corners;
import dev.goldberry.css.select.SelectorChain;
import dev.goldberry.input.PointerRouter;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.input.hit.HitTest;
import dev.goldberry.input.key.Key;
import dev.goldberry.input.key.Modifiers;
import dev.goldberry.layout.Insets;
import dev.goldberry.layout.Length;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.Frame;
import dev.goldberry.paint.tree.RenderTree;
import dev.goldberry.render.model.LogicalPoint;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.render.popup.BackendPopup;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.WidgetRenderer;
import dev.goldberry.widget.style.Styled;

/// A widget tree in a platform window of its own — a menu, a dropdown, a
/// tooltip.
///
/// ```java
/// host.popup(menu(), LogicalPoint.of(24, 120), LogicalSize.of(180, 132))
///     .ifPresent(open -> this.menu = open);
/// ```
///
/// Opened by [Host#popup], which answers empty where the platform has no popup
/// windows. The widget layer over [BackendPopup], and the answer to the one
/// thing an in-window [Overlay] cannot do: leave the window. A dropdown near the
/// bottom of a window is routinely taller than the space below its button, and
/// clipped to the window a nine-item list shows four.
///
/// ## It has trees of its own
///
/// A popup is a second window, so it gets a second element tree, a second render
/// tree and a second pointer router. What it **shares** is the renderer — the
/// stylesheets, the font book and the frame clock — so a popup is themed by the
/// same cascade as the window it belongs to, restyles with it, and animates on
/// the same tick.
///
/// The cost of separate trees is that a popup's contents do not inherit anything
/// from the widget that opened them: they are a root, not a descendant. For a
/// menu that is right — its items are a list, not part of the button's subtree —
/// and for a `tooltip` that wants the styling of the thing it is describing it is
/// a limitation to answer when that widget is built.
///
/// ## Light dismissal
///
/// On by default: a press anywhere in the owner window, or `Escape`, closes the
/// popup. It is here rather than in a widget because it needs input the owner
/// window's router deliberately does not deliver: a press on *nothing*
/// dispatches to nothing, and light dismissal is exactly the case where nothing
/// was hit.
///
/// ## A shadow has room
///
/// Where the platform shows a popup's transparent pixels as transparent, the
/// window is the panel plus the room its `box-shadow` reaches, and the panel is
/// painted inset by that room. Nothing outside this class sees the room:
/// [#offset()], [#bounds()], [#move] and [#resize] all speak of the panel, so a
/// menu is placed against its anchor exactly as it would be without a shadow. A
/// press in the room is a press outside the popup.
///
/// Confined to the UI thread, and closed either by [#close()] or by the window
/// that owns it going away.
///
/// Read more: [Overlays and popups](https://goldberry.dev/docs/guide/windows.html#overlays-and-popups).
public final class Popup implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(Popup.class);

    private final BackendPopup backend;
    private final Window window;
    private final ElementTree tree;
    private final RenderTree render;
    private final PointerRouter router;
    private final Supplier<WidgetRenderer> renderer;
    private final Runnable onClosed;

    /// The room around the panel its shadow is drawn in; see the class note.
    private final PopupMargin margin;

    /// Whether the platform shows what is outside the panel's rounded corners.
    private final boolean seeThrough;

    /// What a press in [#margin] does: whatever a press outside every popup does
    /// in the owner window.
    private final Runnable pressedOutside;

    private boolean lightDismiss = true;
    private boolean closed;

    /// Whether [#focusFirst] has run. See there.
    private boolean focused;

    /// What a selector could read above this popup's root when it was last
    /// styled: the opener and its ancestors, or nothing for a popup opened from
    /// nothing. See [#followOpener()].
    private SelectorChain openerChain;

    /// Run after each frame of this popup, for its owner to look at the others.
    private Runnable afterPaint = () -> {};

    /// Which node to put the keyboard on when this popup first paints, or null
    /// for "the first focusable one". See [#focusOn].
    private @Nullable String focusId;

    /// The last painted frame's geometry — see [#anchor].
    private List<HitTest.Region> regions = List.of();

    /// The trees are handed in rather than built here because the content has
    /// usually been **measured** already — that is how the popup got a size — and
    /// measuring builds both. A second element tree would also be a second lot of
    /// `initState`.
    Popup(
            BackendPopup backend,
            Window window,
            ElementTree tree,
            RenderTree render,
            Supplier<WidgetRenderer> renderer,
            Runnable onClosed) {
        this(backend, window, tree, render, renderer, onClosed, PopupMargin.NONE, () -> {}, true);
    }

    /// The same, with room for a shadow around the panel, what a press in that
    /// room does, and whether the platform shows what is outside the panel's
    /// rounded corners.
    ///
    /// @param seeThrough whether the popup's transparent pixels are seen through.
    ///                   Where they are not, the panel is drawn with square
    ///                   corners ([#squared]).
    Popup(
            BackendPopup backend,
            Window window,
            ElementTree tree,
            RenderTree render,
            Supplier<WidgetRenderer> renderer,
            Runnable onClosed,
            PopupMargin margin,
            Runnable pressedOutside,
            boolean seeThrough) {
        this.seeThrough = seeThrough;
        this.margin = Objects.requireNonNull(margin, "margin");
        this.pressedOutside = Objects.requireNonNull(pressedOutside, "pressedOutside");
        this.backend = Objects.requireNonNull(backend, "backend");
        this.window = Objects.requireNonNull(window, "window");
        this.renderer = Objects.requireNonNull(renderer, "renderer");
        this.onClosed = Objects.requireNonNull(onClosed, "onClosed");
        this.tree = Objects.requireNonNull(tree, "tree");
        // As the content was measured, which is the styling it opens with.
        this.openerChain = SelectorChain.of(tree.root().selectorParent());
        // A popup's tree paints into a popup's window, exactly as the owner's
        // does into its own — a `setState` in a menu item is as much a reason for
        // a frame as one in the application.
        tree.onDirty(window::repaint);
        this.render = Objects.requireNonNull(render, "render");
        this.router = new PointerRouter();

        router.focusRoot(tree.root());
        window.pointerRouter(router);
        window.onPaint(this::paint);
        // `Escape` on the popup's *own* window: once a menu has taken focus, the
        // key goes to it rather than to the window that opened it, so the owner's
        // watcher never sees it. A press inside is deliberately not watched — that
        // is someone choosing an item, not dismissing the menu.
        window.inputWatcher(new Window.InputWatcher() {
            @Override
            public boolean pressed(PointerEvent.@Nullable Button button, float x, float y) {
                // A press in the shadow's room is on nothing the user can see,
                // which is a press outside: taken, and treated as one.
                if (!margin.isNone() && !margin.panelIn(window.size()).contains(new LogicalPoint(x, y))) {
                    Popup.this.pressedOutside.run();
                    return true;
                }
                // A press inside a popup is somebody choosing an item.
                return false;
            }

            @Override
            public boolean keyPressed(Key key, Modifiers modifiers, boolean repeat) {
                if (key == Key.ESCAPE) {
                    dismissedByInput();
                    return true;
                }
                // Everything else goes to this popup's own router, which is
                // where it was going anyway — the watcher only exists here for
                // the key no widget owns.
                return false;
            }
        });
    }

    /// Tells this popup's tree whether its window is inactive, for
    /// `:window-inactive`, and repaints it when that changed.
    void windowInactive(boolean value) {
        if (tree.windowInactive(value) && isOpen()) {
            window().repaint();
        }
    }

    /// The toolkit window that hosts the popup's content. Use it for window
    /// operations such as setting the cursor.
    public Window window() {
        return window;
    }

    /// The painted rectangle of a node **inside this popup**, in the owner
    /// window's coordinates.
    ///
    /// What a submenu is anchored to. `Host.anchor` answers from the main
    /// window's geometry and knows nothing about what is in a popup, so a menu
    /// item that opens a submenu has to ask the popup it is in — and the answer
    /// is translated by this popup's own offset, because that is the space
    /// `Host.popup` places in.
    public Optional<LogicalRect> anchor(String id) {
        Objects.requireNonNull(id, "id");
        for (var region : regions) {
            if (region.owner() instanceof Element element
                    && element.widget() instanceof Styled styled
                    && id.equals(styled.id())) {
                // Where the item was **painted**, which for a menu tall enough
                // to scroll is not where it was laid out.
                var bounds = region.painted();
                return Optional.of(
                        bounds.offsetBy(backend.offset().x(), backend.offset().y()));
            }
        }
        return Optional.empty();
    }

    /// The painted element with `id` in this popup: what a submenu names as the
    /// widget it was opened from, through [OpenedFrom], so the window's
    /// selectors reach it through the row it hangs off.
    public Optional<BuildContext> find(String id) {
        Objects.requireNonNull(id, "id");
        for (var region : regions) {
            if (region.owner() instanceof Element element
                    && element.widget() instanceof Styled styled
                    && id.equals(styled.id())) {
                return Optional.of(element);
            }
        }
        return Optional.empty();
    }

    /// This popup's whole rectangle, in the owner window's coordinates.
    ///
    /// [#anchor] answers for a node *inside* the popup; this is the popup itself,
    /// which is what a submenu is placed beside. The difference is the panel's
    /// padding and its border — an item's right edge is a few pixels inside the
    /// menu's, so a submenu anchored to the item overlaps the border of the menu
    /// it came from.
    public LogicalRect bounds() {
        return new LogicalRect(offset(), margin.within(window.size()));
    }

    /// Where the popup's panel sits, as an offset from its owner window's
    /// top-left.
    public LogicalPoint offset() {
        return margin.panelAt(backend.offset());
    }

    /// Moves the popup, in the owner's logical coordinates.
    ///
    /// What a `popover` does when its anchor scrolls: cheaper than closing and
    /// reopening, and it does not flicker.
    public void move(LogicalPoint position) {
        requireOpen();
        backend.move(margin.windowAt(position));
        // The tree did not change and the pixels did not either, but every
        // rectangle a [dev.goldberry.input.handler.Located]
        // widget in here was told is now in the wrong place. A frame is the thing
        // that re-reports them.
        window.repaint();
    }

    /// Asks for the popup's panel to be resized; the window grows by the shadow's
    /// room around it.
    ///
    /// **A request.** The window manager decides when it happens, so the size may
    /// still be the old one immediately afterwards — see [BackendPopup#resize].
    public void resize(LogicalSize size) {
        requireOpen();
        backend.resize(margin.around(size));
        window.repaint();
    }

    /// Whether a press outside this popup, or `Escape`, closes it. On by default.
    ///
    /// Off for a popup the application closes itself — a menu that stays open
    /// while its owner is being dragged, or one under a test's control.
    public Popup lightDismiss(boolean value) {
        this.lightDismiss = value;
        return this;
    }

    /// See [#lightDismiss(boolean)].
    public boolean isLightDismissed() {
        return lightDismiss;
    }

    /// Whether this popup is still showing: not closed here, and not taken away
    /// by the platform.
    public boolean isOpen() {
        return !closed && backend.isOpen();
    }

    /// Shows this popup something new, without closing it.
    ///
    /// What a `select multiple` needs: its list stays open while values are
    /// picked, so the rows have to follow a model that moves under them.
    /// Reconciled from the root rather than rebuilt, so the keyboard keeps its
    /// place and nothing flickers.
    ///
    /// A popup opened with a [Host.Fit] shows what the fit answered, which for a
    /// list taller than the screen is the list inside a viewport. The new
    /// description is fitted the same way before it is reconciled, so the
    /// viewport and its scroll position stay; a description that no longer
    /// needs one is shown bare.
    ///
    /// @param content the new description — the same kind of widget the popup was
    ///                opened with
    public void content(Widget content) {
        if (!isOpen()) {
            return;
        }
        Objects.requireNonNull(content, "content");
        var described = measurer == null || tree.canUpdateTo(content) ? content : measurer.fit(tree, content);
        tree.describe(described);
        resizeToContent();
        window.repaint();
    }

    /// Restyles this popup when the chain it was opened from has changed since
    /// it was last styled: a class on the opener, a state on one of its
    /// ancestors, the opener replaced. Its owner asks after every frame that
    /// could have changed it. Free for a popup opened from nothing.
    ///
    /// @return whether it restyled
    boolean followOpener() {
        if (!isOpen()) {
            return false;
        }
        var now = SelectorChain.of(tree.root().selectorParent());
        if (now.equals(openerChain)) {
            return false;
        }
        openerChain = now;
        tree.restyle();
        // A rule that reaches in can change the size: a padding, a font.
        resizeToContent();
        window.repaint();
        return true;
    }

    /// What to run after each frame of this popup.
    void afterPaint(Runnable action) {
        this.afterPaint = Objects.requireNonNull(action, "action");
    }

    /// Measures what the tree now describes and asks the window for that size.
    ///
    /// A popup is measured when it opens, and a menu never needs measuring again
    /// because its content does not change. A panel that re-describes itself
    /// does: a `tree` whose branch expands would otherwise draw its new rows into
    /// a window still the height of the collapsed one, and no viewport would
    /// appear either, because the fit that adds one runs at open time.
    ///
    /// The fit is re-applied with the measurement, which is what puts the
    /// viewport in when the content outgrows the screen rather than only when it
    /// was already too big.
    ///
    /// A **request**, like every resize: the window manager decides when it
    /// happens ([BackendPopup#resize]).
    private void resizeToContent() {
        if (measurer == null) {
            return;
        }
        var size = measurer.measure(tree, render);
        // At 125% a requested 90 pixels comes back as 90.4 logical pixels. Both occupy 113 device pixels.
        if (size != null && !window.scale().toPhysical(margin.around(size)).equals(window.pixelSize())) {
            resize(size);
        }
    }

    /// How this popup measures itself again — the launcher's, because measuring
    /// needs the window's scale and the `Fit` this popup was opened with, and
    /// neither belongs here.
    @FunctionalInterface
    interface Measurer {

        /// @return the size the content wants now, or null if it cannot be taken
        @Nullable
        LogicalSize measure(ElementTree tree, RenderTree render);

        /// What to show for `content`, a new description of a popup whose `tree`
        /// shows something else: the answer of the `Fit` it was opened with.
        /// `content` itself for a popup opened with none.
        default Widget fit(ElementTree tree, Widget content) {
            return content;
        }
    }

    private @Nullable Measurer measurer;

    /// Told by the launcher, which opened this and knows how it was measured.
    void measuredBy(Measurer value) {
        this.measurer = value;
    }

    /// Asks for another frame.
    public void repaint() {
        if (isOpen()) {
            window.repaint();
        }
    }

    /// Closes the popup and takes its trees down with it. Idempotent.
    ///
    /// Unmounts the popup and releases its render tree before closing its window.
    /// The render tree holds Yoga measure callbacks that can refer to fonts
    /// through their paragraphs.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            tree.unmount();
            render.close();
            window.close();
        } finally {
            onClosed.run();
        }
        LOG.trace("popup closed");
    }

    /// The panel, inside a box that pads it by the shadow's room, or the panel
    /// itself when there is no room. The padding box has no owner, so nothing in
    /// the room is hit.
    private Box inset(Box drawn) {
        var panel = seeThrough ? drawn : squared(drawn);
        if (margin.isNone()) {
            return panel;
        }
        return Box.of()
                .padding(new Insets(
                        Length.points(margin.top()),
                        Length.points(margin.right()),
                        Length.points(margin.bottom()),
                        Length.points(margin.left())))
                .children(panel);
    }

    /// The panel with square corners, for a platform that would paint what is
    /// outside rounded ones black.
    ///
    /// A popup's frame is cleared to transparent, and with no compositor to see
    /// through it the four corners outside the radius are whatever the platform
    /// leaves there: black on an uncomposited X11 desktop. Square corners fill
    /// the whole window with the panel's own drawing, its border included. The
    /// shadow is already withheld on the same answer.
    private static Box squared(Box panel) {
        return panel.decoration(panel.decoration().corners(Corners.SQUARE));
    }

    /// One frame of this popup, painted by the same renderer as its owner.
    private void paint(Frame frame) {
        // Before the flush, for `Launcher`'s reason: a build may ask the cascade
        // about a custom property, and a build runs before the frame it produces.
        renderer.get().prepare(tree);
        if (tree.needsBuild()) {
            tree.flush();
            // **And then measure again.** A popup's content can change without
            // anything outside it knowing: a `tree` expanding a branch is a
            // `setState` in the popup's *own* tree, which flushes here and never
            // reaches the widget that opened the popup. Measuring only in
            // `content` would miss exactly the case that needs it, and the new
            // rows would be drawn into a window still the height of the
            // collapsed one.
            resizeToContent();
        }
        var current = renderer.get();
        // Transparent, not a colour: a popup's panel has rounded corners, and
        // what is outside them is nothing rather than black. It also stops a
        // shrinking popup leaving the previous frame in the margin.
        frame.fill(0x00000000);
        render.update(frame, inset(current.render(tree)));
        // `@container`, as a window's frame does it: once more at most.
        if (current.settleContainers(render)) {
            render.update(frame, inset(current.render(tree)));
        }
        // Full-frame, unlike the owner window's: a popup is small, it is repainted
        // only when something in it changed, and damage tracking would be
        // machinery for a saving nobody can measure on a 180×132 menu.
        render.paint(frame);
        regions = HitTest.capture(render);
        router.windowBounds(
                LogicalRect.of(0, 0, frame.size().width(), frame.size().height()));
        // Before the regions, because that call is what notifies every [Located]
        // widget in this popup, and what they are owed is a rectangle in the
        // *owner* window's space — the space a popover would be placed in.
        // Set every frame rather than once,
        // because a popup moves: a popover following a scrolling anchor is moved
        // rather than closed and reopened.
        router.locationOrigin(backend.offset());
        router.updateRegions(regions);
        if (!focused) {
            focused = true;
            focusFirst();
        }
        if (current.isAnimating()) {
            window.repaint();
        }
        afterPaint.run();
    }

    /// Handles a key the **owner** window received while this popup was open.
    ///
    /// A popup never has the platform's keyboard: every kind is created not
    /// focusable, so keys keep arriving at the owner, which forwards them here.
    /// That is how a menu is operable by arrows while the caret stays in the
    /// field underneath.
    ///
    /// @return whether the popup's router did something with it
    boolean handleKey(Key key, Modifiers modifiers, boolean repeat) {
        if (!isOpen() || !keyboard) {
            // A panel is skipped by the forwarding rule, which is the half of
            // [#keyboard(boolean)] the owner cannot enforce for it: the launcher
            // asks each popup, and one that wants no keys declines every one of
            // them so the window underneath still hears it.
            return false;
        }
        var handled = router.keyPressed(key, modifiers, repeat);
        if (handled) {
            window.repaint();
        }
        return handled;
    }

    /// Opens with the keyboard on the node carrying this `id`, rather than on the
    /// first focusable one.
    ///
    /// What a control that has *already chosen* needs. A `select` showing its
    /// third option opens a list whose third row is the one an arrow should move
    /// from; starting at the first row makes `Down` mean "go to the second
    /// option" whatever the value was, which is a control that loses the user's
    /// place every time they open it.
    ///
    /// Called between [Host#popup] returning and the first frame, which is the
    /// only window there is: the focus is placed after that frame, because
    /// traversal walks an element tree that does not exist until then.
    ///
    /// A node that is not there when the frame comes falls back to the first
    /// focusable one, because a list that opened with no focus at all would
    /// ignore the first arrow key.
    ///
    /// @param id the node to focus, or null to restore the default
    public void focusOn(@Nullable String id) {
        this.focusId = id;
    }

    /// Places the default focus on a newly available row in this popup.
    /// Keyboard navigation takes precedence when the user has already chosen a row.
    public void preferFocus(String id) {
        Objects.requireNonNull(id, "id");
        if (isOpen() && keyboard && takesFocus && !router.focusedFromKeyboard()) {
            if (focused) {
                router.focusById(id, false);
            } else {
                focusOn(id);
            }
        }
    }

    /// Focuses the node in this popup's tree carrying `id`, now, if there is one.
    ///
    /// What [Host#focus] asks each open popup before the window: a widget in a
    /// popup is built with the window's host, and a focus request by
    /// name from inside it has to be able to land in the tree it came from.
    boolean focusById(String id, boolean fromKeyboard) {
        return router.focusById(id, fromKeyboard);
    }

    /// Whether this popup takes the keyboard when it opens. On by default.
    ///
    /// **Off for a popup that hangs off something the user is typing in.** A
    /// suggestion list under a combobox must not take the keyboard: the field is
    /// what is being typed into, and a list that focused its first row on opening
    /// would swallow the second keystroke and every one after it, so the field
    /// would take one character and then go dead.
    ///
    /// The arrows still reach it. A popup may or may not have the platform's
    /// focus either way, so the owner forwards keys to whatever popup is open,
    /// which is the mechanism that makes this safe rather than a compromise.
    public Popup takesFocus(boolean value) {
        this.takesFocus = value;
        return this;
    }

    private boolean takesFocus = true;

    /// Whether this popup wants the keyboard **at all** — a *panel* rather than a
    /// menu. On by default.
    ///
    /// [#takesFocus(boolean)] settles only the opening: it stops [#focusFirst],
    /// and nothing else. This is the whole question, and it is one question:
    ///
    /// - nothing is focused when it opens, as with `takesFocus(false)`;
    /// - a **press inside it focuses nothing**, so clicking a swatch and then
    ///   pressing `Enter` does not press the swatch again
    ///   ([dev.goldberry.input.PointerRouter#pressFocuses(boolean)]);
    ///   and
    /// - the owner **does not forward keys to it**, so every key still belongs to
    ///   the window underneath.
    ///
    /// **What it is for.** A bar of buttons floating over a canvas somebody is
    /// typing into — a selection's options, a formatting bar, a HUD. That is open
    /// the whole time something is selected, which is not what the owner's
    /// forwarding rule was written for: "while a menu is open the keyboard belongs
    /// to it" is right for a menu and wrong for a panel, and a focused `button`
    /// consuming `Enter` is a line the user could not break in the text
    /// underneath.
    ///
    /// **`Escape` is not this flag's business.** A panel that may be dismissed by
    /// input still is — that is [#lightDismiss(boolean)], and a panel that must
    /// not be closed by a key says so there. Taking no keys and being unclosable
    /// are different promises.
    public Popup keyboard(boolean value) {
        this.keyboard = value;
        // The router is told rather than asked, because the press it has to
        // decline arrives at this popup's own window and never passes through
        // here.
        router.pressFocuses(value);
        return this;
    }

    /// See [#keyboard(boolean)]. Read by the owner's watcher, which is what
    /// forwards keys.
    public boolean wantsKeyboard() {
        return keyboard;
    }

    private boolean keyboard = true;

    /// Puts the keyboard on this popup's first focusable node.
    ///
    /// Called after its first frame, because focus traversal walks the element
    /// tree and the tree is not built until then. A menu whose first item is not
    /// focused would answer `Down` by focusing the first item — one keystroke
    /// later than every menu anywhere else.
    private void focusFirst() {
        // Not "from the keyboard": nobody pressed anything, and a menu whose
        // first row is lit before the user has touched a key looks like a menu
        // that has already chosen. The row is focused so that an arrow
        // has somewhere to start; `:focus-visible` is what draws it, and the
        // first arrow press is what sets that.
        //
        // The same `false` for a chosen node, and it matters more there: a
        // `select` row focused *from the keyboard* would be selected on the spot
        // by the option's own follow-the-focus rule, so opening the list would
        // report a change nobody asked for.
        if (!takesFocus || !keyboard) {
            return;
        }
        var chosen = focusId == null ? null : elementWithId(tree.root(), focusId);
        if (chosen != null) {
            router.focus(chosen, false);
            return;
        }
        router.moveFocus(1, false);
    }

    /// The element in this popup's tree carrying `id`, or null.
    ///
    /// A walk rather than a lookup in [#regions], which [#anchor] uses: focus is
    /// placed *before* anything asks where a node was painted, and a region
    /// carries a rectangle where this needs the element itself.
    private static @Nullable Element elementWithId(Element element, String id) {
        if (element.widget() instanceof Styled styled && id.equals(styled.id())) {
            return element;
        }
        for (var child : element.children()) {
            var found = elementWithId(child, id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /// Called by the launcher when the owner window sees input the popup should
    /// be dismissed by.
    ///
    /// @return whether this actually closed. A tooltip answers false — it is
    ///         `lightDismiss(false)` and is dismissed by the pointer leaving —
    ///         which is what lets a caller walking a stack look past it to the
    ///         menu underneath
    boolean dismissedByInput() {
        if (!lightDismiss || !isOpen()) {
            return false;
        }
        close();
        return true;
    }

    private void requireOpen() {
        if (!isOpen()) {
            throw new IllegalStateException("this popup has been closed");
        }
    }

    @Override
    public String toString() {
        return "Popup[" + backend.kind() + " at " + backend.offset() + (isOpen() ? "" : ", closed") + "]";
    }
}
