package dev.goldberry.widgets.controls.slider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.goldberry.bind.Property;
import dev.goldberry.bind.registry.ActionRegistry;
import dev.goldberry.bind.registry.BindingRegistry;
import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.css.cascade.StyleResolver;
import dev.goldberry.css.value.CssLength;
import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.input.key.Key;
import dev.goldberry.input.key.Modifiers;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.layout.Insets;
import dev.goldberry.layout.Length;
import dev.goldberry.layout.Position;
import dev.goldberry.text.Paragraph;
import dev.goldberry.text.flow.TextAlign;
import dev.goldberry.text.font.Font;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Icons;
import dev.goldberry.widgets.Widgets;
import dev.goldberry.widgets.controls.Scale;
import dev.goldberry.widgets.controls.slider.ticks.SliderTicks;
import dev.goldberry.widgets.controls.slider.track.SliderFill;
import dev.goldberry.widgets.controls.slider.track.SliderGroove;
import dev.goldberry.widgets.controls.slider.track.SliderMark;
import dev.goldberry.widgets.controls.slider.track.SliderRest;
import dev.goldberry.widgets.controls.slider.track.SliderSpan;
import dev.goldberry.widgets.controls.slider.track.SliderThumb;
import dev.goldberry.widgets.controls.slider.track.SliderTrack;

/// The sixth control, and the first whose value is **a number rather than a
/// state**.
///
/// Read more: [Slider](https://goldberry.dev/docs/components/values.html#slider).
///
/// [ToggleTest] proved a gesture. What is new here is that no stylesheet can name
/// where the thumb goes, because the position came out of a model — so the widget
/// places it, and the arithmetic it does on the way (snap, clamp, step) is the
/// part a value assertion has to hold down.
class SliderTest {

    private final List<Double> asked = new ArrayList<>();

    private Slider slider(double min, double max, double value, double step) {
        return new Slider(min, max, value, step, null, asked::add, false, Attributes.NONE);
    }

    /// The node a stylesheet and the router both mean by `slider`.
    ///
    /// A [Slider] is no longer that node: it is a composition that styles nothing
    /// and builds [SliderControl], which is `scroll`'s and `tabs`' arrangement and
    /// is there so that one `slider` rule matches one element. The arithmetic
    /// is unchanged; the handlers are the node's.
    ///
    /// Built with the **default** thumb width, which is what a control gets before
    /// any `render` has resolved `--gb-slider-thumb-size` — and, on the shipped
    /// stylesheet, what it gets afterwards too.
    private static SliderControl control(Slider slider) {
        return new SliderControl(slider, SliderControl.THUMB, value -> {});
    }

    /// The groove inside a slider's track, which is where the fill, the thumb and
    /// the rest live, one level down from the track.
    private static SliderGroove groove(Slider slider) {
        return (SliderGroove)
                ((SliderTrack) control(slider).children().getFirst()).children().getFirst();
    }

    /// The resolved style of a node reached by child indices from the **styled**
    /// root of a widget's element tree — `styleOf(slider, 0, 0, 1)` is the thumb.
    ///
    /// The walk starts at the first styled element rather than at the root,
    /// because a `Slider` describes a `slider` and is not one: its own element
    /// carries no CSS type and resolving against it would hand back the defaults
    /// for every assertion here. This is [WidgetParityTest]'s `styledElement`
    /// walk, in miniature and for the same reason.
    private static ComputedStyle styleOf(Widget widget, int... path) {
        var resolver = new StyleResolver(Controls.stylesheets(Theme.NORD_DARK));
        var element = styledRoot(new ElementTree(widget).root());
        for (var index : path) {
            element = element.children().get(index);
        }
        return ComputedStyle.of(resolver.resolve(element), CssLength.Context.DEFAULT);
    }

    private static Element styledRoot(Element element) {
        return element.widget() instanceof Styled
                ? element
                : styledRoot(element.children().getFirst());
    }

    /// A [Paints.Context] that answers one length and refuses everything else.
    ///
    /// Everything else is **refused rather than defaulted**, which is the point:
    /// a `slider`'s `render` may read the cascade for exactly one thing, and a
    /// stub that quietly answered a font would let a future edit start shaping
    /// text in a paint without this test noticing. The renderer is the real
    /// context and `SliderGeometryTest` is where it runs.
    private record TokenContext(double thumb) implements Paints.Context {

        @Override
        public Font font(ComputedStyle style) {
            throw new UnsupportedOperationException("a slider's render has no text");
        }

        @Override
        public Paragraph paragraph(ComputedStyle style, String text) {
            throw new UnsupportedOperationException("a slider's render has no text");
        }

        @Override
        public double nowMillis() {
            throw new UnsupportedOperationException("a slider does not animate itself: a drag is 1:1");
        }

        @Override
        public int color(String name, int fallback) {
            throw new UnsupportedOperationException("a slider reads no colour token");
        }

        @Override
        public double length(String name, double fallback) {
            assertEquals(SliderControl.THUMB_TOKEN, name, "the only token a slider asks for");
            return thumb;
        }

        @Override
        public boolean reducedMotion() {
            throw new UnsupportedOperationException("a slider does not animate itself: a drag is 1:1");
        }
    }

    @Nested
    @DisplayName("markup and Java build the same tree")
    class Parity {

        @Test
        @DisplayName("the Java-built and KDL-built sliders are equal values")
        void javaAndKdlAgree() {
            var fromJava =
                    new Slider(0, 100, 40, 5, null, null, false, new Attributes("gain", Set.of("vertical"), "gain"));

            var fromKdl = Widgets.inflater().inflateAll(KdlParser.parse("""
                    slider id="gain" class="vertical" min=0 max=100 value=40 step=5
                    """)).getFirst();

            assertEquals(fromJava, fromKdl);
        }

        @Test
        @DisplayName("a slider is CSS-selectable by type, id and class")
        void cssSelectable() {
            var sheets = List.of(Stylesheet.parse(CascadeLayer.APPLICATION, """
                    slider   { gap: 1px }
                    #gain    { gap: 2px }
                    .vertical { gap: 3px }
                    """));
            var tree = new ElementTree(
                    new Slider(0, 1, 0.5, 0, null, null, false, new Attributes("gain", Set.of("vertical"), "gain")));

            // The `slider` node, which is what `SliderState` builds rather than
            // what the document wrote -- and the point of the split: `#gain` and
            // `.vertical` reach it because a composition hands its attributes to
            // the node that carries its name.
            assertEquals(
                    Length.points(2),
                    ComputedStyle.of(
                                    new StyleResolver(sheets).resolve(styledRoot(tree.root())),
                                    CssLength.Context.DEFAULT)
                            .gap());
        }

