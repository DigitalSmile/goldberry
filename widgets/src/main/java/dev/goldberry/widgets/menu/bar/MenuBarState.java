package dev.goldberry.widgets.menu.bar;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.Host;
import dev.goldberry.Placement;
import dev.goldberry.Popup;
import dev.goldberry.input.key.Key;
import dev.goldberry.input.key.Shortcut;
import dev.goldberry.input.tap.ModifierKey;
import dev.goldberry.render.desktop.menubar.AppMenuItem;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.menu.Accelerators;
import dev.goldberry.widgets.menu.AppMenus;
import dev.goldberry.widgets.menu.Item;
import dev.goldberry.widgets.menu.Menu;
import dev.goldberry.widgets.menu.MenuBar;
import dev.goldberry.widgets.menu.Menus;

/// Which of a [MenuBar]'s menus is showing, and what its accelerators are bound
/// to.
///
/// Everything here is the half of a bar that cannot be a value: a platform
/// window, and a set of registrations in somebody else's map.
public final class MenuBarState extends State<MenuBar> {

    /// A prefix for the generated heading ids, which is how a menu is anchored
    /// under the heading that opened it. Generated for [Menus]'s reason: an
    /// author should not have to name every heading to be able to click one.
    private static final String TITLE_ID = "menubar-title-";

    /// Where a heading's menu goes: below it, left edges lined up, touching.
    private static final Placement UNDER_THE_BAR = new Placement(Placement.Side.BOTTOM, Placement.Align.START, 0);

    /// The open menu, or null. Closed by choosing a command, by clicking the
    /// heading again, and by the popup's own light dismissal — a press outside or
    /// `Escape` — which this notices through [Popup#isOpen()] rather than being
    /// told, exactly as `select` does.
    private @Nullable Popup open;

    /// Which heading [#open] belongs to; -1 when nothing is showing.
    private int openIndex = -1;

    /// The window this is being built into, captured for the handlers.
    private @Nullable Host host;

    /// What [#host] currently has bound on this bar's behalf.
    ///
    /// Held rather than re-derived at unbind time, because the widget may have
    /// been replaced by one with different menus between binding and unbinding —
    /// and a set derived from the *new* description would leave the old
    /// accelerators bound forever.
    private Set<Shortcut> bound = Set.of();

    /// The host the accelerators in [#bound] are bound on. Not always [#host]:
    /// an element can be rebuilt without one and must still give back what it
    /// took from the one it had.
    private @Nullable Host boundOn;

    /// The host whose platform menu bar is showing this bar's headings, or
    /// null while the bar is drawn in the window.
    private @Nullable Host projectedOn;

    @Override
    public Widget build(BuildContext context) {
        host = context.host().orElse(null);
        if (project()) {
            // The platform draws the bar and fires its accelerators itself, so
            // nothing is drawn here and nothing is bound: a key bound twice
            // would run its command twice.
            close();
            unbind();
            return Widget.nothing();
        }
        rebind();

        var bar = widget();
        var titles = new ArrayList<Widget>(bar.children().size());
        for (var index = 0; index < bar.children().size(); index++) {
            titles.add(title(bar.children().get(index), index));
        }
        return new MenuBarRow(titles, bar.attributes());
    }

    @Override
    protected void didUpdateWidget(MenuBar previous) {
        // A bar whose menus were replaced has different accelerators, and the old
        // ones would otherwise stay bound to commands the document no longer
        // names. `build` runs after this and does the rebinding; what matters
        // here is closing a menu whose heading may no longer exist.
        if (!previous.children().equals(widget().children())) {
            close();
        }
    }

    @Override
    protected void dispose() {
        // Both halves, and both are leaks of a kind a widget is otherwise
        // incapable of: a popup is a platform window parented to this one, and an
        // accelerator is an entry in a map that outlives the tree.
        close();
        unbind();
        if (projectedOn != null) {
            projectedOn.applicationMenu(List.of());
            projectedOn = null;
        }
        super.dispose();
    }

