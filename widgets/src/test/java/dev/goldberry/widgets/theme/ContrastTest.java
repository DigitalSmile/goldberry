package dev.goldberry.widgets.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.css.cascade.StyleResolver;
import dev.goldberry.css.contrast.Contrast;
import dev.goldberry.css.value.CssLength;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.controls.badge.Badge;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.controls.option.Option;
import dev.goldberry.widgets.text.Text;

/// Every text/surface pair the toolkit ships meets WCAG 4.5:1 on both themes, and
/// everything that is not text — a mark, a ring, a control's edge — meets 3:1. The
/// design system promises both, and this is the check behind the promise.
///
/// [Badge] is what made it bite — a filled chip in one of the semantic hues is
/// the hardest contrast case the system has, because `--gb-text` on
/// `--gb-warning` is white on a pale yellow at 1.35:1. So a semantic fill brings
/// its own foreground token, and this is what says that choice was right.
///
/// ## What it measures, and why it resolves rather than reads
///
/// Every pair goes through the **real cascade** — the toolkit's base stylesheet,
/// the theme, the same [StyleResolver] a window uses — and the ratio is computed
/// from the `background` and `color` that come out. Parsing the CSS for
/// `var(--gb-badge-warning-text)` would check that a token has the value someone
/// wrote down; this checks what a user's eye actually receives, which is the only
/// version of the claim worth making. A rule that stops matching, a token that
/// stops resolving, and a theme that redefines an alias all fail here.
///
/// Small text throughout: the 3:1 floor applies only at ≥20px, and nothing in the
/// catalog draws text that large — `caption` is 11px and `body` is 13.
///
/// ## The text exemption list is empty, and is asserted to be
///
/// Its first run found seven shipped `button` pairs below the floor —
/// `button.danger` on both themes and `button.primary` on light, the worst of
/// them at 2.95:1. The fix was to slide each fill's ramp away from its own text
/// until it cleared, not to redesign anything. [#KNOWN_FAILURES] is what held
/// them in the meantime, and it stays because it is the mechanism rather than the
/// debt: it is asserted as an **exact set**, so a pair that newly breaks cannot
/// be parked in it quietly, and a pair that gets fixed fails this test until it
/// is removed. A check narrowed to what already passes is not a check, so the
/// sweep covers everything.
///
/// ## The non-text lists
///
/// The second floor — 3:1 for anything that is **not** text — went unmeasured
/// for a long time. Three sweeps measure it now: a mark against the box it is
/// drawn in, a ring against the surface behind it, and a control against that
/// surface by the better of its fill and its edge. Their first run found
/// nineteen pairs below the floor. Three were the light theme's focus ring, fixed
/// by letting the ring follow the accent as the dark theme's always had; the
/// rest were cleared by sliding ramps and by giving the light slider thumb an
/// edge. [#MARKS_BELOW_FLOOR], [#BOUNDARIES_BELOW_FLOOR] and [#RINGS_BELOW_FLOOR]
/// are empty now and asserted to be, on [#KNOWN_FAILURES]'s exact-set terms.
///
/// A non-text failure is always a **theme colour**, and moving one changes what
/// the toolkit looks like: that is a design decision with a golden-image tail,
/// not something a test may take on its own authority. A new failure is written
/// into its list with the measurement that put it there, and comes out again
/// when the theme is changed on purpose.
///
/// Read more:
/// [The design system: colour](https://goldberry.dev/docs/guide/design-system.html#colour).
class ContrastTest {

    /// The floor for text under 20px, which is all of it — [Contrast]'s, so
    /// the number this asserts and the number an application audits against
    /// cannot drift apart.
    private static final double FLOOR = Contrast.TEXT_FLOOR;

    /// The floor for anything that is **not** text — a glyph, a border, an
    /// indicator. Lower because a shape is not read letter by letter, and it is
    /// still a floor: a warning triangle nobody can see defeats the rule that
    /// forbids colour as the only carrier of meaning, since that rule assumes
    /// the thing carrying it is visible.
    private static final double LINE_FLOOR = Contrast.NON_TEXT_FLOOR;

    /// The pairs that do not meet [#FLOOR], and there are none.
    ///
    /// Deliberately still here rather than deleted with the last entry. An empty
    /// list that is asserted equal to the measured failures is a stronger
    /// statement than no list at all: it says *nothing* is exempt, and it is the
    /// only place a future exemption could be added — where it would have to
    /// carry a reason and a measured ratio, in a diff, rather than being a
    /// `filter` somebody slipped into the sweep.
    private static final List<String> KNOWN_FAILURES = List.of();