        /// A contradiction is refused; a half-typed number is not. `max <= min`
        /// has no reading at all, while a mistyped `min=` is a document being
        /// edited, which reload is deliberately forgiving about.
        @Test
        @DisplayName("a range that is not a range is refused at construction")
        void badRangeRefused() {
            assertThrows(IllegalArgumentException.class, () -> slider(1, 1, 1, 0));
            assertThrows(IllegalArgumentException.class, () -> slider(10, 0, 5, 0));
            assertThrows(IllegalArgumentException.class, () -> slider(0, 1, 0.5, -1));
        }

        @Test
        @DisplayName("a non-numeric attribute falls back rather than failing the window")
        void nonNumericFallsBack() {
            var slider =
                    (Slider) Widgets.inflater().inflateAll(KdlParser.parse("""
                    slider min="oops" max=10 value=3
                    """)).getFirst();

            assertEquals(0, slider.min());
            assertEquals(10, slider.max());
        }
    }

    @Nested
    @DisplayName("the value")
    class Value {

        @Test
        @DisplayName("the fraction is where the thumb goes, and it is the value mapped to 0..1")
        void fractionMapsTheRange() {
            assertEquals(0.0, slider(0, 100, 0, 0).fraction(), 1e-9);
            assertEquals(0.4, slider(0, 100, 40, 0).fraction(), 1e-9);
            assertEquals(1.0, slider(0, 100, 100, 0).fraction(), 1e-9);
            // A range that does not start at zero is the case an off-by-one gets
            // wrong: 5 of 1..9 is the middle, not 5/9.
            assertEquals(0.5, slider(1, 9, 5, 0).fraction(), 1e-9);
        }

        /// A model outside the range is an application bug, and a thumb rendered
        /// off the end of its track is a worse way to report it than one pinned
        /// at the end.
        @Test
        @DisplayName("a value outside the range is clamped rather than trusted")
        void resolvedIsClamped() {
            assertEquals(10, slider(0, 10, 999, 0).resolved(), 1e-9);
            assertEquals(0, slider(0, 10, -5, 0).resolved(), 1e-9);
            assertEquals(1.0, slider(0, 10, 999, 0).fraction(), 1e-9);
        }

        @Test
        @DisplayName("a bound slider shows the property, and takes any Number")
        void boundShowsTheProperty() {
            Property<Number> gain = Property.of(3);
            var slider = new Slider(0, 10, 0, 0, gain, asked::add, false, null);

            assertEquals(3, slider.resolved(), 1e-9, "an Integer model is at least as likely as a Double");
            gain.set(7.5);
            assertEquals(7.5, slider.resolved(), 1e-9);
        }

        @Test
        @DisplayName("a non-numeric or null property falls back to the widget's value")
        void nonNumberFallsBack() {
            assertEquals(4, new Slider(0, 10, 4, 0, Property.of("loud"), null, false, null).resolved(), 1e-9);
            assertEquals(4, new Slider(0, 10, 4, 0, Property.of(null), null, false, null).resolved(), 1e-9);
        }

        /// The binding rule in one assertion: dragging a bound slider whose handler does
        /// nothing moves neither the property nor the thumb.
        @Test
        @DisplayName("a handler that does nothing leaves the thumb where it was")
        void controlled() {
            var gain = Property.of(2.0);
            var slider = new Slider(0, 10, 0, 0, gain, value -> {}, false, null);

            control(slider).onKey(press(Key.RIGHT));

            assertEquals(2.0, gain.get(), 1e-9);
            assertEquals(2.0, slider.resolved(), 1e-9);
        }
    }

    @Nested
    @DisplayName("snapping, which the control does so the application does not")
    class Snapping {

        /// A model may hold a value off the grid — nothing snaps it on the way
        /// in, because that would be the control overruling the model. So an
        /// arrow offers the next value the user can **reach**: from 40 on a grid
        /// of 25 that is 50, not `40 + 25` rounded to 75.
        @Test
        @DisplayName("an arrow offers the next reachable value, not the current plus a step")
        void stepGoesToTheGrid() {
            control(slider(0, 100, 40, 25)).onKey(press(Key.RIGHT));
            control(slider(0, 100, 40, 25)).onKey(press(Key.LEFT));
            // Already on the grid: the two readings agree, which is every other
            // time.
            control(slider(0, 100, 50, 25)).onKey(press(Key.RIGHT));

            assertEquals(List.of(50.0, 25.0, 75.0), asked);
        }

        /// A slider from 1 to 10 stepping by 2 offers 1, 3, 5, 7, 9 — the values
        /// reachable *from where the track starts*. Snapping from zero would
        /// offer 2, 4, 6, 8, 10 and make `min` unreachable, which is the more
        /// surprising of the two and hides at the end of the track.
        @Test
        @DisplayName("steps are counted from min, not from zero")
        void stepsCountFromMin() {
            control(slider(1, 10, 1, 2)).onKey(press(Key.RIGHT));
            control(slider(1, 10, 1, 2)).onKey(press(Key.HOME));

            assertEquals(List.of(3.0, 1.0), asked);
        }

        /// 0..10 stepping by 3 has a grid of 0, 3, 6, 9. `End` must still reach
        /// 10: `max` is a value the slider promises, and a user who presses End
        /// and lands on 9 has been told the end of the track is not the end.
        @Test
        @DisplayName("the ends are reachable even when the range is not a whole number of steps")
        void endsAreAlwaysReachable() {
            control(slider(0, 10, 9, 3)).onKey(press(Key.END));
            control(slider(0, 10, 3, 3)).onKey(press(Key.HOME));

            assertEquals(List.of(10.0, 0.0), asked);
        }

        @Test
        @DisplayName("step 0 is continuous and reports what it was given")
        void continuous() {
            control(slider(0, 1, 0.5, 0)).onKey(press(Key.RIGHT));

            assertEquals(0.51, asked.getFirst(), 1e-9, "a hundredth of the range");
        }
    }

    @Nested
    @DisplayName("the keyboard")
    class Keyboard {

        @Test
        @DisplayName("both arrow pairs step, because the axis is the stylesheet's")
        void bothPairsStep() {
            control(slider(0, 100, 50, 10)).onKey(press(Key.RIGHT));
            control(slider(0, 100, 50, 10)).onKey(press(Key.UP));
            control(slider(0, 100, 50, 10)).onKey(press(Key.LEFT));
            control(slider(0, 100, 50, 10)).onKey(press(Key.DOWN));

            assertEquals(List.of(60.0, 60.0, 40.0, 40.0), asked);
        }

