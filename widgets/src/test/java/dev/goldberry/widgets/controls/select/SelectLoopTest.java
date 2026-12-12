package dev.goldberry.widgets.controls.select;

import static dev.goldberry.widgets.TestLoop.afterFirstFrame;
import static dev.goldberry.widgets.TestLoop.afterPopups;
import static dev.goldberry.widgets.TestLoop.afterPump;
import static dev.goldberry.widgets.TestLoop.afterRepaint;
import static dev.goldberry.widgets.TestLoop.popups;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import dev.goldberry.Application;
import dev.goldberry.Goldberry;
import dev.goldberry.GoldberryTestAccess;
import dev.goldberry.Host;
import dev.goldberry.RendererRequirement;
import dev.goldberry.bind.Property;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.render.backend.headless.HeadlessBackend;
import dev.goldberry.render.backend.headless.HeadlessPopup;
import dev.goldberry.render.backend.headless.HeadlessWindow;
import dev.goldberry.render.event.BackendEvent;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.controls.option.Option;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.panel.tree.TreeNode;

/// The `select` family, driven through the **real launcher and the real frame
/// loop** — which is what `MenusTest` does for menus and what nothing did for
/// these.
///
/// ## Why this exists
///
/// Six defects reached a running application while every unit test passed: a
/// row that stayed grey, a field that took one
/// keystroke, a tree that would not open, a panel that took the keyboard, one
/// that then took no clicks, and a popup that would not grow. Every one of them
/// lives in a seam a hand-driven test cannot reach — the application's rebuild,
/// the platform's window flags, the pointer, the popup's own build schedule.
///
/// So these post **events** at a **window** and read what the backend was
/// actually asked for. Nothing here calls a handler directly; if it can be
/// asserted by calling `onChange` it belongs in `SelectTest` instead.
class SelectLoopTest {

    private HeadlessBackend backend;

    @BeforeEach
    void setUp() {
        RendererRequirement.enforce();
        backend = new HeadlessBackend();
        GoldberryTestAccess.install(backend);
    }

    @AfterEach
    void tearDown() {
        GoldberryTestAccess.shutdown();
    }

    /// The application under test: one select, at a known id, in a column.
    private static final class TestApp implements Application {

        private final Widget content;
        private final Consumer<Host> onStart;

        TestApp(Widget content, Consumer<Host> onStart) {
            this.content = content;
            this.onStart = onStart;
        }

        @Override
        public Widget root() {
            return new Column(List.of(content), Attributes.NONE.id("page"));
        }

        @Override
        public LogicalSize size() {
            return LogicalSize.of(420, 320);
        }

        @Override
        public List<Stylesheet> stylesheets() {
            return List.of(
                    Controls.baseStylesheet(),
                    Theme.NORD_DARK.load(),
                    Stylesheet.parse(dev.goldberry.css.cascade.CascadeLayer.APPLICATION, "#page { padding: 24px }"));
        }

        @Override
        public void start(Host host) {
            onStart.accept(host);
        }
    }

    private HeadlessWindow main() {
        return backend.windows().stream()
                .filter(w -> !(w instanceof HeadlessPopup))
                .map(HeadlessWindow.class::cast)
                .findFirst()
                .orElseThrow();
    }

    private void click(HeadlessWindow window, float x, float y) {
        backend.post(new BackendEvent.PointerMoved(window, x, y, 0));
        backend.post(new BackendEvent.PointerPressed(window, x, y, 1, 1, 0));
        backend.post(new BackendEvent.PointerReleased(window, x, y, 1, 1, 0));
    }

    /// The reported defect, as a test: "the autocomplete popup starts near the
    /// middle of the text field".
    ///
    /// A popup is placed **below its anchor**, and the anchor is the rectangle
    /// the last frame painted the field as. So the popup's top must be at or
    /// below the field's bottom — which is the one assertion that tells a
    /// placement bug from an anchor bug, because it is stated in the window's own
    /// coordinates and reads the position the backend was actually given.
    /// A select's owner that rebuilds when told, which rebuilds the select and so
    /// re-describes its open list.
    private record Owner(Widget select, AtomicReference<Runnable> rebuild) implements Widget.Stateful {

        @Override
        public State<?> createState() {
            return new State<Owner>() {
                private int builds;

                @Override
                protected void initState() {
                    widget().rebuild().set(() -> setState(() -> builds++));
                }

                @Override
                public Widget build(BuildContext context) {
                    return new Column(List.of(widget().select()), Attributes.NONE.classes("built-" + builds));
                }
            };
        }
    }

