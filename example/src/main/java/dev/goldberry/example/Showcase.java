package dev.goldberry.example;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.goldberry.Application;
import dev.goldberry.Goldberry;
import dev.goldberry.Host;
import dev.goldberry.Overlay;
import dev.goldberry.Popup;
import dev.goldberry.bind.Subscription;
import dev.goldberry.bind.runtime.Models;
import dev.goldberry.camera.view.CameraStyles;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.example.brand.ShowcaseCursors;
import dev.goldberry.example.brand.ShowcaseIcon;
import dev.goldberry.example.docs.DocLink;
import dev.goldberry.example.media.ShowcaseMedia;
import dev.goldberry.example.model.ShowcaseActions;
import dev.goldberry.example.model.ShowcaseModel;
import dev.goldberry.example.nativeimage.NativeLibraryCheck;
import dev.goldberry.example.ui.AppMenu;
import dev.goldberry.example.ui.Screen;
import dev.goldberry.example.ui.gallery.Gallery;
import dev.goldberry.example.ui.home.GuideParts;
import dev.goldberry.example.ui.home.HomeScreen;
import dev.goldberry.example.ui.overlays.ShowcaseTour;
import dev.goldberry.example.ui.search.SearchPalette;
import dev.goldberry.example.ui.search.index.SearchCatalog;
import dev.goldberry.example.ui.search.index.SearchEntry;
import dev.goldberry.example.ui.search.index.SearchIndex;
import dev.goldberry.example.ui.shell.CardSpotlight;
import dev.goldberry.html.view.HtmlStyles;
import dev.goldberry.icon.Icon;
import dev.goldberry.image.Image;
import dev.goldberry.input.cursor.CursorImage;
import dev.goldberry.input.key.Key;
import dev.goldberry.input.key.Mod;
import dev.goldberry.input.key.Shortcut;
import dev.goldberry.log.Startup;
import dev.goldberry.markdown.view.MarkdownStyles;
import dev.goldberry.media.view.MediaStyles;
import dev.goldberry.mic.view.MicStyles;
import dev.goldberry.plot.scatter.PlotStyles;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.vector.view.VectorStyles;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.style.Corner;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Icons;
import dev.goldberry.widgets.Widgets;
import dev.goldberry.widgets.menu.Item;
import dev.goldberry.widgets.menu.Menu;
import dev.goldberry.widgets.menu.Menus;
import dev.goldberry.widgets.menu.Separator;
import dev.goldberry.widgets.overlay.dialog.Dialog;
import dev.goldberry.widgets.overlay.dialog.DialogAction;
import dev.goldberry.widgets.overlay.dialog.Dialogs;
import dev.goldberry.widgets.overlay.hud.Hud;
import dev.goldberry.widgets.overlay.toast.Toast;
import dev.goldberry.widgets.overlay.toast.ToastController;
import dev.goldberry.widgets.overlay.toast.Toasts;
import dev.goldberry.widgets.overlay.tour.Tours;
import dev.goldberry.widgets.shell.tray.ShownTray;
import dev.goldberry.widgets.shell.tray.TrayIcon;
import dev.goldberry.widgets.shell.tray.Trays;
import dev.goldberry.widgets.text.Text;

/// The showcase application: the [Application] a new reader can copy, with every seam an
/// application has in one class.
///
/// Five things live here and each is the application's own: the **lifecycle**
/// (what to open and what to close), the **stylesheets**, the **registries** a
/// markup document resolves its names against, the **window's own commands** —
/// the four things a menu row can ask for that a view model cannot answer — and
/// the accelerators. The window, the trees, the renderer, the router and the
/// frame loop are [Goldberry#launch]'s; the state and the actions
/// are [ShowcaseModel]'s and [ShowcaseActions]', a slice per part of the
/// window; the widgets are [Screen]'s and the five `.kdl`
/// documents beside it.
///
/// ## What the showcase exercises
///
/// - **The three trees.** Widgets are values, the element tree persists across
///   rebuilds, the box tree is materialized per frame.
/// - **Markup with all four registries.** `statusbar.kdl` and the four screen
///   documents name properties, actions, icons and objects that this class
///   registers, so `bind=`, `change=`, `press=`, `icon=`, `controller=` and
///   `validator=` all run in a window rather than only in a test.
/// - **The cascade, with a theme in it.** Throwing the switch in the bar swaps
///   one stylesheet and calls [Host#restyle]; everything restyles, including
///   rules that name no colour.
/// - **Input, end to end.** Hover, press, click, focus, `Tab`, `Space`/`Enter`,
///   a menu bar's `F10` and eleven accelerators, through a router fed by the
///   frame that was painted rather than a fresh layout.
/// - **A window that opens maximized**, which is a *state* the desktop owns
///   rather than a large size — and the reason it does is the gallery
///   itself: a wall of cards is a layout whose whole subject is how much fits.
///
/// Logging is configured here too — `logback.xml` beside this class, because
/// binding a logging implementation is an application's decision and never a
/// library's.
///
/// Run it with `./gradlew run`, or build the self-contained image with
/// `./gradlew :example:nativeImage`.
///
/// Read more: [The application](https://goldberry.dev/docs/applications.html#the-application).
public final class Showcase implements Application {