        @Test
        @DisplayName("PageUp and PageDown take ten steps, and Home and End the ends")
        void largeSteps() {
            control(slider(0, 100, 50, 1)).onKey(press(Key.PAGE_UP));
            control(slider(0, 100, 50, 1)).onKey(press(Key.PAGE_DOWN));
            control(slider(0, 100, 50, 1)).onKey(press(Key.HOME));
            control(slider(0, 100, 50, 1)).onKey(press(Key.END));

            assertEquals(List.of(60.0, 40.0, 0.0, 100.0), asked);
        }

        /// The reason the router tries the focused chain *before* scope traversal, and
        /// the first control that actually relies on it: a slider inside a focus
        /// scope must keep its own arrows.
        @Test
        @DisplayName("an arrow is consumed even when the value did not move")
        void arrowsAreAlwaysConsumed() {
            var event = press(Key.RIGHT);
            control(slider(0, 10, 10, 1)).onKey(event);

            assertTrue(
                    event.isConsumed(),
                    "a slider at its maximum still owns Right; letting it through would move focus");
        }

        /// Deliberately different from every control before this: holding an
        /// arrow to run a value up is how a slider is used, while holding Space
        /// on a checkbox to flutter it is not.
        @Test
        @DisplayName("a repeat steps again, unlike every other control")
        void repeatsStep() {
            control(slider(0, 100, 50, 10))
                    .onKey(new KeyEvent(KeyEvent.Kind.PRESSED, Key.RIGHT, Modifiers.NONE, true, null));

            assertEquals(List.of(60.0), asked);
        }

        @Test
        @DisplayName("a modified arrow is left alone")
        void modifiedArrowIgnored() {
            control(slider(0, 100, 50, 10))
                    .onKey(new KeyEvent(
                            KeyEvent.Kind.PRESSED, Key.RIGHT, new Modifiers(true, false, false, false), false, null));

            assertTrue(asked.isEmpty());
        }
    }

    @Nested
    @DisplayName("the drag: one to one, with no animation")
    class Drag {

        /// A press jumps the value to where it landed. The fraction comes from
        /// the router's local coordinates, which is the only way a widget can
        /// know how far along itself a pointer is — mapped over the
        /// thumb's **travel**, which is where the thumb can actually go.
        ///
        /// 60px along a 200px track with a 16px thumb is `(60 − 8) / 184`, not
        /// `60 / 200`: the centre of the disc starts 8px in.
        @Test
        @DisplayName("a press jumps the value to where it landed")
        void pressJumps() {
            control(slider(0, 100, 0, 0)).onPointer(at(PointerEvent.Kind.PRESSED, 60, 200));

            // A tolerance because the fraction comes off `float` coordinates:
            // the router reports pixels, and a pixel is a float everywhere else
            // in the toolkit.
            assertEquals(1, asked.size());
            assertEquals(100 * 52 / 184.0, asked.getFirst(), 1e-4);
        }

        @Test
        @DisplayName("a move while held follows the pointer exactly")
        void dragFollows() {
            var control = control(slider(0, 100, 0, 0));
            control.onPointer(at(PointerEvent.Kind.PRESSED, 20, 200));
            control.onPointer(at(PointerEvent.Kind.MOVED, 150, 200));

            assertEquals(2, asked.size());
            assertEquals(100 * 12 / 184.0, asked.get(0), 1e-4);
            assertEquals(100 * 142 / 184.0, asked.get(1), 1e-4);
        }

        /// **The whole of the travel mapping, as three numbers.** The prize is 8px at each
        /// end, so the test has to be specific about where those 8px went: the
        /// mapping is asserted against the thumb's width at both extremes and in
        /// the middle, and the old full-width mapping fails all three.
        ///
        /// The ends are what the entry was about. A finger at `x = 0` is asking
        /// for `min` and a finger at `x = width` is asking for `max`, and under
        /// the old mapping both were right — what was wrong is everything in
        /// between, worst at `x = 8` and `x = width − 8`, where the *thumb's own
        /// centre* sits when the value is at an end. Under the travel mapping
        /// those two are exactly `min` and `max`; under the full-width one they
        /// were 4% and 96% of the range, so a user who dragged to the end of the
        /// track and looked at the readout saw a number that was not the maximum.
        @Test
        @DisplayName("the pointer maps over the travel: half a thumb in is min, half a thumb short is max")
        void mapsOverTheTravel() {
            var control = control(slider(0, 100, 0, 0));
            var thumb = SliderControl.THUMB;
            var width = 216f;

            // Where the thumb's centre rests at each end of the range.
            control.onPointer(at(PointerEvent.Kind.PRESSED, (float) (thumb / 2), width));
            control.onPointer(at(PointerEvent.Kind.PRESSED, (float) (width - thumb / 2), width));
            // And the middle, which the two mappings agree about and which would
            // still pass if this test asserted nothing else.
            control.onPointer(at(PointerEvent.Kind.PRESSED, width / 2, width));

            assertEquals(0.0, asked.get(0), 1e-4, "the thumb's centre at its leftmost is exactly min");
            assertEquals(100.0, asked.get(1), 1e-4, "and at its rightmost, exactly max");
            assertEquals(50.0, asked.get(2), 1e-4, "the centre of the track is the centre of the travel");
        }

        /// Monotonic and reaching both ends: the two properties the old mapping
        /// had and this one must not lose, checked over the whole track rather
        /// than argued.
        ///
        /// Beyond the ends it **clamps**, which is not a rounding detail. The
        /// press takes the pointer until the release, so a drag that
        /// wanders off the track arrives here with a local coordinate outside the
        /// box — and `x = −40` has to mean `min` rather than a value below it.
        @Test
        @DisplayName("the mapping is monotonic, clamps outside the track, and reaches both ends")
        void monotonicAndClamped() {
            var control = control(slider(0, 100, 0, 0));
            for (var x = -40; x <= 240; x += 4) {
                control.onPointer(at(PointerEvent.Kind.PRESSED, x, 200));
            }

            assertEquals(0.0, asked.getFirst(), 1e-9, "off the left end is min, not less");
            assertEquals(100.0, asked.getLast(), 1e-9, "off the right end is max, not more");
            for (var i = 1; i < asked.size(); i++) {
                assertTrue(
                        asked.get(i) >= asked.get(i - 1),
                        "the value must never go backwards as the pointer goes forwards, and it did at "
                                + asked.get(i - 1) + " -> " + asked.get(i));
            }
        }