    /// The defect of a list too tall for the screen, which opened inside a
    /// viewport and then threw the first time its owner rebuilt: the select
    /// re-describes the open list on every build, and the description was the
    /// bare list while the popup showed the viewport, a tree of another type.
    @Test
    @Timeout(20)
    @DisplayName("a list taller than the screen stays open in its viewport while its owner rebuilds")
    void tallListSurvivesARebuild() {
        backend.workArea(LogicalRect.of(0, 0, 800, 400));
        var options = IntStream.range(0, 120)
                .mapToObj(at -> new Option("o" + at, "Option " + at))
                .toArray(Option[]::new);
        var rebuild = new AtomicReference<Runnable>();
        var heights = new ArrayList<Float>();

        Goldberry.launch(new TestApp(
                new Owner(new Select("o3", value -> {}, options).withAttributes(Attributes.NONE.id("long")), rebuild),
                host -> afterFirstFrame(host, () -> {
                    var anchor = host.anchor("long").orElseThrow().bounds();
                    click(main(), anchor.left() + 20, anchor.top() + 8);
                    afterPopups(host, backend, 1, () -> {
                        popups(backend)
                                .forEach(popup -> heights.add(popup.size().height()));
                        var firstFrame = main().presentCount();
                        rebuild.get().run();
                        afterRepaint(host, main(), firstFrame, () -> {
                            var secondFrame = main().presentCount();
                            rebuild.get().run();
                            afterRepaint(host, main(), secondFrame, () -> {
                                popups(backend)
                                        .forEach(popup ->
                                                heights.add(popup.size().height()));
                                Goldberry.stop();
                            });
                        });
                    });
                })));

        assertEquals(2, heights.size(), "the list was not open both before and after the rebuilds: " + heights);
        assertTrue(heights.getFirst() <= 400, "the list is taller than the work area: " + heights);
        assertEquals(heights.getFirst(), heights.getLast(), 0.5f, "the list changed height when re-described");
    }

    @Test
    @Timeout(20)
    @DisplayName("a combobox's list opens below the field, not inside it")
    void openedBelowTheField() {
        var anchor = new LogicalRect[1];
        var top = new float[1];

        Goldberry.launch(new TestApp(
                new Select("", value -> {}, new Option("london", "London"))
                        .autocomplete(query -> {})
                        .placeholder("Pick a city")
                        .withAttributes(Attributes.NONE.id("city")),
                host -> afterFirstFrame(host, () -> {
                    anchor[0] = host.anchor("city").orElseThrow().bounds();
                    // A click on the field, which focuses the editor and opens.
                    click(main(), anchor[0].left() + 20, anchor[0].top() + 8);
                    afterPopups(host, backend, 1, () -> {
                        top[0] = popups(backend).isEmpty()
                                ? Float.NaN
                                : popups(backend).getFirst().offset().y();
                        Goldberry.stop();
                    });
                })));

        assertFalse(Float.isNaN(top[0]), "no list opened at all");
        var bottom = anchor[0].top() + anchor[0].size().height();
        assertTrue(
                top[0] >= bottom - 0.5f,
                "the list opened at y=" + top[0] + ", and the field runs from "
                        + anchor[0].top() + " to " + bottom
                        + " — so it is drawn over the control it belongs to");
    }