    /// One thing a user reads: a widget, the pseudo-classes in force, and the
    /// stylesheet needed to put it in that state.
    private record Pair(String name, Widget widget, String extraCss) {}

    private static List<Pair> pairs() {
        var all = new ArrayList<Pair>();
        // The badge in every variant the design system sanctions. A default
        // badge and five semantic ones, each with its own foreground token --
        // this is what says that choice was right rather than plausible.
        all.add(new Pair("badge", new Badge("99"), ""));
        for (var variant : List.of("accent", "danger", "warning", "success", "info")) {
            all.add(new Pair("badge." + variant, new Badge("99").styled(variant), ""));
        }
        // Every button variant in every state that changes its fill. `:hover`
        // and `:active` are forced with an application rule rather than by
        // driving input, because what is under test is a colour pair and not the
        // route that reaches it.
        // `.ghost` is deliberately absent. Its fill is `transparent` and its
        // hover is a `#ffffff14` wash, and a translucent fill has no contrast
        // ratio at all -- the answer depends on what it is composited over. It
        // would score spuriously well here (alpha is ignored, so `transparent`
        // measures as black), which is worse than not measuring it: covering it
        // would be the check pretending to a guarantee it cannot make.
        for (var variant : List.of("", ".primary", ".danger")) {
            var widget = variant.isEmpty() ? new Button("Save") : new Button("Save").styled(variant.substring(1));
            all.add(new Pair("button" + variant, widget, ""));
            for (var state : List.of("hover", "active")) {
                // The forced rule copies the toolkit's own -- a `button:hover`
                // in the application layer wins over the base layer's, and
                // `background`/`color` are the only two properties that matter.
                all.add(new Pair(
                        "button" + variant + ":" + state,
                        widget,
                        "button" + variant + " { background: var(--gb-button"
                                + (variant.isEmpty() ? "" : "-" + variant.substring(1))
                                + "-bg-" + state + ") }"));
            }
        }
        // A segmented control has **two** fills that carry text, and they are
        // picked by different rules: a resting label sits on the bar's plate, and
        // the selected one sits on the indicator's saturated accent, whose
        // foreground follows the fill rather than the theme.
        //
        // The resting pair forces the bar's colour onto the segment, and that is
        // not a convenience: a segment's own fill is `transparent`, so what a
        // reader actually receives is the label over the *bar*. Measuring the
        // segment as it computes would score `transparent` as black and pass
        // spuriously -- the trap that keeps `button.ghost` out of this sweep.
        all.add(new Pair(
                "segmented option", new Option("grid", "Grid"), "option { background: var(--gb-segmented-bg) }"));
        all.add(new Pair(
                "segmented option:checked",
                new Option("list", "List"),
                selectedSegment("var(--gb-segmented-selected-bg)")));
        // The hover and press pairs are deliberately absent, on `button.ghost`'s
        // terms: a segment's feedback is a translucent wash over whichever
        // background is behind it, and a translucent fill has no contrast ratio
        // at all -- the answer depends on what it is composited over.

        // The plain text pairs: body text on each of the three
        // surfaces a window actually paints, and muted text on two of them.
        //
        // `button.link`'s ink is measured the same way and for a sharper reason.
        // The variant itself cannot be swept -- its fill is `transparent`, which
        // is `button.ghost`'s situation exactly -- but it is the one variant
        // whose **text colour** is not a token something else already carries, so
        // the pair that matters is its ink over each surface a card can be on.
        // The first run of this is what rejected `--gb-accent` for the job:
        // 3.45:1 on the light theme's `--gb-surface-2`.
        for (var surface : List.of("bg", "surface", "surface-2")) {
            all.add(new Pair(
                    "text on --gb-" + surface,
                    new Text("Aa"),
                    "text { background: var(--gb-" + surface + "); color: var(--gb-text) }"));
            all.add(new Pair(
                    "muted text on --gb-" + surface,
                    new Text("Aa"),
                    "text { background: var(--gb-" + surface + "); color: var(--gb-text-muted) }"));
            all.add(new Pair(
                    "button.link ink on --gb-" + surface,
                    new Text("Aa"),
                    "text { background: var(--gb-" + surface + "); color: var(--gb-button-link-text) }"));
        }
        return all;
    }

    /// A selected segment's pair: the label's colour, over the fill the indicator
    /// paints **behind** it.
    ///
    /// The two are on different boxes now — the pill travels and the label does
    /// not — so the pair has to be assembled rather than read off one node. It is
    /// still the pair a reader receives, which is the only version of the
    /// contrast claim worth checking.
    ///
    /// Written as a rule rather than reached through `:checked`, for the reason
    /// the button states are: what is under test is a colour pair, not the route
    /// that reaches it — and the pseudo-class is mirrored onto an element by
    /// `WidgetRenderer`, which this test deliberately does not run.
    private static String selectedSegment(String background) {
        return "option { background: " + background + "; color: var(--gb-segmented-selected-text) }";
    }