    private static final Logger LOG = LoggerFactory.getLogger(Showcase.class);

    private static final float ICON_SIZE = 20;

    /// How long after picking a screen its widgets can be found: one frame and
    /// some, as the tour waits.
    private static final Duration SCREEN_BUILT = Duration.ofMillis(80);

    /// The window's own stylesheets, read from `showcase.css` and the screens'
    /// sheets beside this class — the layout of *this* window and nothing about how
    /// a button looks.
    private final List<Stylesheet> styles = ShowcaseStyles.sheets();

    private final ShowcaseModel model = new ShowcaseModel(HomeScreen.NAME, Gallery.names());
    private final ShowcaseActions actions = new ShowcaseActions(model);
    private @Nullable ShowcaseSmoke smoke;

    /// The four commands `overlays.kdl` presses by name. Not on the model,
    /// because every one of them needs a [Host] — see [WindowActions].
    private final WindowActions window =
            new WindowActions(this::toggleMenu, this::toggleHud, this::openDialog, this::raiseToast);

    @SuppressWarnings("NullAway.Init") // set in start(), before the window shows anything that reads it
    private Host host;

    /// The dialog that is showing, or null. One at a time: a second `Ctrl+O`
    /// while one is up would put a modal over a modal, which the router handles
    /// and which this application has no reason to demonstrate.
    private @Nullable Overlay open;

    /// The about box, while it is showing. Null when it is not, and kept apart
    /// from [#open] so that `Ctrl+O` and Help ▸ About do not close each other.
    private @Nullable Overlay about;

    /// The toast stack, attached once and raised through for ever after.
    ///
    /// A field rather than something reached through the tree, which is the whole
    /// point of a controller: what raises a notification is by definition
    /// somewhere else.
    private final ToastController toasts = new ToastController();

    private int toastsRaised;

    /// The frame-rate readout, while it is on screen. Null when it is not — see
    /// [#toggleHud]. Whether it is up is *also* on the model, because the Help
    /// menu draws a tick beside it and a menu row's `checked` is a constant.
    private @Nullable Overlay hud;

    /// The search palette: one per window, and what was picked from it lately.
    private final SearchPalette search = new SearchPalette();

    /// What takes the reader to a card search picked.
    private final CardSpotlight spotlight = new CardSpotlight();

    /// The context menu, while it is open. Null when it is not.
    ///
    /// A popup is light-dismissed by default, so it can also close itself: a
    /// press anywhere in the window below it, or `Escape`. `isOpen()` is what
    /// this field is checked with rather than nullness alone.
    private @Nullable Popup menu;

    @SuppressWarnings("NullAway.Init") // set in start(), before the window shows anything that reads it
    private Icon paletteIcon;

    @SuppressWarnings("NullAway.Init") // set in start(), before the window shows anything that reads it
    private Icon plusIcon;

    @SuppressWarnings("NullAway.Init") // set in start(), before the window shows anything that reads it
    private Screen screen;

    /// The `tray-icon`, while this desktop has one. Empty on a session with no
    /// notification area, which is an ordinary answer and not a failure — every
    /// platform's own guidance says an application must run without one.
    private Optional<ShownTray> tray = Optional.empty();
    private @Nullable Subscription trayStartup;

    // --- Application ---------------------------------------------------------

    @Override
    public String title() {
        return "Goldberry — showcase";
    }

    /// The size the window **restores** to, since it opens maximized.
    ///
    /// Still worth choosing: un-maximizing a window that had never been given a
    /// size would drop it to whatever the desktop felt like, and 1280×800 is the
    /// smallest shape on which the widest wall on this screen — the Forms
    /// screen's three columns — still reads as three columns.
    @Override
    public LogicalSize size() {
        return new LogicalSize(1280, 800);
    }