    /// The same placement, from a window that is **not at the origin** and a
    /// display whose work area is **not the whole screen**.
    ///
    /// Every other test here runs the case that hides a coordinate-space bug: a
    /// window at (0,0) with a work area at (0,0) makes screen coordinates and
    /// window coordinates identical, so mixing them is invisible. A real desktop
    /// never looks like that — there is a taskbar and the window has been moved.
    ///
    /// `placeableArea` converts the work area into the window's own space by
    /// subtracting the window's origin, and `Placement` clamps the popup into it.
    /// If those two disagreed the popup would be pushed back up over the control
    /// it belongs to, which is what "it overlaps the text edit" would look like.
    @Test
    @Timeout(20)
    @DisplayName("and still below it from a moved window on a display with a taskbar")
    void openedBelowFromAMovedWindow() {
        var anchor = new LogicalRect[1];
        var top = new float[1];
        // A taskbar 48 tall at the top of a 1600×900 display.
        backend.workArea(LogicalRect.of(0, 48, 1600, 852));

        Goldberry.launch(new TestApp(
                new Select("", value -> {}, new Option("london", "London"))
                        .autocomplete(query -> {})
                        .placeholder("Pick a city")
                        .withAttributes(Attributes.NONE.id("city")),
                host -> afterFirstFrame(host, () -> {
                    main().moveTo(new dev.goldberry.render.model.LogicalPoint(220, 160));
                    anchor[0] = host.anchor("city").orElseThrow().bounds();
                    click(main(), anchor[0].left() + 20, anchor[0].top() + 8);
                    afterPopups(host, backend, 1, () -> {
                        top[0] = popups(backend).isEmpty()
                                ? Float.NaN
                                : popups(backend).getFirst().offset().y();
                        Goldberry.stop();
                    });
                })));

        assertFalse(Float.isNaN(top[0]), "no list opened at all");
        var bottom = anchor[0].top() + anchor[0].size().height();
        assertTrue(
                top[0] >= bottom - 0.5f,
                "the list opened at y=" + top[0] + " in the window's coordinates, and the field"
                        + " runs from " + anchor[0].top() + " to " + bottom
                        + " — the anchor and the placeable area are in different spaces");
    }

    /// The defect of a field that took one character and went dead, because the
    /// popup's **window** took the keyboard.
    ///
    /// Two characters posted at the main window, and both must arrive. The second
    /// is sent after the list is open, which is when the platform would have moved
    /// the keyboard.
    ///
    /// **What this cannot prove**, checked by reverting the fix and watching it
    /// still pass: the headless backend has no window flags, so a popup here never
    /// takes platform focus whatever kind it is. This covers the *router* half —
    /// that nothing inside the popup grabs the focus — and the `NOT_FOCUSABLE`
    /// flag that the fix turned on is beyond anything in this repository to
    /// exercise. Stated rather than left implied, because a test that looks like
    /// it guards something it does not is worse than no test.
    @Test
    @Timeout(20)
    @DisplayName("the list does not take the keyboard off the field it hangs off")
    void theKeyboardStaysOnTheField() {
        var typed = new ArrayList<String>();

        Goldberry.launch(new TestApp(
                new Select("", value -> {}, new Option("london", "London"), new Option("lisbon", "Lisbon"))
                        .autocomplete(typed::add)
                        .placeholder("Pick a city")
                        .withAttributes(Attributes.NONE.id("city")),
                host -> afterFirstFrame(host, () -> {
                    var field = host.anchor("city").orElseThrow().bounds();
                    click(main(), field.left() + 20, field.top() + 8);
                    afterPump(host, () -> {
                        backend.post(new BackendEvent.TextInput(main(), "L"));
                        afterPopups(host, backend, 1, () -> {
                            // The list is open now. This is the keystroke that
                            // used to go to the popup's window instead.
                            backend.post(new BackendEvent.TextInput(main(), "o"));
                            afterPump(host, Goldberry::stop);
                        });
                    });
                })));

        assertEquals(List.of("L", "Lo"), typed, "the second keystroke went somewhere other than the field");
    }

    /// The defect on the other side: an `ATTACHED` popup must take the **pointer** even
    /// though it refuses the keyboard — which is exactly what borrowing the
    /// tooltip flag broke.
    @Test
    @Timeout(20)
    @DisplayName("a value can be picked from the list with the mouse")
    void pickedWithTheMouse() {
        var chosen = new ArrayList<String>();

        Goldberry.launch(new TestApp(
                new Select("", chosen::add, new Option("london", "London"))
                        .autocomplete(query -> {})
                        .placeholder("Pick a city")
                        .withAttributes(Attributes.NONE.id("city")),
                host -> afterFirstFrame(host, () -> {
                    var field = host.anchor("city").orElseThrow().bounds();
                    click(main(), field.left() + 20, field.top() + 8);
                    afterPopups(host, backend, 1, () -> {
                        // The first row, inside the popup's own window.
                        click(popups(backend).getFirst(), 40, 16);
                        afterPump(host, Goldberry::stop);
                    });
                })));

        assertEquals(List.of("london"), chosen, "the panel refused the pointer, or the row reported nothing");
    }