    @Test
    @DisplayName("every text-on-fill pair the toolkit ships meets 4.5:1, on both themes")
    void everyPairIsLegible() {
        var failures = new ArrayList<String>();
        var report = new StringBuilder();

        for (var theme : List.of(Theme.NORD_DARK, Theme.NORD_LIGHT)) {
            for (var pair : pairs()) {
                var sheets = new ArrayList<>(Controls.stylesheets(theme));
                if (!pair.extraCss().isEmpty()) {
                    sheets.add(Stylesheet.parse(CascadeLayer.APPLICATION, pair.extraCss()));
                }
                var style = ComputedStyle.of(
                        new StyleResolver(sheets).resolve(new ElementTree(pair.widget()).root()),
                        CssLength.Context.DEFAULT);

                var name = themeName(theme) + " " + pair.name();
                var ratio = contrast(style.background(), style.color());
                report.append(String.format(Locale.ROOT, "%n  %-34s %5.2f:1", name, ratio));
                if (ratio < FLOOR) {
                    failures.add(name);
                }
            }
        }

        // Asserted as a set equality, not as a subset: this is what stops the
        // exemption list from being a place failures go to be forgotten.
        assertEquals(
                KNOWN_FAILURES,
                failures,
                () -> "the pairs below the " + FLOOR + ":1 text floor are not the ones on record."
                        + " A pair that was fixed must come off KNOWN_FAILURES; a pair that"
                        + " newly broke must be fixed by sliding its fill's ramp away from"
                        + " its text until it clears. Measured:" + report);
    }

    /// Every semantic hue, drawn as a **line** on every surface a window paints.
    ///
    /// The sweep above measures words on a fill. This measures the other thing
    /// the semantic hues are used for, and the thing nothing checked until
    /// `message` drew one: a glyph and a border **on** the page.
    ///
    /// It is here because the first measurement disagreed with the theme. Both
    /// files documented `--gb-danger` as "what a label, an icon or a border is
    /// drawn in", and the hue is 2.46:1 on the dark theme's `--gb-surface` and
    /// 1.28:1 for `--nord13` on the light one — five of eight pairs below this
    /// floor, in a sentence that had been true-looking for months. The `-line`
    /// rank is the fix and this is what holds it.
    @Test
    @DisplayName("every semantic hue is visible as a line on every surface, on both themes")
    void everyLineIsVisible() {
        var failures = new ArrayList<String>();
        var report = new StringBuilder();

        for (var theme : List.of(Theme.NORD_DARK, Theme.NORD_LIGHT)) {
            for (var hue : List.of("info", "success", "warning", "danger")) {
                // A banner sits on the page or inside a panel, and `--gb-surface-2`
                // is where a `card` or a `group-box` would put one.
                for (var surface : List.of("bg", "surface", "surface-2")) {
                    var css = "text { background: var(--gb-" + surface + "); color: var(--gb-" + hue + "-line) }";
                    var sheets = new ArrayList<>(Controls.stylesheets(theme));
                    sheets.add(Stylesheet.parse(CascadeLayer.APPLICATION, css));
                    var style = ComputedStyle.of(
                            new StyleResolver(sheets).resolve(new ElementTree(new Text("Aa")).root()),
                            CssLength.Context.DEFAULT);

                    var name = themeName(theme) + " --gb-" + hue + "-line on --gb-" + surface;
                    var ratio = contrast(style.background(), style.color());
                    report.append(String.format(Locale.ROOT, "%n  %-46s %5.2f:1", name, ratio));
                    if (ratio < LINE_FLOOR) {
                        failures.add(name);
                    }
                }
            }
        }

        assertEquals(
                List.of(),
                failures,
                () -> "a semantic hue is invisible as a line on a surface the toolkit"
                        + " paints. The fix is the one the fills had: move the hue's"
                        + " -line rank's lightness in that theme until it clears, and write"
                        + " the measurement beside it. Measured:" + report);
    }

