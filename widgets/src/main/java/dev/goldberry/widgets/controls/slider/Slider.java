package dev.goldberry.widgets.controls.slider;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.bind.Observable;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.attr.Bindable;
import dev.goldberry.widgets.controls.Scale;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// A thumb on a track whose position is a number between `min` and `max`.
///
/// ```kdl
/// slider min=0 max=100 step=5 ticks=5 format="%.0f%%" bind="audio.gain" change="audio.set-gain"
/// slider class="vertical" scale="db" max=1 format="%.2f" bind="audio.gain" change="audio.set-gain"
/// slider min=0 max=100 value=70 disabled=#true
/// ```
///
/// In Java, `Slider.of(min, max, step, observable, handler)` for a slider that
/// follows a property, then [#ticks], [#format], [#scale], [#onCommit] and
/// [#spans] as needed; `new Slider(value, handler)` is a `0..1` slider with
/// nothing bound. `min=` and `max=` are the range, `value=` is what shows when
/// nothing is bound, `step=` is the grid counted from `min` (0 for continuous),
/// `ticks=` a count of marks along the travel, `format=` a `String.format`
/// pattern for a value label, `scale=` is `linear` or `db`, `bind=` names a
/// `Number` to follow, `change=` the action told the value asked for on every
/// step of a drag, and `commit=` the action told the value when the gesture
/// ends. `class="vertical"` makes it a fader.
///
/// ## A number, not a state
///
/// A checkbox has two positions and a switch has two; a stylesheet can name
/// both, and `toggle-track:checked toggle-thumb { transform: translate(16px) }`
/// is how the switch's thumb moves. No stylesheet can name a number that came
/// out of a model, so the thumb has to be placed by the widget — and it is
/// placed by **flex ratio** rather than by a transform, because a percentage in
/// a transform is a proportion of the moving box and cannot express it.
///
/// ## This record styles nothing
///
/// `slider` as a CSS type is [SliderControl], the node this builds. The split is
/// `scroll`'s and `tabs`' exactly — a stateful widget that was also styled would
/// put two `slider` nodes in the cascade, one inside the other, and every rule
/// would apply twice.
///
/// It is stateful for **one number**: the thumb's width, which the stylesheet
/// owns and the pointer mapping needs — see [SliderState]. Everything here is
/// still a pure function of the record's components; what the state holds is a
/// measurement, not a value.
///
/// ## Direct manipulation
///
/// The drag is one to one with the pointer, and never animated. A press anywhere
/// on the control jumps the value to where it landed and starts a drag; every
/// move until the release follows the pointer exactly. Nothing eases, because a
/// thumb that eased toward the finger would lag it, and lag is the one thing a
/// control being dragged must not have.
///
/// The pointer's position along the track is [SliderControl]'s, mapped over the
/// thumb's **travel** rather than over the track's full width: the thumb's centre
/// cannot reach within half a thumb of either end, so a finger at the very edge
/// of the track is asking for a value the thumb is 8px away from. The press
/// already takes the pointer until the release, so a drag that wanders off the
/// track keeps working.
///
/// ## The keyboard
///
/// Arrows step, `PageUp`/`PageDown` take [#largeStep()], `Home` and `End` go to
/// the ends. Both arrow **pairs** step, for the reason `radio-group` roves on
/// both: a slider's direction is its stylesheet's, and a vertical one is the same
/// widget with a class.
///
/// The arrow keys are **consumed**, which is load-bearing rather than tidy: a
/// slider inside a focus scope would otherwise have its arrows taken as
/// traversal. Scope traversal runs *after* the focused chain declines the key
/// precisely so this works.
///
/// ## The value is the application's
///
/// Data flows down and events flow up: dragging a bound slider whose handler
/// does nothing moves neither the property nor the thumb. What travels up is
/// the value asked for, already **snapped to [#step()] and clamped** to the
/// range — a widget that reported a raw fraction would make every application
/// repeat the same arithmetic, and get it slightly differently wrong each time.
///
/// ## Tick marks, the value label and the scale
///
/// - [#ticks()] is a **count**, and the marks are evenly spaced along the
///   *travel* rather than along the value — which is the same thing on a linear
///   slider and the only useful thing on a scaled one.
/// - [#format()] is a format **string** rather than a function, because the
///   Java-built and KDL-built forms of a control have to be `equals` and two
///   lambdas never are. It is validated when the slider is built, so a `%d`
///   against a double fails at inflation rather than on the frame that first
///   draws it.
/// - [#scale()] is the curve between the value and the position — see `Scale`.
///
/// The label sits **at the end of the control, beside the track**, so the value
/// is no longer a position along the slider: it is a position along the
/// [SliderTrack][dev.goldberry.widgets.controls.slider.track.SliderTrack], which is what [SliderControl#localPart()]
/// tells the router.
///
/// ## When a gesture ends
///
/// [#onChange()] fires on every step of a drag, which is what a thumb that
/// follows the finger needs. Something expensive to redo per step wants to know
/// when the user has **let go**: a media seek bar scrubs to keyframes while it is
/// dragged and asks for one exact seek on release. [#onCommit(DoubleConsumer)]
/// is that, with the same snapped, clamped value: once when a press or drag is
/// released, and after every key step, since a key press is a whole gesture.
///
/// ```kdl
/// slider max=100 change="volume.preview" commit="volume.set"
/// ```
///
/// Read more: [Values and progress](https://goldberry.dev/docs/components/values.html#slider).
///
/// @param min      the value at the start of the track
/// @param max      the value at the end; must be greater than `min`
/// @param value    where the thumb is, when nothing is bound
/// @param step     what the value snaps to, and what an arrow key moves by. `0`
///                 means continuous
/// @param ticks    how many marks to draw along the travel, both ends included.
///                 `0` is none, and one mark is refused as meaningless
/// @param format   a [java.util.Formatter] pattern for the value label, or null
///                 for no label
/// @param scale    the curve between the value and the position; `Scale#LINEAR`
///                 unless a fader says otherwise
/// @param source   `bind=`, read-only — see [#resolved()]
/// @param onChange what the user asked for, already snapped and clamped
/// @param onCommit what the user settled on when a gesture ended, or null
/// @param spans    stretches of the range to mark in the groove, under the fill
///                 and the thumb: what a media player has buffered, say. In the
///                 slider's own units; empty for none
/// @param marks    points of the range to notch in the groove, over the fill and
///                 under the thumb: where a media player's chapters start, say.
///                 In the slider's own units; empty for none
@Markup("slider")
public record Slider(
        double min,
        double max,
        double value,
        double step,
        int ticks,
        @Nullable String format,
        Scale scale,
        @Nullable Observable<?> source,
        @Nullable DoubleConsumer onChange,
        boolean disabled,
        Attributes attributes,
        @Nullable DoubleConsumer onCommit,
        List<Span> spans,
        List<Double> marks)
        implements Widget.Stateful, Attributed<Slider>, Bindable<Slider> {

    /// A stretch of a slider's range, `from` up to `to`, in the slider's units.
    ///
    /// @param from where it starts
    /// @param to   where it ends, not before `from`
    public record Span(double from, double to) {
        public Span {
            if (!Double.isFinite(from) || !Double.isFinite(to) || to < from) {
                throw new IllegalArgumentException("not a span: [" + from + ", " + to + "]");
            }
        }
    }

    /// The canonical constructor, written out so that the parameters taking null for a default can say so.
    public Slider(
            double min,
            double max,
            double value,
            double step,
            int ticks,
            @Nullable String format,
            @Nullable Scale scale,
            @Nullable Observable<?> source,
            @Nullable DoubleConsumer onChange,
            boolean disabled,
            @Nullable Attributes attributes,
            @Nullable DoubleConsumer onCommit,
            @Nullable List<Span> spans,
            @Nullable List<Double> marks) {
        if (!Double.isFinite(min) || !Double.isFinite(max) || max <= min) {
            throw new IllegalArgumentException("a slider needs max > min, not min=" + min + " max=" + max);
        }
        if (!Double.isFinite(step) || step < 0) {
            throw new IllegalArgumentException("step must be zero or positive, not " + step);
        }
        if (ticks == 1 || ticks < 0) {
            throw new IllegalArgumentException(
                    "tick marks are the ends and what is between them, so there are none or at" + " least two — not "
                            + ticks);
        }
        scale = scale == null ? Scale.LINEAR : scale;
        scale.validate(min, max);
        // Formatted once here so a bad pattern is an inflation error naming the
        // document, rather than an IllegalFormatConversionException thrown out
        // of a paint on whichever frame first has a value to draw. It costs one
        // more `format` per build of a labelled slider, which is nothing beside
        // the one the label already does.
        if (format != null) {
            var _ = label(format, min);
        }
        attributes = attributes == null ? Attributes.NONE : attributes;
        spans = spans == null ? List.of() : List.copyOf(spans);
        marks = marks == null ? List.of() : List.copyOf(marks);
        for (var mark : marks) {
            if (!Double.isFinite(mark)) {
                throw new IllegalArgumentException("not a mark: " + mark);
            }
        }
        this.min = min;
        this.max = max;
        this.value = value;
        this.step = step;
        this.ticks = ticks;
        this.format = format;
        this.scale = scale;
        this.source = source;
        this.onChange = onChange;
        this.disabled = disabled;
        this.attributes = attributes;
        this.onCommit = onCommit;
        this.spans = spans;
        this.marks = marks;
    }

    /// Every component but [#marks()]: the canonical form before marks existed,
    /// which every slider that notches nothing still uses.
    public Slider(
            double min,
            double max,
            double value,
            double step,
            int ticks,
            @Nullable String format,
            @Nullable Scale scale,
            @Nullable Observable<?> source,
            @Nullable DoubleConsumer onChange,
            boolean disabled,
            @Nullable Attributes attributes,
            @Nullable DoubleConsumer onCommit,
            @Nullable List<Span> spans) {
        this(
                min,
                max,
                value,
                step,
                ticks,
                format,
                scale,
                source,
                onChange,
                disabled,
                attributes,
                onCommit,
                spans,
                null);
    }

    /// Every component but [#spans()]: the canonical form before spans existed,
    /// which every slider that marks nothing still uses.
    public Slider(
            double min,
            double max,
            double value,
            double step,
            int ticks,
            @Nullable String format,
            Scale scale,
            @Nullable Observable<?> source,
            @Nullable DoubleConsumer onChange,
            boolean disabled,
            Attributes attributes,
            @Nullable DoubleConsumer onCommit) {
        this(min, max, value, step, ticks, format, scale, source, onChange, disabled, attributes, onCommit, List.of());
    }

    /// Every component but [#onCommit()]: the canonical form before the commit
    /// hook existed, which every slider that does not need one still uses.
    public Slider(
            double min,
            double max,
            double value,
            double step,
            int ticks,
            @Nullable String format,
            Scale scale,
            @Nullable Observable<?> source,
            @Nullable DoubleConsumer onChange,
            boolean disabled,
            Attributes attributes) {
        this(min, max, value, step, ticks, format, scale, source, onChange, disabled, attributes, null);
    }

    /// The eight-argument form every unlabelled, unticked, linear slider wants —
    /// which is most of them.
    public Slider(
            double min,
            double max,
            double value,
            double step,
            @Nullable Observable<?> source,
            @Nullable DoubleConsumer onChange,
            boolean disabled,
            Attributes attributes) {
        this(min, max, value, step, 0, null, Scale.LINEAR, source, onChange, disabled, attributes);
    }

    /// A `0..1` slider, which is what most bindings want.
    public Slider(double value, DoubleConsumer onChange) {
        this(0, 1, value, 0, null, onChange, false, Attributes.NONE);
    }

    /// A slider over a range, wired to a handler.
    public Slider(double min, double max, double value, double step, DoubleConsumer onChange) {
        this(min, max, value, step, null, onChange, false, Attributes.NONE);
    }

    /// A slider that follows a property — the Java spelling of `bind=`.
    ///
    /// A **named factory** rather than a fifth constructor, because it would be
    /// the second five-argument one and the two differ only in whether the fourth
    /// parameter is a `double` or an `Observable`. A reader cannot tell those
    /// apart at a call site, and the compiler will happily pick the wrong one for
    /// a `null`; a named method says which one it is.
    ///
    /// `of` and not some other verb because the catalog already uses it for
    /// exactly this: [dev.goldberry.widgets.text.Text#of],
    /// `Badge.of`, `Checkbox.of` and `RadioGroup.of` are all the bound variant.
    public static Slider of(double min, double max, double step, Observable<?> source, DoubleConsumer onChange) {
        return new Slider(min, max, min, step, source, onChange, false, Attributes.NONE);
    }

    /// The value actually showing: the bound property's if there is one, else
    /// [#value()] — clamped to the range either way.
    ///
    /// Any `Number` is taken, because a model holding an `Integer` percentage is
    /// at least as likely as one holding a `Double`. Anything else — including a
    /// null, which is a property that has not loaded — reads as [#value()], the
    /// same rule [dev.goldberry.widgets.controls.checkbox.Checkbox#resolved()]
    /// and [dev.goldberry.widgets.controls.toggle.Toggle#resolved()] follow.
    ///
    /// **Clamped rather than trusted.** A model outside the range is an
    /// application bug, and a thumb rendered off the end of its track is a worse
    /// way to report it than a thumb pinned at the end.
    public double resolved() {
        var raw = source == null ? value : source.get() instanceof Number number ? number.doubleValue() : value;
        return clamp(raw);
    }

    /// Where the thumb sits, `0..1`. What [SliderGroove][dev.goldberry.widgets.controls.slider.track.SliderGroove]
    /// positions by.
    ///
    /// Through the `Scale`, which is the whole of what a dB fader changes: the
    /// value is still a gain and the position is still a fraction of the travel,
    /// and only the curve between them differs.
    public double fraction() {
        return scale.toFraction(resolved(), min, max);
    }

    /// The value label's text, or null when there is no label.
    ///
    /// Formatted with [java.util.Locale#ROOT] rather than the default locale.
    /// That is not tidiness: a golden image rendered on a machine set to `de_DE`
    /// would draw `0,5` where CI drew `0.5`, and the failure would be a pixel
    /// diff on a developer's machine that nobody could reproduce on another.
    /// A locale-aware label is the application's to pass in already formatted.
    public @Nullable String text() {
        return format == null ? null : label(format, resolved());
    }

    private static String label(String format, double value) {
        return String.format(Locale.ROOT, format, value);
    }

    /// What `PageUp` and `PageDown` move by — ten steps, or a tenth of the range
    /// when the slider is continuous.
    ///
    /// Derived rather than invented: "large step" has to be a multiple of the
    /// small one or the two disagree about where the value can land, and a tenth
    /// is what a continuous slider has instead of a step.
    ///
    /// The continuous answer is the range's, and is what a `PageUp` moves by only
    /// on a **linear** slider: with a scale, a page is a tenth of the travel
    /// rather than a tenth of the range, and the two coincide exactly when the
    /// scale is `Scale#LINEAR`.
    public double largeStep() {
        return step > 0 ? step * 10 : (max - min) / 10;
    }

    /// This slider with tick marks — a count along the **travel**, not one per
    /// `step`.
    public Slider ticks(int ticks) {
        return new Slider(
                min,
                max,
                value,
                step,
                ticks,
                format,
                scale,
                source,
                onChange,
                disabled,
                attributes,
                onCommit,
                spans,
                marks);
    }

    /// This slider with a value label, as a `String.format` pattern.
    ///
    /// A pattern and not a function, because the Java-built and KDL-built forms
    /// of a control have to be `equals` and two lambdas never are.
    public Slider format(String format) {
        return new Slider(
                min,
                max,
                value,
                step,
                ticks,
                format,
                scale,
                source,
                onChange,
                disabled,
                attributes,
                onCommit,
                spans,
                marks);
    }

    /// This slider on a [Scale] — `fader`'s decibel mapping.
    public Slider scale(Scale scale) {
        return new Slider(
                min,
                max,
                value,
                step,
                ticks,
                format,
                scale,
                source,
                onChange,
                disabled,
                attributes,
                onCommit,
                spans,
                marks);
    }

    /// This slider, telling `value` what the user settled on each time a drag or a
    /// press is released, and after each key step — see "When a gesture ends".
    ///
    /// @param value the handler, or null for none
    public Slider onCommit(@Nullable DoubleConsumer value) {
        return new Slider(
                min,
                max,
                this.value,
                step,
                ticks,
                format,
                scale,
                source,
                onChange,
                disabled,
                attributes,
                value,
                spans,
                marks);
    }

    /// This slider marking `spans` in its groove, in its own units: a media seek
    /// bar's buffered stretches. Each is clamped to the range when drawn, and one
    /// wholly outside it is not drawn.
    public Slider spans(List<Span> spans) {
        return new Slider(
                min,
                max,
                value,
                step,
                ticks,
                format,
                scale,
                source,
                onChange,
                disabled,
                attributes,
                onCommit,
                spans,
                marks);
    }

    /// This slider notching `marks` in its groove, in its own units: where a
    /// media seek bar's chapters start. Each is drawn where it falls in the
    /// range; one outside it, or at either end, is not drawn.
    public Slider marks(List<Double> marks) {
        return new Slider(
                min,
                max,
                value,
                step,
                ticks,
                format,
                scale,
                source,
                onChange,
                disabled,
                attributes,
                onCommit,
                spans,
                marks);
    }

    /// The marks as fractions of the groove, `0..1`, through the [#scale()]:
    /// those strictly inside the range, in order, each once.
    List<Double> markFractions() {
        return marks.stream()
                .filter(mark -> mark > min && mark < max)
                .map(mark -> scale.toFraction(mark, min, max))
                .distinct()
                .sorted()
                .toList();
    }

    /// The spans as fractions of the groove, `0..1`, through the [#scale()],
    /// clamped to the range; empty ones are left out.
    List<Span> spanFractions() {
        var fractions = new ArrayList<Span>(spans.size());
        for (var span : spans) {
            var from = scale.toFraction(clamp(span.from()), min, max);
            var to = scale.toFraction(clamp(span.to()), min, max);
            if (to > from) {
                fractions.add(new Span(from, to));
            }
        }
        return List.copyOf(fractions);
    }

    @Override
    public Slider bound(Observable<?> source) {
        return new Slider(
                min,
                max,
                value,
                step,
                ticks,
                format,
                scale,
                source,
                onChange,
                disabled,
                attributes,
                onCommit,
                spans,
                marks);
    }

    @Override
    public Slider withAttributes(Attributes attributes) {
        return new Slider(
                min,
                max,
                value,
                step,
                ticks,
                format,
                scale,
                source,
                onChange,
                disabled,
                attributes,
                onCommit,
                spans,
                marks);
    }

    @Override
    public @Nullable Observable<?> binding() {
        return source;
    }

    /// The `id` doubles as the reconciliation key, exactly as it did while this
    /// was the styled node — the element tree pairs a rebuilt description with
    /// the element that already holds [SliderState], so a thumb width measured
    /// last frame survives a rebuild.
    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    /// One [SliderState] per mounted slider, holding the one number a `render`
    /// can see and an `onPointer` cannot.
    @Override
    public State<?> createState() {
        return new SliderState();
    }

    /// Whether this slider runs bottom-to-top — a fader, spelled as the class
    /// `vertical` for the reason `radio-group.inline` is: the widget names the
    /// semantics and the stylesheet names the axis.
    public boolean isVertical() {
        return attributes.classes().contains("vertical");
    }

    /// The **next value the user can reach** in `direction`, which is not always
    /// one step away.
    ///
    /// A model is allowed to hold a value off the grid — nothing snaps it on the
    /// way in, because snapping a value the application set would be the control
    /// overruling the model. So a slider from 0 to 100 stepping by 25 can be
    /// showing 40, and `Right` should offer **50**: the next value that is
    /// actually reachable, not `40 + 25 = 65` rounded to 75. Both readings agree
    /// whenever the value is already on the grid, which is every other time.
    ///
    /// A **continuous** slider has no grid, so it moves by `share` of the travel
    /// rather than of the range — a hundredth for an arrow, a tenth for a page.
    /// On a linear scale those are the same number; on a fader they are not, and
    /// stepping by a hundredth of the *gain* would move the thumb by a hair at
    /// the top of the travel and by a third of it at the bottom. A slider that
    /// does have a grid keeps it, because a grid is what the author asked for and
    /// the values on it are theirs rather than the screen's.
    double stepFrom(double current, int direction, double share) {
        if (step <= 0) {
            return scale.toValue(scale.toFraction(current, min, max) + direction * share, min, max);
        }
        if (share >= 0.1) {
            return current + direction * largeStep();
        }
        // The epsilon keeps a value that is *on* the grid from being read as
        // fractionally off it by floating-point, which would make one arrow press
        // out of every few do nothing.
        var index = (current - min) / step;
        var next = direction > 0 ? Math.floor(index + 1e-9) + 1 : Math.ceil(index - 1e-9) - 1;
        return min + next * step;
    }

    /// Asks the application for a value, snapped and clamped. It does **not** set
    /// one.
    ///
    /// Snapping happens here rather than in the application because it is a fact
    /// about *this control* — `step` is the slider's own attribute — and because
    /// an application repeating the arithmetic would be an application getting it
    /// slightly wrong. A `Property` swallows a value it already holds, so a drag
    /// within one step raises changes that settle rather than looping.
    ///
    /// Package-private rather than private: the handlers that call it are
    /// [SliderControl]'s, because the node that carries `slider` in the cascade
    /// is the node the router delivers to.
    void ask(double raw) {
        if (!disabled && onChange != null) {
            onChange.accept(snap(clamp(raw)));
        }
    }

    /// Tells the application what the user settled on, snapped and clamped, when
    /// a gesture ends. Package-private for [SliderControl]'s release and keys.
    void commit(double raw) {
        if (!disabled && onCommit != null) {
            onCommit.accept(snap(clamp(raw)));
        }
    }

    private double clamp(double raw) {
        return raw < min ? min : raw > max ? max : raw;
    }

    /// Rounds to the nearest step **from `min`**, not from zero.
    ///
    /// A slider from 1 to 10 with a step of 2 offers 1, 3, 5, 7, 9 — the steps a
    /// user can actually reach from where the track starts. Snapping from zero
    /// would offer 2, 4, 6, 8, 10 and make `min` unreachable, which is the more
    /// surprising of the two and the one that hides at the end of the track.
    private double snap(double raw) {
        // The ends are always reachable, even when the range is not a whole
        // number of steps: 0..10 stepping by 3 has a grid of 0, 3, 6, 9, and a
        // user who presses End and lands on 9 has been told the end of the track
        // is not the end. `max` is a value the slider promises; the grid is a
        // convenience over the values between.
        if (step <= 0 || raw == min || raw == max) {
            return raw;
        }
        return clamp(min + Math.round((raw - min) / step) * step);
    }

    /// Builds a `slider` from markup.
    ///
    /// `commit=` names an action, as `change=` does, told the settled value when a
    /// gesture ends.
    ///
    /// `ticks` is a count and `format` is a pattern, so both are values a
    /// document can carry — unlike an action or an icon, neither names anything
    /// the application has to have registered. `scale=` is strict:
    /// `scale="dB"` is refused rather than resolved quietly to linear, which
    /// would be a fader that works and is wrong.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        var min = node.numberProperty("min", 0);
        var max = node.numberProperty("max", 1);
        return new Slider(
                min,
                max,
                node.numberProperty("value", min),
                node.numberProperty("step", 0),
                (int) node.numberProperty("ticks", 0),
                node.stringProperty("format"),
                Scale.of(node.stringProperty("scale")),
                wiring.bound(node),
                wiring.numeric(node, "change"),
                Wiring.disabled(node),
                Attributes.of(node),
                wiring.numeric(node, "commit"));
    }
}