        /// A track no wider than its thumb has **no travel**, and the mapping
        /// falls back to the position fraction rather than dividing by zero or
        /// answering a constant. Still monotonic, still reaches both ends — which
        /// is the whole of what is being preserved.
        @Test
        @DisplayName("a track narrower than its own thumb still maps, over what is left")
        void aTrackWithNoTravel() {
            var control = control(slider(0, 100, 0, 0));

            control.onPointer(at(PointerEvent.Kind.PRESSED, 0, 12));
            control.onPointer(at(PointerEvent.Kind.PRESSED, 6, 12));
            control.onPointer(at(PointerEvent.Kind.PRESSED, 12, 12));

            assertEquals(List.of(0.0, 50.0, 100.0), asked);
        }

        /// The banked number is the one the mapping uses, which is what makes
        /// `--gb-slider-thumb-size` a token an author can actually set rather
        /// than a number the widget merely reads.
        @Test
        @DisplayName("a fatter thumb moves the mapping with it")
        void theThumbWidthIsTheTokens() {
            new SliderControl(slider(0, 100, 0, 0), 40, value -> {}).onPointer(at(PointerEvent.Kind.PRESSED, 20, 200));

            // 20px in on a 200px track: the centre of a 40px thumb starts at 20,
            // so this is exactly min -- where a 16px thumb would have read 7.6%.
            assertEquals(0.0, asked.getFirst(), 1e-4);
        }

        /// The widget asks for the number, and it asks **at `render`**, which is
        /// the one place a widget is handed the cascade. The banking itself is
        /// [SliderState]'s; what this holds is that the read happens at all.
        @Test
        @DisplayName("render resolves the thumb token and banks it")
        void renderBanksTheThumbWidth() {
            var banked = new ArrayList<Double>();
            var control = new SliderControl(slider(0, 100, 0, 0), SliderControl.THUMB, banked::add);

            control.render(styleOf(slider(0, 100, 0, 0)), List.of(), new TokenContext(24));

            assertEquals(List.of(24.0), banked, "the token is read through the context, not assumed");
        }

        /// The shipped stylesheet's own answer, so that the default in Java and
        /// the declaration in CSS cannot drift apart: `SliderControl.THUMB` is
        /// what a control uses until a `render` says otherwise, and what
        /// `--gb-slider-thumb-size` resolves to had better be the same number.
        @Test
        @DisplayName("the token's shipped value is the Java default")
        void theTokenAgreesWithTheDefault() {
            assertEquals(
                    Length.points((float) SliderControl.THUMB),
                    styleOf(slider(0, 100, 0, 0), 0, 0, 1).width(),
                    "a thumb that is not `SliderControl.THUMB` wide is a pointer that is out by the difference");
        }

        /// `dragX()` is NaN with no button held, which is the router reporting
        /// "no gesture" through the arithmetic rather than through a flag. A
        /// slider that acted on a bare hover would change its value as the
        /// pointer crossed it.
        @Test
        @DisplayName("a move with no button held does nothing")
        void hoverDoesNotDrag() {
            var event = new PointerEvent(PointerEvent.Kind.MOVED, 150, 10, null, 0, null);
            event.localTo(new PointerEvent.Local(150, 10, 200, 32));

            control(slider(0, 100, 0, 0)).onPointer(event);

            assertTrue(asked.isEmpty(), "hovering a slider must not move it");
        }

        @Test
        @DisplayName("a vertical slider inverts, because a fader's minimum is at the bottom")
        void verticalInverts() {
            var slider =
                    new Slider(0, 100, 0, 0, null, asked::add, false, new Attributes(null, Set.of("vertical"), null));
            var event =
                    new PointerEvent(PointerEvent.Kind.PRESSED, 10, 30, PointerEvent.Button.PRIMARY, 1, 10, 30, null);
            // A quarter of the way down a 200-tall fader is three quarters up it.
            event.localTo(new PointerEvent.Local(10, 50, 32, 200));

            control(slider).onPointer(event);

            // (50 - 8) / (200 - 16) of the way down, inverted: the travel
            // mapping applies on the cross axis exactly as it does along one.
            assertEquals(1, asked.size());
            assertEquals(100 * (1 - 42 / 184.0), asked.getFirst(), 1e-4);
        }

        @Test
        @DisplayName("a disabled slider refuses the pointer and the keyboard")
        void disabledRefuses() {
            var slider = new Slider(0, 100, 50, 10, null, asked::add, true, null);

            control(slider).onPointer(at(PointerEvent.Kind.PRESSED, 60, 200));
            control(slider).onKey(press(Key.RIGHT));

            assertTrue(asked.isEmpty());
            assertFalse(control(slider).isFocusable(), "a disabled control leaves the Tab order");
        }

        /// A widget poked directly, with no layout behind it, gets
        /// `Local.UNKNOWN` — zero-sized, so `fractionX()` is 0 rather than a
        /// division by zero.
        @Test
        @DisplayName("a press with no layout behind it reads as the start of the track")
        void unlaidOutIsZero() {
            control(slider(0, 100, 50, 0))
                    .onPointer(new PointerEvent(
                            PointerEvent.Kind.PRESSED, 5, 5, PointerEvent.Button.PRIMARY, 1, 5, 5, null));

            assertEquals(List.of(0.0), asked);
        }

        private PointerEvent at(PointerEvent.Kind kind, float x, float width) {
            var event = new PointerEvent(kind, x, 16, PointerEvent.Button.PRIMARY, 1, 0, 16, null);
            event.localTo(new PointerEvent.Local(x, 16, width, 32));
            return event;
        }
    }

    @Nested
    @DisplayName("spans: stretches of the range marked in the groove")
    class Spans {

        private static final Slider.Span WHOLE = new Slider.Span(0, 1);

        @Test
        @DisplayName("none unless asked for, and a slider without them is the slider it always was")
        void noneByDefault() {
            var plain = slider(0, 100, 25, 0);
            assertEquals(List.of(), plain.spans());
            assertEquals(3, groove(plain).children().size(), "fill, thumb, rest");
            assertEquals(plain, plain.spans(List.of()));
        }