    /// Every semantic hue, drawn as **words** on every surface a window paints.
    ///
    /// The third sweep, and the one the `--gb-*-line` survey turned up. `-line`
    /// is a **3:1** rank by construction, because the floor for a glyph or a
    /// border is 3:1 — and several widgets draw a semantic
    /// hue as *text*: a `field-message`, a `statistic`'s delta, a chart's failure
    /// line. Text is 4.5:1, and measured, both of the ranks that existed were
    /// below it: `--gb-danger` is 2.46:1 on the dark theme's `--gb-surface` and
    /// `--gb-danger-line` is 3.53:1.
    ///
    /// So a hue has a fourth rank and this is what holds it there. The entry that
    /// asked for this called it "a survey somebody has to do rather than a
    /// failure waiting to happen"; between this and [#noBareHueDrawsInk] it is a
    /// failure waiting to happen now.
    @Test
    @DisplayName("every semantic hue is legible as words on every surface, on both themes")
    void everyTextRankIsLegible() {
        var failures = new ArrayList<String>();
        var report = new StringBuilder();

        for (var theme : List.of(Theme.NORD_DARK, Theme.NORD_LIGHT)) {
            for (var hue : List.of("info", "success", "warning", "danger")) {
                for (var surface : List.of("bg", "surface", "surface-2")) {
                    var css = "text { background: var(--gb-" + surface + "); color: var(--gb-" + hue + "-text) }";
                    var sheets = new ArrayList<>(Controls.stylesheets(theme));
                    sheets.add(Stylesheet.parse(CascadeLayer.APPLICATION, css));
                    var style = ComputedStyle.of(
                            new StyleResolver(sheets).resolve(new ElementTree(new Text("Aa")).root()),
                            CssLength.Context.DEFAULT);

                    var name = themeName(theme) + " --gb-" + hue + "-text on --gb-" + surface;
                    var ratio = contrast(style.background(), style.color());
                    report.append(String.format(Locale.ROOT, "%n  %-46s %5.2f:1", name, ratio));
                    if (ratio < FLOOR) {
                        failures.add(name);
                    }
                }
            }
        }

        assertEquals(
                List.of(),
                failures,
                () -> "a semantic hue is unreadable as words on a surface the toolkit paints."
                        + " The fix is the one the -line rank used: move the hue's lightness in"
                        + " that theme until it clears, and write the measurement beside it."
                        + " Measured:" + report);
    }

    /// The HUD's two coloured readings, on the HUD's **own** plate.
    ///
    /// Measured separately from every other pair because the plate is separate
    /// from every other surface: `--gb-hud-bg` is the same in both themes, since
    /// it lies over the application's own colours and the toolkit does not know
    /// what those are. A theme-varying hue is therefore the wrong thing to draw
    /// on it — the light theme's danger is a *dark* red, and a dark red on a
    /// near-black plate is not a warning, it is an absence.
    ///
    /// The plate is written out opaque here. It ships at 90% alpha, and that is
    /// **not** `button.ghost`'s situation: a fully transparent fill has no ratio
    /// at all because the answer depends entirely on what is behind it, where a
    /// 90% plate moves the composite by a fraction of a step. Naming the opaque
    /// colour says which number is being asserted rather than letting the
    /// measurement quietly ignore an alpha channel.
    @Test
    @DisplayName("both of the HUD's coloured readings are legible on its own plate")
    void everyHudReadingIsLegible() {
        var failures = new ArrayList<String>();
        var report = new StringBuilder();

        for (var theme : List.of(Theme.NORD_DARK, Theme.NORD_LIGHT)) {
            for (var reading : List.of("warning", "danger")) {
                var css = "text { background: #1c212a; color: var(--gb-hud-" + reading + ") }";
                var sheets = new ArrayList<>(Controls.stylesheets(theme));
                sheets.add(Stylesheet.parse(CascadeLayer.APPLICATION, css));
                var style = ComputedStyle.of(
                        new StyleResolver(sheets).resolve(new ElementTree(new Text("Aa")).root()),
                        CssLength.Context.DEFAULT);

                var name = themeName(theme) + " --gb-hud-" + reading + " on the plate";
                var ratio = contrast(style.background(), style.color());
                report.append(String.format(Locale.ROOT, "%n  %-46s %5.2f:1", name, ratio));
                if (ratio < FLOOR) {
                    failures.add(name);
                }
            }
        }

        assertEquals(List.of(), failures, () -> "a HUD reading is unreadable on the HUD's plate. Measured:" + report);
    }