    /// The smallest the window may be dragged to.
    ///
    /// 640×480, which is not a taste: the shell is a sidebar and a content pane,
    /// and below roughly this the sidebar and the pane stop being two things.
    /// Narrower still and the `split` in the Editor screen has two panes that are
    /// each a few characters wide, which is a layout nobody can read and the
    /// toolkit will happily draw.
    ///
    /// The window manager stops the drag at the edge rather than the application
    /// noticing afterwards, which is the whole point of declaring it here.
    @Override
    public LogicalSize minimumSize() {
        return LogicalSize.of(640, 480);
    }

    /// **Yes**, and this is the one application in the repository that says so.
    ///
    /// A gallery is a layout whose whole subject is how much fits on a screen: a
    /// masonry with three cards per column at 1280 has two at 900, and a reader
    /// who opens the showcase in a small window is looking at a different
    /// argument from the one it is making. Every other example stays false, which
    /// is the default and the right one for a tool.
    @Override
    public boolean maximized() {
        return true;
    }

    /// The window's icon: four tiles on a plate, drawn at each size a desktop asks
    /// for rather than scaled from one.
    @Override
    public List<Image> icon() {
        return ShowcaseIcon.sizes();
    }

    /// The showcase's own hands for `grab` and `grabbing`, which no platform
    /// has, each drawn at 100%, 150%, 200% and 300%. Every other shape stays the
    /// desktop's.
    @Override
    public List<CursorImage> cursors() {
        return ShowcaseCursors.all();
    }

    /// The toolkit's sheets for the current theme and density, then this window's.
    ///
    /// Re-read only when [Host#restyle] asks, which is what makes a theme switch
    /// two lines and costs nothing the rest of the time. The theme and the
    /// density are one call because they are one list.
    @Override
    public List<Stylesheet> stylesheets() {
        var sheets = new ArrayList<>(Controls.stylesheets(
                model.appearance().theme(),
                model.appearance().density(),
                model.appearance().scrollbars()));
        // An optional module brings its own rules, and adding them is the
        // application's -- `:widgets` does not know Markdown exists, so
        // `Controls.stylesheets` cannot include these. Before
        // this window's own sheet, so the showcase can still override a document's
        // appearance the way it overrides a control's.
        sheets.add(MarkdownStyles.stylesheet());
        // The module's other half brings its own rules as well, and they are two
        // sheets rather than one on purpose: an application that renders notes and
        // never a page adds one of them.
        sheets.add(HtmlStyles.stylesheet());
        // And the media module's, for `audio-player` and `media-player`.
        sheets.add(MediaStyles.stylesheet());
        // And the microphone's and the camera's, for the Capture screen's
        // meters and camera-view.
        sheets.add(MicStyles.stylesheet());
        sheets.add(CameraStyles.stylesheet());
        sheets.add(PlotStyles.stylesheet());
        sheets.add(VectorStyles.stylesheet());
        sheets.addAll(styles);
        // The reading size last: it is the type scale's tokens, and it has to
        // win over the theme's and anything this window's sheets said.
        sheets.add(model.shell().readingSize().stylesheet());
        return sheets;
    }