    /// The same fix's other defect: a `tree` expanding a branch is a `setState` in
    /// the **popup's own** tree, which never reaches the widget that opened it —
    /// so the window has to grow from inside `paint`.
    @Test
    @Timeout(20)
    @DisplayName("a tree's popup grows when a branch is expanded")
    void thePopupGrowsWithTheTree() {
        var before = new float[1];
        var after = new float[1];

        Goldberry.launch(new TestApp(
                new Select("", value -> {})
                        .tree(List.of(TreeNode.of(
                                "europe",
                                "Europe",
                                TreeNode.leaf("no", "Norway"),
                                TreeNode.leaf("se", "Sweden"),
                                TreeNode.leaf("dk", "Denmark"))))
                        .placeholder("Choose a region")
                        .withAttributes(Attributes.NONE.id("region")),
                host -> afterFirstFrame(host, () -> {
                    var field = host.anchor("region").orElseThrow().bounds();
                    click(main(), field.left() + 20, field.top() + 8);
                    afterPopups(host, backend, 1, () -> {
                        var popup = popups(backend).getFirst();
                        var frame = popup.presentCount();
                        before[0] = popup.size().height();
                        // The first row is a branch in a leaf-only tree.
                        click(popup, 40, 16);
                        afterRepaint(host, popup, frame, () -> {
                            after[0] = popups(backend).isEmpty()
                                    ? Float.NaN
                                    : popups(backend).getFirst().size().height();
                            Goldberry.stop();
                        });
                    });
                })));

        assertFalse(Float.isNaN(before[0]), "no list opened at all");
        assertTrue(
                after[0] > before[0] + 1,
                "the popup was " + before[0] + " tall and is " + after[0]
                        + " after three rows appeared in it, so they were drawn"
                        + " into a window that had no room for them");
    }

    /// **The defect this pins.** `build` re-described an open list only for a
    /// `multiple` or a `tree`, on the reasoning that a single-valued select shuts
    /// its list the moment a row is picked and so has nothing left to refresh.
    ///
    /// Typeahead is the case that reasoning forgets: a letter moves the
    /// selection with the list **still open**, so the rows kept the `:checked`
    /// they were opened with. A user typing down a list watched the value in the
    /// closed field change and the tick in the open list stay where it was —
    /// which is a control disagreeing with itself in the one moment both halves
    /// are on screen.
    ///
    /// Asserted on the popup's own **pixels**, because nothing else in this
    /// window can tell "the rows were described again" from "the value moved":
    /// the rows do not move, the popup does not resize, and the only thing that
    /// changes is which row is drawn as the chosen one.
    @Test
    @Timeout(20)
    @DisplayName("a letter typed into an open list moves the tick and not only the value")
    void typeaheadRefreshesTheOpenList() {
        var picked = new ArrayList<String>();
        var value = Property.of("london");
        var before = new AtomicReference<byte[]>();
        var after = new AtomicReference<byte[]>();

        Goldberry.launch(new TestApp(
                Select.of(
                                value,
                                chosen -> {
                                    picked.add(chosen);
                                    value.set(chosen);
                                },
                                new Option("london", "London"),
                                new Option("paris", "Paris"))
                        .withAttributes(Attributes.NONE.id("city")),
                host -> afterFirstFrame(host, () -> {
                    var field = host.anchor("city").orElseThrow().bounds();
                    click(main(), field.left() + 20, field.top() + 8);
                    afterPopups(host, backend, 1, () -> {
                        var popup = popups(backend).getFirst();
                        var frame = popup.presentCount();
                        before.set(pixels(popups(backend).getFirst()));
                        // At the **popup's** window: a plain select puts the
                        // keyboard on the row its value names when it opens, and
                        // the list reads the letter before that row does.
                        backend.post(new BackendEvent.TextInput(popups(backend).getFirst(), "p"));
                        afterRepaint(host, popup, frame, () -> {
                            after.set(pixels(popups(backend).getFirst()));
                            Goldberry.stop();
                        });
                    });
                })));

        assertEquals(List.of("paris"), picked, "the letter never reached the typeahead");
        assertFalse(
                Arrays.equals(before.get(), after.get()),
                "the open list drew exactly the same picture after the value moved, so its rows are"
                        + " still describing the selection the list was opened with");
    }

    /// A window's last painted frame as bytes, so two of them can be compared —
    /// see [#typeaheadRefreshesTheOpenList].
    private static byte[] pixels(HeadlessWindow window) {
        var frame = window.lastFrame().orElseThrow();
        var bytes = new byte[frame.pixels().remaining()];
        frame.pixels().duplicate().get(bytes);
        return bytes;
    }
}