        @Test
        @DisplayName("come first in the groove, as fractions of it, so they are painted under the fill and the thumb")
        void firstAsFractions() {
            var slider = slider(0, 200, 50, 0).spans(List.of(new Slider.Span(0, 50), new Slider.Span(100, 150)));
            var parts = groove(slider).children();
            assertEquals(5, parts.size());
            assertEquals(new SliderSpan(0, 0.25, false, false), parts.get(0));
            assertEquals(new SliderSpan(0.5, 0.75, false, false), parts.get(1));
            assertInstanceOf(SliderFill.class, parts.get(2));
            assertInstanceOf(SliderThumb.class, parts.get(3));
            assertInstanceOf(SliderRest.class, parts.get(4));
        }

        @Test
        @DisplayName("are clamped to the range, and one wholly outside it, or empty, is not drawn")
        void clamped() {
            var slider = slider(0, 100, 50, 0)
                    .spans(List.of(
                            new Slider.Span(-50, 10),
                            new Slider.Span(90, 400),
                            new Slider.Span(200, 300),
                            new Slider.Span(40, 40)));
            assertEquals(List.of(new Slider.Span(0, 0.1), new Slider.Span(0.9, 1)), slider.spanFractions());
        }

        @Test
        @DisplayName("go through the scale, as the thumb does")
        void throughTheScale() {
            var fader = new Slider(0, 1, 0.5, 0, 0, null, Scale.decibels(), null, null, false, null)
                    .spans(List.of(new Slider.Span(0, 0.5)));
            var fraction = fader.spanFractions().getFirst();
            assertEquals(0, fraction.from(), 1e-9);
            assertEquals(fader.fraction(), fraction.to(), 1e-9, "a span to the value ends where the thumb is");
        }

        @Test
        @DisplayName("a span is out of flow, inset by its fractions: along the row, or up a fader")
        void placedByInsets() {
            var style = styleOf(slider(0, 100, 50, 0).spans(List.of(WHOLE)), 0, 0, 0);
            var across = new SliderSpan(0.25, 0.75, false, false).render(style, List.of(), new TokenContext(16));
            assertEquals(Position.ABSOLUTE, across.position());
            assertEquals(
                    new Insets(Length.points(0), Length.percent(25), Length.points(0), Length.percent(25)),
                    across.inset());
            var up = new SliderSpan(0.1, 0.6, true, false).render(style, List.of(), new TokenContext(16));
            assertEquals(
                    new Insets(Length.percent(40), Length.points(0), Length.percent(10), Length.points(0)), up.inset());
        }

        @Test
        @DisplayName("the theme colours them, between the groove and the fill")
        void themed() {
            var style = styleOf(slider(0, 100, 50, 0).spans(List.of(WHOLE)), 0, 0, 0);
            assertNotEquals(0, style.background() >>> 24, "a span with no colour would say nothing");
            assertEquals("slider-span", new SliderSpan(0, 1, false, true).cssType());
            assertTrue(new SliderSpan(0, 1, false, true).isDisabled());
        }

        @Test
        @DisplayName("a span that is not one is refused")
        void refused() {
            assertThrows(IllegalArgumentException.class, () -> new Slider.Span(5, 4));
            assertThrows(IllegalArgumentException.class, () -> new Slider.Span(Double.NaN, 4));
        }
    }

    @Nested
    @DisplayName("marks: points of the range notched in the groove")
    class Marks {

        @Test
        @DisplayName("none unless asked for, and a slider without them is the slider it always was")
        void noneByDefault() {
            var plain = slider(0, 100, 25, 0);
            assertEquals(List.of(), plain.marks());
            assertEquals(plain, plain.marks(List.of()));
            assertEquals(plain, plain.spans(List.of()).marks(List.of()), "the withers keep each other's components");
        }

        @Test
        @DisplayName("come after the fill and before the thumb, so they show over the fill and under the thumb")
        void afterTheFill() {
            var slider = slider(0, 200, 50, 0)
                    .spans(List.of(new Slider.Span(0, 100)))
                    .marks(List.of(50.0, 150.0));
            var parts = groove(slider).children();
            assertEquals(6, parts.size());
            assertInstanceOf(SliderSpan.class, parts.get(0));
            assertInstanceOf(SliderFill.class, parts.get(1));
            assertEquals(new SliderMark(0.25, false, false), parts.get(2));
            assertEquals(new SliderMark(0.75, false, false), parts.get(3));
            assertInstanceOf(SliderThumb.class, parts.get(4));
            assertInstanceOf(SliderRest.class, parts.get(5));
        }

        @Test
        @DisplayName("only those strictly inside the range, in order and once, through the scale")
        void inside() {
            var slider = slider(0, 100, 50, 0).marks(List.of(70.0, 0.0, 30.0, 100.0, -5.0, 30.0, 400.0));
            assertEquals(List.of(0.3, 0.7), slider.markFractions());
            var fader =
                    new Slider(0, 1, 0.5, 0, 0, null, Scale.decibels(), null, null, false, null).marks(List.of(0.5));
            assertEquals(
                    fader.fraction(), fader.markFractions().getFirst(), 1e-9, "a mark at the value is under the thumb");
        }

        @Test
        @DisplayName("a mark is out of flow, both insets meeting at its point: along the row, or up a fader")
        void placedByInsets() {
            var style = styleOf(slider(0, 100, 50, 0).marks(List.of(50.0)), 0, 0, 1);
            var across = new SliderMark(0.25, false, false).render(style, List.of(), new TokenContext(16));
            assertEquals(Position.ABSOLUTE, across.position());
            assertEquals(
                    new Insets(Length.points(0), Length.percent(75), Length.points(0), Length.percent(25)),
                    across.inset());
            var up = new SliderMark(0.25, true, false).render(style, List.of(), new TokenContext(16));
            assertEquals(
                    new Insets(Length.percent(75), Length.points(0), Length.percent(25), Length.points(0)), up.inset());
        }

        @Test
        @DisplayName("the theme colours them, unlike the groove they cut")
        void themed() {
            var slider = slider(0, 100, 50, 0).marks(List.of(50.0));
            var mark = styleOf(slider, 0, 0, 1);
            var groove = styleOf(slider, 0, 0);
            assertNotEquals(0, mark.background() >>> 24, "a mark with no colour would say nothing");
            assertNotEquals(groove.background(), mark.background());
            assertEquals("slider-mark", new SliderMark(0.5, false, true).cssType());
            assertTrue(new SliderMark(0.5, false, true).isDisabled());
        }

        @Test
        @DisplayName("a mark that is not a number is refused")
        void refused() {
            assertThrows(
                    IllegalArgumentException.class, () -> slider(0, 1, 0, 0).marks(List.of(Double.NaN)));
        }
    }