    /// Opens what has to be closed, binds what markup will name, and wires the
    /// model to the window.
    @Override
    public void start(Host host) {
        this.host = host;
        // `Icons.SLOT`, not ICON_SIZE: this one goes in a `button icon=`, whose
        // lead slot is 16, and an icon is built at a size and cannot be rescaled.
        // At 20 it would be centred in a 16px column and overhang it, which
        // `ItemLead` says out loud on every run.
        paletteIcon = Icon.bundled("palette", (float) Icons.SLOT);
        plusIcon = Icon.bundled("plus", ICON_SIZE);

        // The models and one icon registry, and that is the whole of the wiring.
        // The paths and the action names come off the models themselves; the node
        // names come from every widget module on the path.
        // Icons stay explicit because building one costs: an icon is parsed from
        // the bundled set and scaled to the size it is drawn at. Markup may name
        // an icon and must not be able to build one, or a document reloaded on
        // every keystroke would re-parse one per reload.
        screen = new Screen(
                model,
                actions,
                Widgets.inflater(
                        // The **objects** the Forms document names: the handle
                        // that submits its form and the rule one of its fields
                        // applies. A fourth registry beside the three, because a
                        // controller is not a method, not a resource and not a
                        // value that changes -- and the binding machinery is what
                        // said so, refusing a `final` `@Bind` field in as many
                        // words.
                        model.named(),
                        Icons.strict().bind("palette", paletteIcon).bind("plus", plusIcon),
                        models().toArray()),
                plusIcon,
                this::startTour,
                this::openSearch,
                // The window's menu bar. Its four window commands arrive as
                // handlers because only a `Host` can open a dialog, float a HUD or
                // close a window -- and a widget has none.
                new AppMenu(
                        actions,
                        new AppMenu.Handlers(
                                this::openDialog,
                                this::toggleHud,
                                this::raiseToast,
                                this::startTour,
                                this::openAbout,
                                () -> host.window().close(),
                                this::openSearch),
                        paletteIcon));

        // No `repaint()` and no `restyle()` here. `models()` below hands both
        // objects to the toolkit, which subscribes: a change asks for a frame,
        // and a change to a field declared `@Bind(restyle = true)` drops the
        // resolved styles first.

        // Accelerators are registered per window, on the host. Ctrl+D
        // is the interesting one: not a widget in this application mentions a
        // height, and every control still resizes.
        host.shortcut(Mod.CTRL.and(Key.T), actions.appearance()::toggleTheme);
        host.shortcut(Mod.CTRL.and(Key.D), actions.appearance()::toggleDensity);
        // Off by default, and deliberately: a HUD reports the frames the loop
        // was already painting, so the interesting time to switch it on is
        // *during* a resize or a drag, when there is something to watch.
        host.shortcut(Mod.CTRL.and(Key.F), this::toggleHud);
        // The four rows in the File and Edit menus that are not the model's.
        host.shortcut(Mod.CTRL.and(Key.O), this::openDialog);
        host.shortcut(Mod.CTRL.and(Key.Q), () -> host.window().close());
        host.shortcut(Mod.CTRL.and(Key.L), actions.controls()::click);
        host.shortcut(Mod.CTRL.and(Key.Z), actions.controls()::undo);

        // Finding a screen: search, the sidebar's rail, history, and the next
        // screen down the sidebar. Then the reading size.
        host.shortcut(Mod.CTRL.and(Key.K), this::openSearch);
        host.shortcut(Mod.CTRL.and(Key.B), actions.shell()::toggleSidebar);
        host.shortcut(Mod.ALT.and(Key.LEFT), actions.shell()::back);
        host.shortcut(Mod.ALT.and(Key.RIGHT), actions.shell()::forward);
        host.shortcut(Mod.CTRL.and(Key.PAGE_UP), actions.shell()::previousScreen);
        host.shortcut(Mod.CTRL.and(Key.PAGE_DOWN), actions.shell()::nextScreen);
        host.shortcut(Mod.CTRL.and(Key.EQUALS), actions.shell()::largerText);
        host.shortcut(Mod.CTRL.and(Key.MINUS), actions.shell()::smallerText);

        // One accelerator per screen — three ways to set one property rather
        // than three copies of a selection: the strip, these keys, and Edit ▸ Go
        // to.
        screenShortcuts(host::shortcut, actions.shell()::pickScreen);

        // The other half of context menus: `context-menu="…"` on any widget, and
        // one line to say what the names mean. The toolkit notices the right-click
        // and finds the name; only the catalog can turn a name into a menu.
        Menus.contextMenus(host, Map.of("content", contextMenu()));

        // The toast stack, attached once. After this line the application never
        // mentions the stack again: it holds a controller and raises values
        // through it from wherever they happen.
        Toasts.at(host, toasts, Corner.BOTTOM_END);

        // Lets a run start on a named screen, so a tab that only does something
        // when it is looked at -- `web`, whose page opens over the box it is
        // painted at -- can be exercised without a human clicking it.
        var startOn = System.getProperty("goldberry.example.screen");
        if (smoke != null) {
            actions.shell().pickScreen("html");
            smoke.start(host);
        } else if (startOn != null && !startOn.isBlank()) {
            LOG.info("starting on the \"{}\" screen, as -Dgoldberry.example.screen asked", startOn);
            actions.shell().pickScreen(startOn);
        }

        // Give the first frame to the window before registering with the desktop shell.
        trayStartup = host.window().onFrame(_ -> {
            cancelTrayStartup();
            trayStartup = host.after(Duration.ZERO, () -> {
                if (host.window().isOpen()) {
                    showTray(host);
                }
            })::cancel;
        });

        // The list search runs over, read now rather than on the first Ctrl+K:
        // the sidebar's counts are read from it on the first frame anyway.
        var index = SearchIndex.shipped();
        LOG.info(
                "search covers {} cards on {} screens",
                index.cards().size(),
                index.counts().size());

        host.window().onResize(size -> LOG.info("resized to {}", size));
        host.window().onScaleChange(scale -> LOG.info("scale is now {}", scale));
        // Into the bar, as it changes. The window logs each change itself, as a
        // line tagged [GPU] or [CPU]; this is the same fact on screen.
        host.window().onPresentationChange(presentation -> actions.shell().setPresentation(presentation.label()));
        host.window().onCloseRequest(() -> {
            LOG.info("close requested");
            return true;
        });

        // What the bar's first reading is: how long this process took to get
        // here. Read on the UI thread and now, because `Startup` is measuring
        // *this* thread's journey and a background job would time its own.
        actions.shell().setStartup(describeStartup());

        // Work that is not instant belongs off the UI thread. It comes back on it
        // automatically, so touching the window here is safe.
        Goldberry.async(Showcase::describeEnvironment)
                .thenAccept(text -> {
                    host.title("Goldberry — " + text);
                    // Nothing here reaches into the tree: the field is set, and the bar's
                    // line bound to it redraws itself.
                    actions.shell().setStatus(text);
                    // The one place an application says this, and the reason it is here
                    // rather than in every method: `setStatus` is a plain Java call from
                    // a background job's continuation, so it is neither an action a
                    // document dispatched nor a write the toolkit had any reason to look
                    // for. A woven model notices it from inside the assignment and this
                    // returns false; a jar's model is swept here.
                    Models.refresh(model.shell());
                })
                .exceptionally(failure -> {
                    // Error Prone caught this: a `thenAccept` whose future nobody holds
                    // swallows whatever the job threw, so a describeEnvironment that
                    // failed would leave the bar reading "reading the map…" for ever with
                    // nothing in the log to say why. The handler is the whole fix -- an
                    // application still has nothing to await, it simply has somewhere for
                    // the failure to go.
                    LOG.warn("could not describe the environment", failure);
                    actions.shell().setStatus("could not read the environment");
                    Models.refresh(model.shell());
                    return null;
                });
    }

