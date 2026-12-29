package dev.goldberry.example.ui.shell.navigation;

import java.util.ArrayList;
import java.util.List;

import dev.goldberry.example.ui.gallery.Gallery;
import dev.goldberry.example.ui.home.HomeScreen;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.controls.pressable.Pressable;
import dev.goldberry.widgets.core.Row;
import dev.goldberry.widgets.core.Spacer;
import dev.goldberry.widgets.text.Text;

/// The slim row above a screen: Back and Forward, and where the screen is.
///
/// ```text
/// ←  →   Home › Controls › Buttons              Show notes · Sections
/// ```
///
/// The trail starts at Home. `Ctrl+PgUp` and `Ctrl+PgDn` still walk the
/// sidebar's order. The buttons reveal the examples' notes and links or
/// the list of sections on a longer page.
///
/// Read more: [Navigation](https://goldberry.dev/docs/components/navigation.html#breadcrumbs).
///
/// @param screen   the screen showing
/// @param back     whether Back would go anywhere
/// @param forward  whether Forward would go anywhere
/// @param cards    how many examples are on this screen
/// @param notes    whether example notes are showing
/// @param sections whether the jump bar is open on longer screens
/// @param actions  what the row's buttons ask for
public record PageHead(
        String screen, boolean back, boolean forward, int cards, boolean notes, boolean sections, Moves actions)
        implements Widget.Stateless {

    /// The row's id.
    public static final String ID = "page-head";

    /// What the row's buttons ask for.
    ///
    /// @param back     the screen before
    /// @param forward  the screen Back left
    /// @param notes    toggle the examples' notes
    /// @param sections toggle the jump bar
    /// @param home     Home
    public record Moves(Runnable back, Runnable forward, Runnable notes, Runnable sections, Runnable home) {}

    @Override
    public Widget build(BuildContext context) {
        var children = new ArrayList<Widget>();
        children.add(TopBar.iconButton("back", "arrow-left", "Back (Alt+Left)", actions.back())
                .disabled(!back));
        children.add(TopBar.iconButton("forward", "arrow-right", "Forward (Alt+Right)", actions.forward())
                .disabled(!forward));
        children.addAll(trail());
        children.add(new Spacer());
        if (cards > 0) {
            children.add(step("page-notes", notes ? "Hide notes" : "Show notes", actions.notes()));
        }
        if (cards >= JumpBar.FEWEST) {
            children.add(step("page-sections", sections ? "Hide sections" : "Sections", actions.sections()));
        }
        return new Row(children, Attributes.NONE.id(ID));
    }

    private List<Widget> trail() {
        if (!Gallery.has(screen)) {
            return List.of(new Text(HomeScreen.TITLE, Attributes.NONE.classes("crumb", "current")));
        }
        var tab = Gallery.tab(screen);
        return List.of(
                new Pressable(
                        "Home",
                        actions.home(),
                        false,
                        List.of(new Text(HomeScreen.TITLE)),
                        Attributes.NONE.classes("crumb", "link")),
                new Text("›", Attributes.NONE.classes("crumb-separator")),
                new Text(tab.section().title(), Attributes.NONE.classes("crumb")),
                new Text("›", Attributes.NONE.classes("crumb-separator")),
                new Text(tab.title(), Attributes.NONE.classes("crumb", "current")));
    }

    private static Widget step(String id, String label, Runnable onPress) {
        return new Pressable(
                label,
                onPress,
                false,
                List.of(new Text(label)),
                Attributes.NONE.id(id).classes("page-step"));
    }
}