    /// **No widget draws ink in a bare semantic hue**, which is what turns the
    /// three sweeps above into a guarantee rather than a sample.
    ///
    /// The sweeps measure *tokens*. This measures the stylesheet: a rule that
    /// draws `color:` or `border-color:` with `var(--gb-danger)` rather than one
    /// of its ranks is a widget that is not covered by any of them, and finding
    /// those was a survey somebody had to do by hand. It found five rules,
    /// three of them below the floor.
    ///
    /// **Only `color` and `border-color`.** A `background` in the bare hue is a
    /// fill, which is the rank the hue itself *is*, and is measured by the
    /// text-on-fill sweep at the top of this class.
    @Test
    @DisplayName("no rule draws a line or a word in a bare semantic hue")
    void noBareHueDrawsInk() throws java.io.IOException {
        var css = java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/resources/dev/goldberry/widgets/controls.css"));
        var offenders = new ArrayList<String>();
        var pattern = java.util.regex.Pattern.compile(
                "(color|border-color)\\s*:\\s*var\\(--gb-(info|success|warning|danger)\\)");
        var lines = css.split("\n", -1);
        for (var i = 0; i < lines.length; i++) {
            var matcher = pattern.matcher(lines[i]);
            if (matcher.find()) {
                offenders.add("controls.css:" + (i + 1) + "  " + lines[i].trim());
            }
        }

        assertEquals(
                List.of(),
                offenders,
                () -> "these rules draw ink in a bare semantic hue, which is a fill rank:"
                        + " a stroke wants --gb-<hue>-line (3:1) and words want --gb-<hue>-text"
                        + " (4.5:1), and neither is what the bare hue measures."
                        + String.join(
                                "", offenders.stream().map(o -> "\n  " + o).toList()));
    }

    /// Nothing is exempt, stated separately from the sweep.
    ///
    /// The sweep would pass with a populated list — that is what the list is for.
    /// This is the assertion that says the list is *empty*, so re-exempting a pair
    /// fails a test whose name says what happened, rather than silently turning a
    /// green run into a differently-green run.
    /// What the non-text sweeps below measure and find wanting, **today**.
    ///
    /// These are three lists rather than one for [#KNOWN_FAILURES]'s reason,
    /// sharpened: each is asserted as an **exact set** against its own sweep, so
    /// a pair that newly breaks cannot be parked in one quietly and a pair that
    /// gets fixed fails the test until it is taken out. Every entry carries the
    /// measurement that put it there.
    ///
    /// ## They are debt, and they are not this change's to pay
    ///
    /// [#KNOWN_FAILURES] is empty and asserted to be, because the seven pairs
    /// the text sweep found were *fixed*. The same move is not always available
    /// here.
    /// Every one of these is a **theme colour**, and sliding a ramp to clear 3:1
    /// changes what the toolkit looks like — the focus ring on the light theme
    /// would have to go markedly darker, and an unchecked checkbox needs a fill
    /// that is not literally `--gb-surface-2`. That is a design decision with a
    /// golden-image tail, and it is not one a test may take on its own authority.
    ///
    /// What this change owes, and delivers, is the **measurement**: the entry
    /// that asked for it said none of them was measured, and that the claim the
    /// accent ramp did not need to move rested on exactly that unenforced
    /// number. It is enforced now, and it said the ramp did need to move.
    ///
    /// **The rings list is empty, and was not.** The focus ring was below 3:1
    /// on every surface of the light theme, which is the one mark in the system
    /// with no second means of being seen — it was fixed by letting the
    /// ring follow the accent, as the dark theme's always had. It is kept as an
    /// empty list for [#KNOWN_FAILURES]'s reason: a ring that newly breaks has
    /// somewhere it would have to be written down.
    private static final List<String> RINGS_BELOW_FLOOR = List.of();

    /// **Empty**, and the last entry to come off it was the one that was not a
    /// ramp slide.
    ///
    /// Three came off when the light accent moved: they were `--gb-accent` on
    /// `--gb-border` at 2.98:1, one pair wearing three names, and 0.02 is what a
    /// ramp slide is for.
    ///
    /// The fourth was arithmetic rather than indecision. The light theme's slider
    /// track sits between a **white thumb** and a **dark accent fill**, and it
    /// has to clear 3:1 against both: a white thumb needs the track's relative
    /// luminance at 0.300 or below, and the accent fill needs it at 0.688 or
    /// above. No solid colour is both, so the track could not be slid anywhere
    /// that fixed it — and neither could the thumb, because every fill dark
    /// enough to clear the groove is within a hair of the accent fill's own
    /// luminance and vanishes into the half of the groove it lies on top of.
    /// It was settled the other way: the thumb has an **edge**, the second
    /// means WCAG allows and the one `checkbox` and `radio` already use, and
    /// [#everyMarkIsVisible] measures the better of the two the way
    /// [#everyControlIsDistinguishable] always has.
    ///
    /// Kept as an empty list for [#RINGS_BELOW_FLOOR]'s reason.
    private static final List<String> MARKS_BELOW_FLOOR = List.of();