    private void showTray(Host host) {
        tray = Trays.show(
                host,
                TrayIcon.of(
                        "Goldberry — showcase",
                        new Menu(
                                List.of(
                                        new Item("Switch the light", actions.appearance()::toggleTheme),
                                        new Item("Switch the density", actions.appearance()::toggleDensity),
                                        new Separator(),
                                        new Item("Screens")
                                                .submenu(Screen.GALLERY.stream()
                                                        .map(name -> (Widget) new Item(
                                                                Screen.title(name),
                                                                () -> actions.shell()
                                                                        .pickScreen(name)))
                                                        .toArray(Widget[]::new)),
                                        new Separator(),
                                        new Item("Quit", () -> host.window().close())),
                                Attributes.NONE)));
        LOG.info("tray {}", tray.isPresent() ? "shown" : "unavailable on this desktop");
    }

    private void cancelTrayStartup() {
        if (trayStartup != null) {
            trayStartup.close();
            trayStartup = null;
        }
    }

    /// Hangs `Ctrl+1`… off the gallery, in strip order.
    ///
    /// **In [Screen#GALLERY]'s order**, which is the strip's own, so the digit
    /// and the tab agree: a `Ctrl+5` that landed on the fourth strip position
    /// would be a gallery with two orders in it, and a list copied here is a list
    /// that drifts the first time a screen goes in the middle.
    ///
    /// **Ten digits, seven screens**, which is the other half of what the
    /// restructure bought: every screen has a key, where twelve screens left two
    /// of them reachable only by the strip. The loop still stops at ten rather
    /// than assuming, because the next screen added is exactly when that stops
    /// being true.
    ///
    /// Takes the binding rather than the [Host] it comes from, so that what this
    /// binds can be asserted without a window: everything else in [#start] wants
    /// a real one.
    ///
    /// @param bind what to call for each accelerator — `host::shortcut`
    /// @param pick what a key does — `actions.shell()::pickScreen`
    static void screenShortcuts(
            java.util.function.BiConsumer<Shortcut, Runnable> bind, java.util.function.Consumer<String> pick) {

        var digits = List.of(
                Key.DIGIT_1,
                Key.DIGIT_2,
                Key.DIGIT_3,
                Key.DIGIT_4,
                Key.DIGIT_5,
                Key.DIGIT_6,
                Key.DIGIT_7,
                Key.DIGIT_8,
                Key.DIGIT_9,
                Key.DIGIT_0);
        for (var index = 0; index < Math.min(Screen.GALLERY.size(), digits.size()); index++) {
            var name = Screen.GALLERY.get(index);
            bind.accept(Mod.CTRL.and(digits.get(index)), () -> pick.accept(name));
        }
    }