    @Nested
    @DisplayName("the parts")
    class Parts {

        @Test
        @DisplayName("the fill and the rest split the groove in the value's proportion")
        void fillAndRestSplit() {
            var parts = groove(slider(0, 100, 25, 0)).children();

            assertEquals(0.25, ((SliderFill) parts.get(0)).fraction(), 1e-9);
            assertEquals(0.75, ((SliderRest) parts.get(2)).fraction(), 1e-9);
        }

        /// The groove is inside the track, and the track is what the value is
        /// measured along — which is the structural half of measuring a value
        /// along a part.
        @Test
        @DisplayName("the track holds the groove, and the slider holds the track")
        void anatomy() {
            var track = (SliderTrack) control(slider(0, 100, 25, 0)).children().getFirst();

            assertEquals("slider-track", track.cssType());
            assertEquals("slider-groove", ((SliderGroove) track.children().getFirst()).cssType());
            assertEquals(
                    "slider-track",
                    control(slider(0, 100, 25, 0)).localPart(),
                    "the value is a position along the track, not along the control");
        }

        /// The thumb is placed by that ratio and by nothing else. This is what
        /// says the position never became a transform — which is the thing a
        /// stylesheet could not have expressed.
        @Test
        @DisplayName("the thumb carries no transform of its own")
        void thumbHasNoTransform() {
            var style = styleOf(slider(0, 100, 25, 0), 0, 0, 1);

            assertTrue(
                    style.transform().isNone(),
                    "a slider's thumb is placed by layout; a transform could not express it");
        }

        /// **The readout is aligned to its trailing edge**, which is what the
        /// fixed width is for. A column of numbers beside a row of faders lines
        /// up on its units column; left-aligned in a 40px box, `9%` and `100%`
        /// start in the same place and end nowhere near each other.
        ///
        /// This was open as a defect for the whole of `slider`'s life with the
        /// reason "the CSS subset has no `text-align`" — which was true of the
        /// subset and, it turned out, never true of the paragraph. `end` rather
        /// than `right`, because the subset's alignment keywords are logical.
        @Test
        @DisplayName("the value label is aligned to the trailing edge of its fixed box")
        void theReadoutIsRightAligned() {
            var labelled = new Slider(
                    0,
                    100,
                    25,
                    0,
                    0,
                    "%.0f%%",
                    dev.goldberry.widgets.controls.Scale.LINEAR,
                    null,
                    null,
                    false,
                    Attributes.NONE);
            var style = styleOf(labelled, 1);

            assertEquals(Length.points(48), style.width(), "a fixed box is what makes an alignment mean anything");
            assertEquals(TextAlign.END, style.textAlign());
            assertEquals(TextAlign.END, style.textFlow().textAlign(), "and it reaches the paragraph");
        }

        @Test
        @DisplayName("the slider's metrics: groove 4, thumb 16, hit target 32")
        void metrics() {
            var slider = slider(0, 100, 25, 0);

            var control = styleOf(slider);
            var track = styleOf(slider, 0);
            var groove = styleOf(slider, 0, 0);
            var thumb = styleOf(slider, 0, 0, 1);

            assertEquals(Length.points(32), control.height(), "a hit target is at least 32");
            assertEquals(
                    Length.points(32),
                    track.height(),
                    "the track is the whole hit target: it is what the pointer is mapped along");
            assertEquals(Length.points(4), groove.height(), "the groove is 4px");
            assertEquals(Length.points(16), thumb.width());
            assertEquals(Length.points(16), thumb.height());
        }

        /// The marks name the positions the thumb's **centre** reaches, and that
        /// centre stops half a thumb short of each end. The padding is therefore
        /// not decoration: it is the same 16 the thumb is, halved, and a scale
        /// without it points at values the thumb can never sit on.
        @Test
        @DisplayName("the tick row is inset by half a thumb at each end")
        void ticksAreInsetByHalfAThumb() {
            var slider = new Slider(0, 100, 25, 0, 5, null, Scale.LINEAR, null, null, false, null);

            var ticks = styleOf(slider, 0, 1);
            var thumb = styleOf(slider, 0, 0, 1);

            // The relation rather than the number: 8 is half of 16 because the
            // marks name where the thumb's centre can be, so a theme that moved
            // the thumb would have to move this with it.
            if (thumb.width() instanceof Length.Points(var width)
                    && ticks.padding().left() instanceof Length.Points(var left)
                    && ticks.padding().right() instanceof Length.Points(var right)) {
                assertEquals(width / 2, left, 1e-6, "the scale starts under the thumb's centre");
                assertEquals(width / 2, right, 1e-6, "and ends under it");
            } else {
                fail("the slider's metrics are points, not percentages");
            }
        }

        /// A slider's drag is **1:1, with no animation**. A thumb that eased
        /// toward the pointer would lag the finger, so `slider` is deliberately
        /// absent from the shared transition rule.
        @Test
        @DisplayName("the control declares no transition, so a drag cannot lag")
        void noTransitionOnTheControl() {
            var resolver = new StyleResolver(Controls.stylesheets(Theme.NORD_DARK));
            var tree = new ElementTree(slider(0, 100, 25, 0));

            var style = ComputedStyle.of(resolver.resolve(tree.root()), CssLength.Context.DEFAULT);

            assertTrue(style.transitions().isEmpty(), "a slider must not animate its own value");
        }
    }

    /// The catalogue's optional tick marks and value label, and a fader's
    /// optional dB scale mapping — the three things `slider` shipped without.
    @Nested
    @DisplayName("the scale, the marks and the readout")
    class Optional {

        private Slider slider(int ticks, String format, Scale scale) {
            return new Slider(0, 100, 25, 0, ticks, format, scale, null, asked::add, false, null);
        }

        @Test
        @DisplayName("no label and no marks unless asked for, which is what most sliders are")
        void absentByDefault() {
            var plain = SliderTest.this.slider(0, 100, 25, 0);
            var track = (SliderTrack) control(plain).children().getFirst();

            assertEquals(1, control(plain).children().size(), "the track, and nothing beside it");
            assertEquals(1, track.children().size(), "the groove, and nothing under it");
            assertNull(plain.text());
        }