    /// A control against the surface behind it, by the better of fill and edge —
    /// **empty**, and it held all twelve.
    ///
    /// Both themes × both controls × all three surfaces, and the shape of it was
    /// one fact: `--gb-checkbox-bg` **is** `--gb-surface-2` in the dark theme, so
    /// on a `group-box` an unchecked box differed from its backdrop by nothing at
    /// all and was held up entirely by a 1.17:1 edge. The edge was `--gb-border`,
    /// on the argument that a divider colour is what an edge is; the measurement
    /// refuted that, and `--gb-checkbox-border` is what the controls draw now.
    ///
    /// Kept as an empty list for [#RINGS_BELOW_FLOOR]'s reason: a boundary that
    /// newly breaks has somewhere it would have to be written down, and putting
    /// it there fails a test whose name says what happened.
    private static final List<String> BOUNDARIES_BELOW_FLOOR = List.of();

    /// The **non-text** half of the contrast rule, and the one the entry that
    /// asked for this called "not checked at all".
    ///
    /// ## What counts as the background of a mark drawn onto its own box
    ///
    /// That was the open question, and the tokens answer it: a mark is coloured
    /// by the `color` of the box it is drawn in and the box supplies its own
    /// `background`, so the pair is **one element's two properties** and not a
    /// composite of anything. A checked checkbox's tick is
    /// `--gb-checkbox-mark-checked` on `--gb-checkbox-bg-checked`, both set by the
    /// same `check-indicator:checked` rule; a slider's thumb sits on its groove;
    /// a knob's arc on its track. Nothing here needs the painted frame.
    ///
    /// Which is also the line this sweep stops at. A mark on a *translucent* fill
    /// has no single ratio, for `button.ghost`'s reason, and none of these is
    /// translucent. [BackdropContrastTest] is the check that does not have that
    /// limit, and it measures what is painted rather than what is resolved.
    ///
    /// ## A mark may carry an edge, and then the edge counts
    ///
    /// [Mark#edge()] is null for all but one of these, and it is not a
    /// convenience. The non-text floor exists so a thing can be **identified**,
    /// and a shape offers two means of it at once — a fill that differs from its
    /// backdrop and a line drawn round it. WCAG asks that *some* means clears the
    /// floor; [#everyControlIsDistinguishable] has taken the better of the two
    /// since it was written, and this sweep took only the fill because until
    /// the slider's thumb got one nothing in [#MARKS] had an edge to take.
    ///
    /// A slider's thumb is what forced it, and it is the one shape in the system
    /// that genuinely needs both: it lies **across two backdrops at once**, the
    /// accent fill on one side of its centre and the bare groove on the other, so
    /// one colour has to answer for two pairs and no colour does. The fill carries
    /// it against the accent and the edge carries it against the groove.
    private record Mark(
            String name,
            String backdrop,
            String fill,
            @Nullable String edge) {

        Mark(String name, String backdrop, String fill) {
            this(name, backdrop, fill, null);
        }
    }

    private static final List<Mark> MARKS = List.of(
            // The controls, each in the state where its mark is showing. The
            // unchecked halves are not marks at all -- `--gb-checkbox-mark` is
            // `transparent`, because an unchecked box draws no tick.
            new Mark("checkbox tick", "checkbox-bg-checked", "checkbox-mark-checked"),
            new Mark("radio dot", "radio-bg-checked", "radio-dot-checked"),
            new Mark("toggle thumb (off)", "toggle-track-bg", "toggle-thumb-bg"),
            new Mark("toggle thumb (on)", "toggle-track-bg-checked", "toggle-thumb-bg-checked"),
            // The ranges. The groove and the track are both `--gb-border`, and the
            // thumb and the fill are what has to be visible against them.
            //
            // **All three of the thumb's states**, which came with the thumb's
            // edge and is how the worst measurement in this file was found: the light
            // theme's `--gb-slider-thumb-bg-active` is literally `--nord4`, which
            // is that theme's groove, so a pressed thumb was 1.00:1 against the
            // track it was being dragged along. A sweep that measured only the
            // resting fill could not see it, and a press is exactly the state a
            // user is in while they are looking at the thing.
            new Mark("slider thumb", "slider-track-bg", "slider-thumb-bg", "slider-thumb-border"),
            new Mark("slider thumb:hover", "slider-track-bg", "slider-thumb-bg-hover", "slider-thumb-border"),
            new Mark("slider thumb:active", "slider-track-bg", "slider-thumb-bg-active", "slider-thumb-border"),
            new Mark("slider fill", "slider-track-bg", "slider-fill-bg"),
            new Mark("progress fill", "progress-track-bg", "progress-fill-bg"),
            // The knob draws two marks on two different boxes: the arc rides the rim
            // over the track, and the pointer is drawn on the dial's body.
            new Mark("knob arc", "knob-track", "knob-arc"),
            new Mark("knob pointer", "knob-bg", "knob-pointer"));