    /// Hands the headings to the platform's own menu bar, where there is one,
    /// and answers whether it took them.
    ///
    /// Asked on every build, because a rebuilt bar may have new menus and its
    /// rows' actions are new lambdas; the host keeps the actions current and
    /// asks the platform again only when what it draws changed. False on every
    /// platform but macOS, and then the bar is drawn in the window as it always
    /// was.
    private boolean project() {
        var current = host;
        if (current == null) {
            return false;
        }
        var headings = AppMenus.rowsOf(widget().children()).stream()
                .filter(row -> row.kind() == AppMenuItem.Kind.SUBMENU)
                .toList();
        if (headings.isEmpty() || !current.applicationMenu(headings)) {
            if (projectedOn != null) {
                projectedOn.applicationMenu(List.of());
                projectedOn = null;
            }
            return false;
        }
        projectedOn = current;
        return true;
    }

    /// One heading, wired to open its own menu.
    private Widget title(Widget child, int index) {
        if (!(child instanceof Item item)) {
            // Anything that is not an item is passed through untouched — a
            // `separator` between groups of headings, or whatever an application
            // puts at the end of its bar.
            return child;
        }
        var id = item.attributes().id() == null
                ? TITLE_ID + index
                : item.attributes().id();
        var attributes =
                Attributes.NONE.id(id).classes(item.attributes().classes().toArray(String[]::new));
        if (index == openIndex && isOpen()) {
            // `.open` rather than a pseudo-class, because "the branch that is
            // showing" is not one of CSS's states and inventing one would put a
            // menu bar's internals in the selector engine. The same shape
            // `select` uses for its field while the list is down.
            attributes = attributes.classes(concat(item.attributes().classes(), "open"));
        }
        return new MenuTitle(
                item.label(), item.icon(), item.disabled(), attributes, () -> toggle(index), () -> switchTo(index));
    }

    private static String[] concat(Set<String> classes, String extra) {
        var all = new ArrayList<>(classes);
        all.add(extra);
        return all.toArray(String[]::new);
    }

    /// Whether a menu is showing, allowing for a popup that dismissed itself.
    private boolean isOpen() {
        if (open != null && !open.isOpen()) {
            open = null;
            openIndex = -1;
        }
        return open != null;
    }

    /// A click or `Enter` on a heading: open its menu, or put it away if it is
    /// the one already showing.
    private void toggle(int index) {
        if (isOpen() && openIndex == index) {
            setState(this::close);
            return;
        }
        setState(() -> show(index));
    }

    /// The pointer arriving on a heading.
    ///
    /// **Only while something is already open**, which is the rule every desktop
    /// menu bar has: with a menu down, running along the bar swaps menus without
    /// a click; with nothing down, crossing the bar on the way somewhere else
    /// must not drop a menu on the screen.
    private void switchTo(int index) {
        if (!isOpen() || openIndex == index) {
            return;
        }
        setState(() -> show(index));
    }

    /// Closes whatever is showing and opens `index`'s menu under its heading.
    private void show(int index) {
        close();
        var bar = widget();
        if (host == null || index < 0 || index >= bar.children().size()) {
            return;
        }
        if (!(bar.children().get(index) instanceof Item item) || item.disabled() || !item.hasSubmenu()) {
            return;
        }
        // `Placement.BELOW`'s side and alignment with **no gap**: a menu hangs
        // from its heading's left edge and touches the bar, where a context menu
        // stands 4px off the pointer so as not to open under it. The alignment is
        // already START, which is what puts a `File` menu at the left edge of the
        // word rather than centred under it.
        var id = item.attributes().id() == null
                ? TITLE_ID + index
                : item.attributes().id();
        var menu = new Menu(item.submenu(), Attributes.NONE);
        // What `Left` and `Right` mean at the **root** of this menu, which is the
        // one thing about it that is the bar's business rather than the menu's:
        // with a menu down, running along the bar swaps menus, and the arrows do
        // what the pointer does. A submenu gets no siblings — `Left` in one goes
        // back to the menu it came from.
        var opened = Menus.open(
                host, id, menu, UNDER_THE_BAR, new Menus.Siblings(() -> step(index, -1), () -> step(index, +1)));
        // Empty is normal — a driver with no popup windows — and it must not
        // leave the heading marked open, because nothing would ever unmark it.
        opened.ifPresent(popup -> {
            open = popup;
            openIndex = index;
        });
    }