        @Test
        @DisplayName("a format turns the value into a label, in Locale.ROOT")
        void formatMakesALabel() {
            assertEquals("25%", slider(0, "%.0f%%", null).text());
            // The locale is pinned, not inherited: a machine set to de_DE would
            // otherwise draw `0,5` where CI drew `0.5`, and the golden that
            // failed would be unreproducible anywhere else.
            assertEquals("0.5", new Slider(0, 1, 0.5, 0, 0, "%.1f", null, null, null, false, null).text());
        }

        @Test
        @DisplayName("the label is a part beside the track, so the track is what is measured")
        void labelIsAPartBesideTheTrack() {
            var children = control(slider(0, "%.0f", null)).children();

            assertEquals(2, children.size());
            assertEquals("slider-value", ((SliderValue) children.get(1)).cssType());
            assertEquals("25", ((SliderValue) children.get(1)).text());
        }

        /// A pattern a double cannot satisfy is a document bug, and it is found
        /// where every other document bug is found — at inflation, with the text
        /// quoted — rather than on whichever frame first has a value to draw
        /// (the rule for a bad `bind` path, applied to a format string).
        @Test
        @DisplayName("a format a double cannot satisfy is refused when the slider is built")
        void badFormatRefused() {
            assertThrows(java.util.IllegalFormatException.class, () -> slider(0, "%d", null));
        }

        @Test
        @DisplayName("marks are the ends and what is between them, so one is refused")
        void oneMarkIsRefused() {
            assertThrows(IllegalArgumentException.class, () -> slider(1, null, null));
            assertThrows(IllegalArgumentException.class, () -> slider(-2, null, null));
        }

        @Test
        @DisplayName("the marks hang under the groove, inside the track")
        void marksAreUnderTheGroove() {
            var track = (SliderTrack) control(slider(5, null, null)).children().getFirst();

            assertEquals(2, track.children().size(), "the groove and the scale");
            var ticks = (SliderTicks) track.children().get(1);
            assertEquals(5, ticks.count());
            assertEquals(5, ticks.children().size());
        }

        @Test
        @DisplayName("a decibel fader puts half gain near the top, where an ear puts it")
        void decibelsArePerceptual() {
            var scale = Scale.decibels();

            // -6 dB is 90% of the way up a 60 dB travel, and half way up a linear
            // one. That difference *is* the feature: placed linearly, everything
            // a mixing desk does happens in the top inch of the fader.
            assertEquals(0.9, scale.toFraction(0.5, 0, 1), 0.005);
            assertEquals(2.0 / 3, scale.toFraction(0.1, 0, 1), 0.005);
            assertEquals(1.0, scale.toFraction(1, 0, 1), 1e-9);
            assertEquals(0.0, scale.toFraction(0, 0, 1), 1e-9);
        }

        @Test
        @DisplayName("the bottom of a fader is silence, and only the bottom")
        void theBottomIsSilence() {
            var scale = Scale.decibels();

            assertEquals(0, scale.toValue(0, 0, 1), 1e-12, "a fader that must go silent, does");
            // One pixel up is -60 dB rather than silence, which is the
            // discontinuity that buys it: 0.001 of full scale, at one end.
            assertEquals(0.001, scale.toValue(1e-6, 0, 1), 1e-4);
        }

        @Test
        @DisplayName("value and position are inverses of each other")
        void roundTrips() {
            for (var scale : List.of(Scale.LINEAR, Scale.decibels(), Scale.decibels(-96))) {
                for (var fraction : List.of(0.1, 0.25, 0.5, 0.75, 1.0)) {
                    assertEquals(
                            fraction,
                            scale.toFraction(scale.toValue(fraction, 0, 1), 0, 1),
                            1e-9,
                            scale + " at " + fraction);
                }
            }
        }

        /// A press maps through the scale, so the value a decibel fader reports is
        /// the gain the position means — not the fraction, which is what a
        /// control that forgot its scale on one of the two paths would report.
        @Test
        @DisplayName("the pointer maps through the scale, in both directions")
        void pointerMapsThroughTheScale() {
            var fader = new Slider(
                    0,
                    1,
                    0,
                    0,
                    0,
                    null,
                    Scale.decibels(),
                    null,
                    asked::add,
                    false,
                    new Attributes(null, Set.of(), null));

            control(fader).onPointer(pressAt(0.9f, 100));

            assertEquals(1, asked.size());
            assertEquals(0.5, asked.getFirst(), 0.02, "90% up a 60 dB travel is half gain");
        }

        /// A continuous slider has no grid, so an arrow moves a hundredth of the
        /// **travel**. On a linear scale that is the range's hundredth and
        /// nothing changes; on a fader, a hundredth of the *gain* would be a hair
        /// at the top of the travel and a third of it at the bottom.
        @Test
        @DisplayName("an arrow steps a hundredth of the travel, which a scale bends")
        void arrowsStepAlongTheTravel() {
            control(new Slider(0, 100, 40, 0, 0, null, null, null, asked::add, false, null))
                    .onKey(press(Key.RIGHT));
            assertEquals(41.0, asked.getFirst(), 1e-9, "linear: a hundredth of the range");

            asked.clear();
            control(new Slider(0, 1, 0.5, 0, 0, null, Scale.decibels(), null, asked::add, false, null))
                    .onKey(press(Key.RIGHT));

            // 0.5 is 90% of the way up; 91% is 0.6 dB louder, which is 0.536.
            assertEquals(0.536, asked.getFirst(), 0.002);
        }

        @Test
        @DisplayName("a scale a document names is resolved strictly")
        void scaleIsStrict() {
            assertEquals(Scale.LINEAR, Scale.of(null));
            assertEquals(Scale.LINEAR, Scale.of("linear"));
            assertEquals(Scale.decibels(), Scale.of("db"));
            // Two `decibels()` are the same value, which is what the parity test
            // (markup and Java build the same tree) needs and what a lambda could
            // never give.
            assertEquals(Scale.decibels(-60), Scale.decibels(-60));
            assertThrows(IllegalArgumentException.class, () -> Scale.of("dB"));
            assertThrows(IllegalArgumentException.class, () -> Scale.of("log"));
        }

        @Test
        @DisplayName("a decibel scale over a range it cannot express is refused")
        void decibelsNeedAGainRange() {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new Slider(-1, 1, 0, 0, 0, null, Scale.decibels(), null, null, false, null));
            assertThrows(IllegalArgumentException.class, () -> Scale.decibels(0));
        }