    @Test
    @DisplayName("every mark a control draws is visible on the box it is drawn in, on both themes")
    void everyMarkIsVisible() {
        var failures = new ArrayList<String>();
        var report = new StringBuilder();

        for (var theme : List.of(Theme.NORD_DARK, Theme.NORD_LIGHT)) {
            for (var mark : MARKS) {
                var name = themeName(theme) + " " + mark.name();
                var backdrop = "var(--gb-" + mark.backdrop() + ")";
                var fill = ratio(theme, backdrop, "var(--gb-" + mark.fill() + ")");
                // A transparent edge is not an edge. The dark theme declares the
                // token and sets it to `transparent` -- two tokens because the
                // system needs two and not because that file does -- and alpha is
                // ignored here, so a `transparent` edge would measure as black and
                // hand the thumb a contrast it has not got.
                var edge = edgeRatio(theme, backdrop, mark.edge());
                var ratio = Double.isNaN(edge) ? fill : Math.max(fill, edge);
                report.append(String.format(Locale.ROOT, "%n  %-44s fill %5.2f:1", name, fill));
                if (!Double.isNaN(edge)) {
                    report.append(String.format(Locale.ROOT, "  edge %5.2f:1", edge));
                }
                if (ratio < LINE_FLOOR) {
                    failures.add(name);
                }
            }
        }

        assertEquals(
                MARKS_BELOW_FLOOR,
                failures,
                () -> "a control draws a mark nobody can see on the box it is drawn in."
                        + " The floor for something that is not text is " + LINE_FLOOR
                        + ":1. Slide the mark's ramp in that theme until it clears, or give"
                        + " the mark an edge, and write the measurement beside it."
                        + " Measured:" + report);
    }

    /// The rings: what the toolkit draws **onto a window's surface** with no
    /// plate of its own, so the surface behind is the whole of the backdrop.
    ///
    /// Three measurements each rather than one, because a control may sit on the
    /// page, in a `card` or inside a `group-box` — the shape
    /// [#everyLineIsVisible] already uses. Neither of these has a second means of
    /// being seen, which is what separates them from [#BOUNDARIES] below: a focus
    /// ring that cannot be made out is not a control that is merely hard to find,
    /// it is a keyboard user with no idea where they are.
    private static final List<String[]> RINGS = List.of(
            // The focus ring, drawn *outside* the control at a 2px offset, so what it
            // lands on is the surface behind rather than the control's own fill.
            new String[] {"focus ring", "focus"},
            // The spinner is a stroked ring in the accent, drawn straight onto
            // whatever is behind it.
            new String[] {"spinner ring", "accent"});

    /// The control boundaries, as `(fill, border)` against the surface.
    ///
    /// ## Why this is a *maximum* and the sweeps above are not
    ///
    /// The non-text floor exists so a component can be identified, and a
    /// control offers two means of it at once: a fill that differs from the
    /// surface, and an edge drawn around it. WCAG asks that *some* means clears
    /// the floor, not that every one does — a filled button with no border is not
    /// a failure for having no border. So the measurement is the **better of the
    /// two**, and a control fails only when neither carries it.
    ///
    /// Measuring the two separately was the first version and it is wrong in a
    /// way that matters: it would have reported `--gb-border` failing on every
    /// surface in both themes, which is a *decorative divider* doing exactly what
    /// a 1px separator is supposed to do — subtle. The same token is also a
    /// control's edge, and only in that role is it held to 3:1.
    private static final List<String[]> BOUNDARIES = List.of(
            new String[] {"checkbox (unchecked)", "checkbox-bg", "checkbox-border"},
            new String[] {"radio (unchecked)", "radio-bg", "radio-border"});

    @Test
    @DisplayName("every ring the toolkit draws is visible on every surface, on both themes")
    void everyRingIsVisible() {
        var failures = new ArrayList<String>();
        var report = new StringBuilder();

        for (var theme : List.of(Theme.NORD_DARK, Theme.NORD_LIGHT)) {
            for (var ring : RINGS) {
                for (var surface : List.of("bg", "surface", "surface-2")) {
                    var name = themeName(theme) + " " + ring[0] + " on --gb-" + surface;
                    var ratio = ratio(theme, "var(--gb-" + surface + ")", "var(--gb-" + ring[1] + ")");
                    report.append(String.format(Locale.ROOT, "%n  %-52s %5.2f:1", name, ratio));
                    if (ratio < LINE_FLOOR) {
                        failures.add(name);
                    }
                }
            }
        }

        assertEquals(
                RINGS_BELOW_FLOOR,
                failures,
                () -> "something the toolkit draws as a ring is invisible on a surface it"
                        + " paints. The floor for what is not text is " + LINE_FLOOR
                        + ":1; slide the ring's token in that theme until it clears."
                        + " Measured:" + report);
    }