    /// Opens the next heading that can be opened, `delta` along from `from`,
    /// wrapping at the ends.
    ///
    /// Wrapping because a bar is a ring in every desktop menu bar there is, and
    /// **skipping** what cannot open because a `separator` between two groups of
    /// headings is not a menu and neither is a disabled one — a `Right` that
    /// landed on either would put the bar in a state with nothing showing and no
    /// way back to a menu except the pointer.
    private void step(int from, int delta) {
        var children = widget().children();
        if (children.isEmpty()) {
            return;
        }
        for (var step = 1; step <= children.size(); step++) {
            var candidate = Math.floorMod(from + delta * step, children.size());
            if (children.get(candidate) instanceof Item item && item.hasSubmenu() && !item.disabled()) {
                if (candidate == from) {
                    // The only openable heading on the bar is the one already
                    // showing. Closing and reopening it would flicker for no
                    // reason a user could see.
                    return;
                }
                setState(() -> show(candidate));
                return;
            }
        }
    }

    private void close() {
        if (open != null) {
            open.close();
            open = null;
        }
        openIndex = -1;
    }

    /// Brings the window's shortcut map in line with the bar's current menus.
    ///
    /// Called from `build` rather than from `initState` because the `Host` is
    /// only reachable through a [BuildContext], and because a rebuild is exactly
    /// when the description may have changed. Cheap when nothing did: unbinding
    /// and rebinding the same keys leaves the map holding the same entries, and a
    /// bar is rebuilt when its own state changes, which is when a menu opens.
    private void rebind() {
        unbind();
        if (host == null) {
            return;
        }
        // Bound **on this state's behalf**, so unbinding gives back only what is
        // still ours: an application that binds `Ctrl+O` after this bar did keeps
        // it when the bar goes away.
        bound = Accelerators.bind(host, widget().children(), this);
        boundOn = host;
        // F10 is the keyboard's way in. Registered with the accelerators so it
        // goes away with them, and reported as bound for the same reason.
        if (!bound.isEmpty() || !widget().children().isEmpty()) {
            var focusBar = Shortcut.of(Key.F10);
            host.shortcut(focusBar, this::activateFromKeyboard, this);
            var all = new java.util.LinkedHashSet<>(bound);
            all.add(focusBar);
            bound = Set.copyOf(all);
            // And a bare `Alt`. A tap is not an accelerator — see [ModifierKey] —
            // so it is bound through its own registry and given back beside the
            // rest.
            host.modifierTap(ModifierKey.ALT, this::activateFromKeyboard, this);
            tapped = true;
        }
    }

    /// Whether the `Alt` tap is currently registered on [#boundOn].
    ///
    /// A second flag rather than a member of [#bound], because a tap is not a
    /// [Shortcut] and there is no honest way to put one in a set of them.
    private boolean tapped;

    private void unbind() {
        if (boundOn != null && !bound.isEmpty()) {
            Accelerators.unbind(boundOn, bound, this);
        }
        if (boundOn != null && tapped) {
            boundOn.removeModifierTap(ModifierKey.ALT, this);
        }
        tapped = false;
        bound = Set.of();
        boundOn = null;
    }

    /// `F10` or a bare `Alt`: open the first heading that can be opened, or put
    /// the bar away if one is already showing.
    ///
    /// Opening rather than merely focusing, because focus is not a thing a widget
    /// can ask for from here — there is no `Host.focus(id)` — and a bar that took
    /// `F10` and did nothing visible would read as a broken binding rather than a
    /// missing one. Once the menu is down, its own arrows work.
    ///
    /// **Closing on a second press** is what every desktop bar does with the same
    /// key, and it is what makes the gesture safe to reach for: a user who tapped
    /// `Alt` by accident taps it again rather than hunting for `Escape`.
    private void activateFromKeyboard() {
        if (isOpen()) {
            setState(this::close);
            return;
        }
        var bar = widget();
        for (var index = 0; index < bar.children().size(); index++) {
            if (bar.children().get(index) instanceof Item item && item.hasSubmenu() && !item.disabled()) {
                var target = index;
                setState(() -> show(target));
                return;
            }
        }
    }
}