    /// The objects this window is driven by.
    ///
    /// Every slice of the view model, every slice's actions, and the window's own
    /// four commands. A slice apiece rather than one model, because a slice is
    /// what a screen reads; the toolkit merges their paths and refuses two
    /// slices claiming one.
    ///
    /// The window's commands are there because a **document** names them: `press=` is a string
    /// and only a registry can turn one into a call. The window's own menu bar
    /// needs no such thing — it is built in Java and holds its handlers directly.
    ///
    /// Read more: [Actions](https://goldberry.dev/docs/applications.html#actions).
    @Override
    public List<Object> models() {
        return Stream.<List<Object>>of(model.slices(), actions.slices(), List.of(window))
                .flatMap(List::stream)
                .toList();
    }

    /// The values this window shows: every slice [#models()] lists, and the
    /// players.
    public ShowcaseModel model() {
        return model;
    }

    /// What this window's controls ask for, over [#model()]'s slices.
    public ShowcaseActions actions() {
        return actions;
    }

    @Override
    public Widget root() {
        return screen;
    }

    /// Opens the context menu under the button that opened it, or closes it again.
    ///
    /// The showcase's demonstration of the **other** place an overlay can go: a
    /// real platform window, parented to this one and free of its bounds.
    /// Anchored to the button's painted rectangle, which is a fact
    /// about the last frame rather than something this method can compute
    /// — and **sized by its own content**, so adding an item changes
    /// nothing else. Drag the window to the bottom of the screen and it opens
    /// upwards.
    private void toggleMenu() {
        if (menu != null && menu.isOpen()) {
            menu.close();
            menu = null;
            return;
        }
        // One call does everything a menu needs and none of it is this
        // application's business: measure the panel, place it against the button
        // with a flip if it would open off the bottom of the screen, open a
        // platform window, close the whole stack when a command is chosen, and
        // open a submenu beside the row that owns one.
        Menus.open(host, "menu-button", contextMenu())
                .ifPresentOrElse(
                        open -> menu = open,
                        () -> LOG.info("nowhere to put a menu: either this video driver has no popup"
                                + " windows, or the button has not been painted yet"));
    }

    /// Raises a toast — the smallest overlay.
    ///
    /// No `Host`, no widget, no overlay: the stack was attached once when the
    /// window started, and everything after that goes through the controller.
    /// Every third one carries an action, because a toast with a
    /// button and a toast without are different shapes and a demonstration of
    /// one is not a demonstration of the other.
    private void raiseToast() {
        var number = ++toastsRaised;
        toasts.show(
                number % 3 == 0
                        ? new Toast("Word " + number + " sent to Rivendell.")
                                .action("Recall it", () -> actions.shell().setStatus("Recalled word " + number))
                        : new Toast("Word " + number + " — a rider went out and did not wait."));
    }

    /// The modal `dialog`, opened the way every dialog is: it is a
    /// widget, and showing it is `Dialogs.show`.
    ///
    /// The three roles are all here, because the three-button dialog is the case
    /// that makes the roles worth having: `Enter` presses the affirmative, `Esc`
    /// and a press on the veil press the dismissive, and the neutral one has no
    /// key at all. The bar puts the affirmative on the right without being told
    /// to.
    ///
    /// Each handler ends by removing the overlay, and gets the closing animation
    /// for nothing: every route out fades the panel first and calls the handler
    /// when the fade is over.
    private void openDialog() {
        if (open != null && open.isAttached()) {
            return;
        }
        open = Dialogs.show(
                host,
                new Dialog(
                                "Turn back?",
                                List.of(
                                        new Text("The pass is closing and the low road is watched. Choosing"
                                                + " either cannot be undone."),
                                        new DialogAction(
                                                "Wait for word",
                                                DialogAction.Role.NEUTRAL,
                                                () -> answered("Waiting at the gate")),
                                        new DialogAction(
                                                "Keep to the pass",
                                                DialogAction.Role.DISMISSIVE,
                                                () -> answered("Still on the mountain")),
                                        new DialogAction(
                                                "Take the low road",
                                                DialogAction.Role.AFFIRMATIVE,
                                                () -> answered("Under the mountain"))),
                                Attributes.NONE)
                        .id("turn-back"));
    }

    /// What every one of the dialog's buttons does: say so, and take the dialog
    /// away. Removing the overlay is the application's — only it knows the
    /// question has been answered — and by the time this runs the panel has
    /// already faded.
    private void answered(String what) {
        actions.shell().setStatus(what);
        if (open != null) {
            open.remove();
            open = null;
        }
    }