    @Test
    @DisplayName("every control is distinguishable from every surface, by its fill or its edge")
    void everyControlIsDistinguishable() {
        var failures = new ArrayList<String>();
        var report = new StringBuilder();

        for (var theme : List.of(Theme.NORD_DARK, Theme.NORD_LIGHT)) {
            for (var control : BOUNDARIES) {
                for (var surface : List.of("bg", "surface", "surface-2")) {
                    var backdrop = "var(--gb-" + surface + ")";
                    var fill = ratio(theme, backdrop, "var(--gb-" + control[1] + ")");
                    var edge = ratio(theme, backdrop, "var(--gb-" + control[2] + ")");
                    var name = themeName(theme) + " " + control[0] + " on --gb-" + surface;
                    report.append(String.format(Locale.ROOT, "%n  %-48s fill %5.2f:1  edge %5.2f:1", name, fill, edge));
                    if (Math.max(fill, edge) < LINE_FLOOR) {
                        failures.add(name);
                    }
                }
            }
        }

        assertEquals(
                BOUNDARIES_BELOW_FLOOR,
                failures,
                () -> "a control cannot be told from the surface it sits on by either its"
                        + " fill or its edge, so the " + LINE_FLOOR + ":1 non-text floor is"
                        + " met by neither means. Move one of the two until it clears."
                        + " Measured:" + report);
    }

    /// One measurement: two token expressions through the real cascade.
    ///
    /// A [Text] carrier and a forced rule, which is [#everyLineIsVisible]'s shape
    /// and for its reason — what is under test is a colour pair, not the route
    /// that reaches it, and the pseudo-classes these pairs live behind are
    /// mirrored onto an element by `WidgetRenderer`, which this test deliberately
    /// does not run.
    private static double ratio(Theme theme, String background, String color) {
        return contrast(resolve(theme, background), resolve(theme, color));
    }

    /// One token expression, through the same cascade, as an ARGB.
    ///
    /// Split out of [#ratio] so that a single colour can be **inspected** rather
    /// than only compared — [#edgeRatio] has to know whether an edge is opaque
    /// before it is allowed to measure it, and a ratio hands back a number that
    /// has already forgotten.
    private static int resolve(Theme theme, String expression) {
        var sheets = new ArrayList<>(Controls.stylesheets(theme));
        sheets.add(Stylesheet.parse(CascadeLayer.APPLICATION, "text { color: " + expression + " }"));
        var style = ComputedStyle.of(
                new StyleResolver(sheets).resolve(new ElementTree(new Text("Aa")).root()), CssLength.Context.DEFAULT);
        return style.color();
    }

    /// A mark's edge against its backdrop, or `NaN` for a mark that has no edge
    /// this sweep may credit it with.
    ///
    /// `NaN` and not 0, and not 1: it means **"do not count this"**, which is a
    /// different statement from "this edge is invisible". A `transparent` edge is
    /// not a failing edge, it is an absent one, and the shape is then held up by
    /// its fill alone, exactly as every mark was before the slider's thumb got
    /// an edge.
    private static double edgeRatio(Theme theme, String backdrop, @Nullable String edge) {
        if (edge == null) {
            return Double.NaN;
        }
        var color = resolve(theme, "var(--gb-" + edge + ")");
        return Contrast.isOpaque(color) ? contrast(resolve(theme, backdrop), color) : Double.NaN;
    }

    @Test
    @DisplayName("nothing is exempt from the text floor")
    void nothingIsExempt() {
        assertTrue(
                KNOWN_FAILURES.isEmpty(),
                "a pair was exempted from the text floor. If that is deliberate, this test"
                        + " is where the argument goes -- but every failure so far was fixed"
                        + " by sliding a ramp, not by redesigning, so fix it instead.");
    }

    private static String themeName(Theme theme) {
        return theme == Theme.NORD_DARK ? "nord-dark" : "nord-light";
    }

    /// WCAG 2.1's contrast ratio, from [Contrast] rather than from a copy here.
    ///
    /// It was nine private lines in this file until it became something an
    /// application could call, and this now goes through the same code — which
    /// is the point rather than tidiness: an audit an application runs and a sweep
    /// CI runs that disagreed about the arithmetic would be worse than either
    /// alone.
    ///
    /// Alpha is ignored, and every pair here is opaque — a translucent fill has no
    /// single ratio, because what it composites over decides the answer.
    /// `--gb-selection` is exactly that case and is deliberately not swept.
    private static double contrast(int backgroundArgb, int colorArgb) {
        return Contrast.ratio(backgroundArgb, colorArgb);
    }
}