        @Test
        @DisplayName("the Java-built and KDL-built forms agree on all three")
        void parity() {
            var fromJava = new Slider(
                    0,
                    1,
                    0,
                    0,
                    5,
                    "%.2f",
                    Scale.decibels(),
                    null,
                    null,
                    false,
                    new Attributes("gain", Set.of("vertical"), "gain"));

            var fromKdl = Widgets.inflater().inflateAll(KdlParser.parse("""
                    slider id="gain" class="vertical" min=0 max=1 ticks=5 format="%.2f" scale="db"
                    """)).getFirst();

            assertEquals(fromJava, fromKdl);
        }

        /// A press `fraction` of the way along the thumb's **travel**, which is
        /// what "90% up the fader" has always meant here and what the pixel now
        /// has to be computed from.
        ///
        /// It used to be `fraction * width`, and that was the same number only
        /// because the mapping was also wrong: the travel starts half a thumb in
        /// and ends half a thumb short, so 90% of a 100px track is 83.6px and not
        /// 90. The assertion below is unchanged, which is the point
        /// — the scale's curve is what this test is about, and it is untouched.
        private PointerEvent pressAt(float fraction, float width) {
            var thumb = (float) SliderControl.THUMB;
            var x = thumb / 2 + fraction * (width - thumb);
            var event = new PointerEvent(PointerEvent.Kind.PRESSED, x, 16, PointerEvent.Button.PRIMARY, 1, 0, 16, null);
            event.localTo(new PointerEvent.Local(x, 16, width, 32));
            return event;
        }
    }

    @Nested
    @DisplayName("the commit (a gesture ends)")
    class Commit {

        private final List<Double> committed = new ArrayList<>();

        private Slider committing(double step) {
            return slider(0, 100, 0, step).onCommit(committed::add);
        }

        @Test
        @DisplayName("a drag asks on every step and commits once, on release, with the last value")
        void dragCommitsOnRelease() {
            var control = control(committing(0));
            control.onPointer(at(PointerEvent.Kind.PRESSED, 20, 200));
            control.onPointer(at(PointerEvent.Kind.MOVED, 100, 200));
            control.onPointer(at(PointerEvent.Kind.MOVED, 150, 200));
            assertEquals(3, asked.size());
            assertTrue(committed.isEmpty(), "nothing is committed while the finger is down");

            control.onPointer(at(PointerEvent.Kind.RELEASED, 150, 200));
            assertEquals(1, committed.size());
            assertEquals(asked.getLast(), committed.getFirst(), 1e-9);
        }

        @Test
        @DisplayName("a click is a press and a release: one ask, one commit, the same value")
        void clickCommits() {
            var control = control(committing(10));
            control.onPointer(at(PointerEvent.Kind.PRESSED, 100, 200));
            control.onPointer(at(PointerEvent.Kind.RELEASED, 100, 200));
            assertEquals(List.of(asked.getFirst()), committed);
            assertEquals(50.0, committed.getFirst(), 1e-9, "snapped like the ask");
        }

        @Test
        @DisplayName("a key step commits as it changes")
        void keyCommits() {
            control(committing(10)).onKey(press(Key.RIGHT));
            assertEquals(List.of(10.0), committed);
            assertEquals(asked, committed);
        }

        @Test
        @DisplayName("a release off the end commits the clamped end")
        void releaseOffTheEndClamps() {
            var control = control(committing(0));
            control.onPointer(at(PointerEvent.Kind.PRESSED, 100, 200));
            control.onPointer(at(PointerEvent.Kind.RELEASED, 500, 200));
            assertEquals(List.of(100.0), committed);
        }

        @Test
        @DisplayName("a disabled slider, or one with no handler, commits nothing")
        void disabledCommitsNothing() {
            var disabled =
                    new Slider(0, 100, 0, 0, 0, null, null, null, asked::add, true, Attributes.NONE, committed::add);
            control(disabled).onPointer(at(PointerEvent.Kind.RELEASED, 100, 200));
            control(slider(0, 100, 0, 0)).onPointer(at(PointerEvent.Kind.RELEASED, 100, 200));
            assertTrue(committed.isEmpty());
        }

        @Test
        @DisplayName("the withers keep the commit handler")
        void withersKeepIt() {
            var slider = committing(0).ticks(3).format("%.0f").withAttributes(Attributes.NONE.id("s"));
            control(slider).onKey(press(Key.END));
            assertEquals(List.of(100.0), committed);
        }

        private PointerEvent at(PointerEvent.Kind kind, float x, float width) {
            var event = new PointerEvent(kind, x, 16, PointerEvent.Button.PRIMARY, 1, 0, 16, null);
            event.localTo(new PointerEvent.Local(x, 16, width, 32));
            return event;
        }
    }

    @Nested
    @DisplayName("markup")
    class Markup {

        @Test
        @DisplayName("a KDL change= receives the snapped value as a string")
        void kdlChangeReceivesAString() {
            var got = new ArrayList<String>();
            var actions = ActionRegistry.strict().bind("setGain", (String value) -> got.add(value));

            var slider = (Slider) Widgets.inflater(actions, Icons.none(), BindingRegistry.none())
                    .inflateAll(KdlParser.parse("""
                            slider min=0 max=100 value=50 step=10 change="setGain"
                            """))
                    .getFirst();
            control(slider).onKey(press(Key.RIGHT));

            assertEquals(List.of("60.0"), got);
        }

        @Test
        @DisplayName("a KDL commit= receives the settled value as a string")
        void kdlCommit() {
            var got = new ArrayList<String>();
            var actions = ActionRegistry.strict()
                    .bind("preview", (String value) -> {})
                    .bind("settle", (String value) -> got.add(value));

            var slider = (Slider) Widgets.inflater(actions, Icons.none(), BindingRegistry.none())
                    .inflateAll(KdlParser.parse("""
                            slider min=0 max=100 value=50 step=10 change="preview" commit="settle"
                            """))
                    .getFirst();
            control(slider).onKey(press(Key.LEFT));

            assertEquals(List.of("40.0"), got);
        }

        @Test
        @DisplayName("bind= resolves against the registry")
        void kdlBind() {
            var gain = Property.of(30.0);
            var bindings = BindingRegistry.strict().bind("audio.gain", gain);

            var slider = (Slider) Widgets.inflater(ActionRegistry.lenient(), Icons.none(), bindings)
                    .inflateAll(KdlParser.parse("""
                            slider min=0 max=100 bind="audio.gain"
                            """))
                    .getFirst();

            assertEquals(30.0, slider.resolved(), 1e-9);
        }
    }

    private static KeyEvent press(Key key) {
        return new KeyEvent(KeyEvent.Kind.PRESSED, key, Modifiers.NONE, false, null);
    }
}