    /// **About Goldberry** — what this window is running.
    ///
    /// A dialog of its own rather than a row that reopened the unsaved-changes
    /// one, which is what Help ▸ About did until the 2026-09-18 review pressed it.
    /// One dismissive action, because an about box asks nothing.
    private void openAbout() {
        if (about != null && about.isAttached()) {
            return;
        }
        about = Dialogs.show(
                host,
                new Dialog(
                                "About Goldberry",
                                List.of(
                                        new Text("Goldberry " + Goldberry.version() + " — a desktop UI toolkit"
                                                + " for Java, rasterized on the CPU by Blend2D, laid out by"
                                                + " Yoga and shaped by HarfBuzz."),
                                        new DialogAction("Close", DialogAction.Role.DISMISSIVE, this::aboutClosed)),
                                Attributes.NONE)
                        .id("about-goldberry"));
    }

    /// Takes the about box away. Its own handler rather than [#answered], because
    /// closing an about box is not an answer and must not write the status line.
    private void aboutClosed() {
        if (about != null) {
            about.remove();
            about = null;
        }
    }

    /// Opens the search palette over every screen, card and command.
    ///
    /// The application's rather than a widget's, for the tour's reason: a
    /// palette is a dialog, and a dialog needs the window.
    private void openSearch() {
        search.open(host, SearchCatalog.entries(SearchIndex.shipped(), commands()), this::go);
    }

    /// What choosing a result does: a screen opens, a card opens its screen and
    /// is scrolled to and ringed, and a command runs.
    private void go(SearchEntry entry) {
        switch (entry) {
            case SearchEntry.Screen chosen ->
                actions.shell().pickScreen(chosen.tab().name());
            case SearchEntry.Card card -> {
                actions.shell().pickScreen(card.screen().name());
                // After the frame that builds the screen, so the card exists to
                // be found -- the same wait the tour makes.
                host.after(SCREEN_BUILT, () -> {
                    if (!spotlight.show(host, card.card().id())) {
                        LOG.info(
                                "search picked the card #{}, which its screen did not build",
                                card.card().id());
                    }
                });
            }
            case SearchEntry.Command command -> command.run().run();
        }
    }

    /// The commands search offers: the window's menu rows that do something
    /// rather than go somewhere, each with its accelerator.
    private List<SearchEntry.Command> commands() {
        var commands = new ArrayList<SearchEntry.Command>(windowCommands());
        // The guide's reading chapters, which Home lists as links: found by name
        // here too, and opened in the browser as the links are.
        GuideParts.PARTS.stream()
                .flatMap(part -> part.chapters().stream())
                .map(chapter -> new SearchEntry.Command(
                        "Guide: " + chapter.title(),
                        "",
                        () -> host.openExternal(DocLink.page(chapter.page()).url())))
                .forEach(commands::add);
        return commands;
    }

    /// The window's own commands, each with its accelerator.
    private List<SearchEntry.Command> windowCommands() {
        return List.of(
                new SearchEntry.Command("Switch the light", "Ctrl+T", actions.appearance()::toggleTheme),
                new SearchEntry.Command("Switch the density", "Ctrl+D", actions.appearance()::toggleDensity),
                new SearchEntry.Command("Always show scroll bars", "", actions.appearance()::toggleScrollbars),
                new SearchEntry.Command("Larger text", "Ctrl+=", actions.shell()::largerText),
                new SearchEntry.Command("Smaller text", "Ctrl+-", actions.shell()::smallerText),
                new SearchEntry.Command("Sidebar as icons", "Ctrl+B", actions.shell()::toggleSidebar),
                new SearchEntry.Command("Home", "", () -> actions.shell().pickScreen(HomeScreen.NAME)),
                new SearchEntry.Command("Frame rate", "Ctrl+F", this::toggleHud),
                new SearchEntry.Command("Take the tour", "", this::startTour),
                new SearchEntry.Command("Unsaved changes dialog", "Ctrl+O", this::openDialog),
                new SearchEntry.Command("Send word (a toast)", "", this::raiseToast),
                new SearchEntry.Command("March a league", "Ctrl+L", actions.controls()::click),
                new SearchEntry.Command("About Goldberry", "", this::openAbout),
                new SearchEntry.Command("Quit", "Ctrl+Q", () -> host.window().close()));
    }

    /// Starts the `tour` described by [ShowcaseTour].
    ///
    /// The application's rather than the screen's, because starting one needs a
    /// [Host] and a widget has none — the same seam `Menus.open` sits on.
    ///
    /// The screen is selected first, because a tour whose targets are on a screen
    /// nobody is looking at would skip every stop and end immediately — which is
    /// correct behaviour and a useless demonstration.
    private void startTour() {
        actions.shell().pickScreen(ShowcaseTour.SCREEN);
        // After the frame that switches screens, so the targets exist to be
        // found: the screen has to be *built* before any of it can be anchored to.
        host.after(SCREEN_BUILT, () -> Tours.start(host, ShowcaseTour.stops()));
    }

    /// Puts a `hud` in the window's overlay layer, or takes it away again.
    ///
    /// The whole of what an application does to float something: one call, and
    /// the handle that comes back is the way out. Nothing about `screen` changes
    /// — the overlay is a sibling of it, which is why switching this on mid-drag
    /// does not cost a single element its state.
    ///
    /// The model is told afterwards, and that is not bookkeeping: the Help menu
    /// draws a tick beside this row, a menu row's `checked` is a constant
    /// resolved when the bar is built, and `app.hud` is what asks for the bar to
    /// be built again.
    private void toggleHud() {
        if (hud != null) {
            hud.remove();
            hud = null;
        } else {
            // The breakdown rather than the two-number default: a total is what
            // tells you a frame is slow and the stages are what tell you which
            // part of it is.
            hud = host.overlay(Hud.stages(), Corner.BOTTOM_END);
        }
        actions.shell().setHud(hud != null);
        LOG.info("hud {}", hud == null ? "off" : "on");
    }

    /// What a right-click anywhere in the window opens.
    ///
    /// A short menu with everything a menu row can carry — a label, an icon, an
    /// accelerator shown right-aligned, a checkable item, a disabled one, a rule
    /// and a submenu — because a context menu is where those are seen *together*.
    /// The window's own bar is where they are seen doing work.
    ///
    /// Nothing here closes the menu — `Menus` wraps every command in "and close
    /// the stack", which is what choosing a command does everywhere and which an
    /// application that had to remember it would eventually forget on one row.
    private Menu contextMenu() {
        return new Menu(
                new Item("Switch the light", actions.appearance()::toggleTheme)
                        .icon(paletteIcon)
                        .accelerator("Ctrl+T"),
                new Item("Switch the density", actions.appearance()::toggleDensity).accelerator("Ctrl+D"),
                new Separator(),
                new Item("Frame rate", this::toggleHud)
                        .accelerator("Ctrl+F")
                        .checked(model.shell().isHudShown()),
                new Item("More")
                        .submenu(
                                new Item("Begin again at Bag End", actions.controls()::reset),
                                new Item("Nothing here", () -> {}).disabled(true)));
    }

    /// What [#start] opened, in reverse. The launcher closes what the launcher
    /// opened and nothing else — it cannot know that an icon in a field is still
    /// referenced by a widget that has not been collected.
    @Override
    public void stop() {
        cancelTrayStartup();
        if (smoke != null) {
            smoke.stop();
        }
        // The tray first, and for a reason the icons do not have: an icon left
        // open leaks memory inside this process, while a tray left up leaves a
        // picture in somebody's notification area that the shell will not clean
        // away.
        tray.ifPresent(ShownTray::close);
        if (menu != null && menu.isOpen()) {
            menu.close();
        }
        plusIcon.close();
        paletteIcon.close();
        // Stops the engines' threads and closes the audio devices, if a source was
        // ever opened.
        model.media().close();
        ShowcaseMedia.shutdown();
    }

    // --- the process ---------------------------------------------------------

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--smoke")) {
            var check = ShowcaseSmoke.prepare(args);
            var application = new Showcase();
            application.smoke = check;
            Goldberry.launch(application, new String[] {"--size=1024x768"});
            check.finish();
            return;
        }
        if (args.length == 1 && args[0].equals("--verify-native-libraries")) {
            NativeLibraryCheck.verify();
            return;
        }
        Goldberry.launch(new Showcase(), args);
    }

    /// The bar's first reading: how long this process took to reach [#start].
    ///
    /// [Startup] is already counting — it marks the native library, the window
    /// and the first frame — so this asks it rather than starting a stopwatch of
    /// its own. Read here and not in a background job, because what is being
    /// measured is *this* thread's journey to this line.
    static String describeStartup() {
        var millis = Startup.sinceProcessStart().toMillis();
        return millis + " ms to start";
    }

    /// Stands in for real background work — reading a config file, loading a
    /// font, talking to a service. The point is where its result lands.
    private static String describeEnvironment() {
        LOG.debug("describing the environment on {}", Thread.currentThread());
        return "showcase on " + System.getProperty("os.name") + " / " + System.getProperty("os.arch");
    }
}
