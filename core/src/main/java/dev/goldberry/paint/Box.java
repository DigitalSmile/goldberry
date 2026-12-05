package dev.goldberry.paint;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.Decoration;
import dev.goldberry.css.background.Background;
import dev.goldberry.css.value.CssColor;
import dev.goldberry.css.value.Shadow;
import dev.goldberry.css.value.Transform;
import dev.goldberry.icon.Icon;
import dev.goldberry.layout.Align;
import dev.goldberry.layout.FlexDirection;
import dev.goldberry.layout.Insets;
import dev.goldberry.layout.Justify;
import dev.goldberry.layout.Length;
import dev.goldberry.layout.Limits;
import dev.goldberry.layout.Overflow;
import dev.goldberry.layout.Position;
import dev.goldberry.layout.Presence;
import dev.goldberry.layout.Wrap;
import dev.goldberry.render.Cursor;
import dev.goldberry.text.Paragraph;
import dev.goldberry.text.SpanPaint;
import dev.goldberry.text.flow.DecorationPaint;
import dev.goldberry.text.flow.TextFlow;

/// A rectangle with a flexbox style and children — the smallest thing that can
/// be laid out and painted.
///
/// This is not the widget model: a widget describes what an application wants,
/// and its element produces one of these for the render tree. A box is the join
/// between the two engines under it — Yoga decides where the rectangles go,
/// Blend2D draws them — and every field here is read by one of the two.
///
/// Immutable, and built by chaining: every method returns a new box. A tree of
/// these is a value, which is what makes it safe to hold one across frames and
/// what lets the retained render tree compare a new one against the last.
///
/// Read more: [Architecture](https://goldberry.dev/docs/overview/architecture.html#the-three-trees).
public record Box(
        Background fill,
        Decoration decoration,
        double opacity,
        Transform transform,
        Cursor cursor,
        FlexDirection direction,
        Justify justifyContent,
        Align alignItems,
        // The per-child companion of `align-items`. `Align.AUTO` is
        // "whatever my container said", which is the default and the only value
        // that means anything on a child rather than on its parent.
        Align alignSelf,
        // The same value space a third time, and the only one of the three that
        // is about *lines*: a container that wraps has as many lines as its
        // children needed, and this shares the leftover cross-axis room between
        // them.
        Align alignContent,
        // Whether a row that overruns falls onto a second line. A `select
        // multiple`'s row of chips is the case that needs it: without it the
        // chips squeeze rather than wrap.
        Wrap wrap,
        Length width,
        Length height,
        // How small and how large it may be. Beside `width` and `height`
        // because it is the same question, and one component rather than four
        // because the four are only meaningful together.
        Limits limits,
        // Room *outside* the box that its container gives up, where `padding` is
        // room inside it for the box's own content. Yoga has the call for it,
        // `auto` included, so an `auto` edge absorbs the free space on that side.
        Insets margin,
        Insets padding,
        // `row-gap` and `column-gap`: Yoga's two gutters. Equal unless a rule
        // set them apart, and `gap(Length)` writes both.
        Length rowGap,
        Length columnGap,
        double flexGrow,
        double flexShrink,
        // Where the main axis starts from, before grow and shrink argue about
        // the rest. `Length.AUTO` is "ask `width`, then the content", which is
        // CSS's initial value and Yoga's.
        Length flexBasis,
        Position position,
        Insets inset,
        Overflow overflow,
        // `aspect-ratio`, which Yoga reads, and whether the box is drawn, hit
        // by the pointer and selected: `visibility`, `pointer-events` and
        // `user-select`. `display` is the renderer's and is always a box here.
        Presence presence,
        @Nullable Text text,
        @Nullable Glyph icon,
        @Nullable Mark mark,
        // A `canvas`: the one content slot whose drawing is not the toolkit's.
        // Null for every box that is not one, which is all but a handful.
        @Nullable Painter painting,
        List<Box> children,
        @Nullable Object owner) {

    // `owner` is an opaque tag, not a field the layout or the paint reads.
    // Hit testing needs to get from a rectangle on screen back to whatever put
    // it there -- an Element, in the widget stack -- and the box tree is the
    // only thing that knows both. Typed as Object so `layout` keeps knowing
    // nothing about widgets.

    /// Text filling a box, the colour to draw it in, and what it does when it
    /// does not fit.
    ///
    /// One component rather than three on [Box], because they are meaningless
    /// apart: a paragraph with no colour cannot be drawn, a colour with no
    /// paragraph is not text, and a `white-space` with nothing to break is not a
    /// declaration about anything.
    ///
    /// [TextFlow] is read by **both** engines, which no other part of this record
    /// is: Yoga asks the paragraph how wide it wants to be and the answer depends
    /// on `white-space`, while the painter asks where to stop drawing and the
    /// answer depends on `text-overflow`. It rides here rather than as a
    /// component of [Box] because the thing it modifies is the paragraph.
    ///
    /// `spans` are the stretches of a styled paragraph drawn in a colour or with
    /// rules of their own, a `rich-text`'s runs. Empty for every other text, and
    /// then `argb` and `flow` say everything. They ride with the colour rather
    /// than with the paragraph, so a run that changes colour is a repaint and not
    /// a shaping.
    ///
    /// @param paragraph the text, already shaped
    /// @param argb      `0xAARRGGBB`, not premultiplied
    /// @param flow      whether it may break, and what marks it where it does not
    /// @param spans     the stretches drawn otherwise, by offset into the text
    /// @param shadows   the `text-shadow` list, first on top, drawn under the
    ///                  glyphs; empty for nearly all text
    public record Text(
            Paragraph paragraph,
            int argb,
            TextFlow flow,
            List<SpanPaint> spans,
            List<Shadow> shadows,
            @Nullable InlineRanges ranges) {
        public Text {
            Objects.requireNonNull(paragraph, "paragraph");
            Objects.requireNonNull(flow, "flow");
            spans = List.copyOf(Objects.requireNonNull(spans, "spans"));
            shadows = List.copyOf(Objects.requireNonNull(shadows, "shadows"));
        }

        public Text(Paragraph paragraph, int argb, TextFlow flow, List<SpanPaint> spans, List<Shadow> shadows) {
            this(paragraph, argb, flow, spans, shadows, null);
        }

        /// Text with no shadow.
        public Text(Paragraph paragraph, int argb, TextFlow flow, List<SpanPaint> spans) {
            this(paragraph, argb, flow, spans, List.of());
        }

        /// Text in one colour, which is nearly all of it.
        public Text(Paragraph paragraph, int argb, TextFlow flow) {
            this(paragraph, argb, flow, List.of());
        }

        /// Text that wraps and marks nothing — CSS's initial values for both.
        public Text(Paragraph paragraph, int argb) {
            this(paragraph, argb, TextFlow.NORMAL);
        }

        /// This, with a different flow.
        public Text flow(TextFlow value) {
            return new Text(paragraph, argb, value, spans, shadows, ranges);
        }

        /// This at `alpha` of its opacity, its spans included.
        Text fade(double alpha) {
            var faded = new ArrayList<SpanPaint>(spans.size());
            for (var span : spans) {
                faded.add(new SpanPaint(
                        span.start(),
                        span.end(),
                        CssColor.fade(span.argb(), alpha),
                        span.decorations(),
                        span.hasBackground() ? CssColor.fade(span.background(), alpha) : 0,
                        fadedPaint(span.decorationPaint(), alpha)));
            }
            return new Text(
                    paragraph,
                    CssColor.fade(argb, alpha),
                    flow.decorationPaint(fadedPaint(flow.decorationPaint(), alpha)),
                    faded,
                    shadows.stream().map(shadow -> shadow.fade(alpha)).toList(),
                    ranges);
        }
    }

    /// `paint` at `alpha` of its opacity. A line in the text's own colour fades
    /// with the text and needs nothing.
    private static DecorationPaint fadedPaint(DecorationPaint paint, double alpha) {
        var colour = paint.colour();
        return colour.isEmpty() ? paint : paint.colour(CssColor.fade(colour.getAsInt(), alpha));
    }

    /// An icon filling a box, and the colour to stroke it in.
    ///
    /// The same shape as [Text] and for the same reason: an icon with no colour
    /// cannot be drawn. Unlike text it needs no measure function — an icon knows
    /// its own size, which is why it can be a box at all.
    ///
    /// @param icon the icon, already built at the size it will draw at
    /// @param argb `0xAARRGGBB`, not premultiplied
    public record Glyph(Icon icon, int argb) {
        public Glyph {
            Objects.requireNonNull(icon, "icon");
        }
    }

    /// The indicator inside a control: a checkbox's tick, its mixed-state dash,
    /// a radio's dot.
    ///
    /// A closed set of toolkit-drawn shapes rather than an [Icon], for one
    /// practical reason: an `Icon` owns native memory and has to be closed, so a
    /// widget — a value rebuilt every frame — cannot hold one, and the application
    /// registering an icon just to get a tick inside its own checkbox would be an
    /// absurd thing to ask. These are three line segments and a
    /// circle; the painter draws them from the box's own rectangle.
    ///
    /// Stroked in [#argb] at [#thickness] logical pixels, inset into whatever
    /// rectangle the box was given. Sized by the box, not by the mark: a 16px
    /// glyph is the design system's number and belongs in a stylesheet, so
    /// the mark fills what it is handed.
    ///
    /// @param kind      which shape
    /// @param argb      `0xAARRGGBB`, not premultiplied
    /// @param thickness the stroke width in logical pixels
    /// @param start     for [Kind#ARC], where the arc begins, in radians
    ///                  clockwise from three o'clock; ignored by every other kind
    /// @param sweep     for [Kind#ARC], how far it runs, in radians — negative
    ///                  runs anticlockwise, and zero draws nothing
    public record Mark(Kind kind, int argb, double thickness, double start, double sweep) {

        /// The shapes a control's indicator can be.
        public enum Kind {

            /// A tick — `:checked` on a checkbox.
            CHECK,

            /// A horizontal bar — the mixed state of a tri-state checkbox, which
            /// is deliberately *not* a tick: "some of these are on" and "all of
            /// these are on" have to be distinguishable at a glance, and a
            /// greyed tick is not.
            DASH,

            /// Two crossed strokes — the close affordance on a tab, and later on
            /// a toast, a chip and a dialog.
            ///
            /// A mark rather than an icon because it is drawn at 8–10 logical
            /// pixels inside another control, where an icon's own metrics and
            /// lookup buy nothing: what a close × has to do is line up with the
            /// glyph beside it and take the colour of the thing it closes.
            CROSS,

            /// Two crossed strokes at right angles — the add affordance on a tab
            /// strip, and [#CROSS] turned a quarter.
            PLUS,

            /// A single `>` — the affordance on a menu row that leads to a
            /// submenu, and on a `breadcrumbs` separator when that is built.
            ///
            /// A mark rather than Lucide's `chevron-right` for [#CROSS]'s reason,
            /// with one more: an icon owns native memory that must be closed
            /// exactly once, and a menu is built and thrown away every
            /// time it opens.
            CHEVRON_END,

            /// A single `<` — [#CHEVRON_END] mirrored, for a tab strip's
            /// page-back affordance. A kind rather than a mirroring
            /// transform for [#CHEVRON_UP]'s reason.
            CHEVRON_START,

            /// A single `v` — the affordance on a closed `select`, saying that
            /// there is a list under it.
            ///
            /// [#CHEVRON_END] turned a quarter, and a separate kind rather than a
            /// rotation because a mark has no `transform` and a drop-down chevron
            /// is not "a submenu arrow that happens to point down": one says
            /// *beside*, the other says *below*, and a control that drew the
            /// wrong one would be pointing at the wrong place.
            CHEVRON_DOWN,

            /// A single `^` — a `table`'s ascending sort caret.
            ///
            /// [#CHEVRON_DOWN] mirrored, and a third kind for the second one's
            /// reason: a mark has no `transform`, and here the two are not
            /// decoration but the *value* — a caret pointing the wrong way says
            /// the column is sorted the other way, which is a lie a rotation would
            /// make easy to ship.
            CHEVRON_UP,

            /// A filled circle — `:checked` on a radio, which is why this is here
            /// before `radio` is.
            DOT,

            /// An `i` in a circle — what a `message kind="info"` says before its
            /// words do.
            ///
            /// The first of four **enclosed glyphs**, and the four are here for
            /// one reason: the design system forbids colour as the only carrier
            /// of meaning, so a `message`'s `kind` has to set a symbol as well as
            /// a hue — and a banner that is built and thrown
            /// away every frame cannot own an [dev.goldberry.icon.Icon],
            /// which is native memory somebody has to close exactly once
            /// ([#CROSS] gives the same argument for the same reason).
            ///
            /// They are drawn to Lucide's own `info`, `circle-check`,
            /// `circle-alert` and `triangle-alert` — the set the design system
            /// names — so a
            /// banner's glyph and an application's icon beside it are the same
            /// drawing rather than two hands.
            CIRCLE_INFO,

            /// A tick in a circle — `kind="success"`.
            ///
            /// Not a bare [#CHECK]: a tick on its own is a checkbox's, and a
            /// banner is not something you have ticked.
            CIRCLE_CHECK,

            /// A `!` in a circle — `kind="danger"`.
            ///
            /// Not a [#CROSS]: a × inside a banner is the thing that closes it,
            /// and the toolkit draws one of those in the same row.
            CIRCLE_ALERT,

            /// A `!` in a triangle — `kind="warning"`.
            ///
            /// The one enclosed glyph that is not a circle, and the shape is the
            /// point: warning and danger are the two kinds nobody may confuse, and
            /// the design system's floor is about not leaning on the hue to tell
            /// them apart.
            TRIANGLE_ALERT,

            /// A ring, or any part of one — a `spinner`'s three quarters, and a
            /// `knob`'s 270° track and the fraction of it the value fills.
            ///
            /// The only mark whose geometry is not fixed by its kind, because it
            /// is the only one that has to *show a number*: [#start] and [#sweep]
            /// are what a knob's arc indicator is. Every other kind draws the
            /// same shape at every size and ignores them.
            ARC,

            /// A radial line — a `knob`'s pointer, saying which way the control
            /// is turned.
            ///
            /// Uses [#start] as its angle and ignores [#sweep]: it is a line and
            /// not an arc, so it has a direction and no length in radians. The
            /// length it *does* have is radial, and it is a proportion of the box
            /// like every other mark's geometry — see [Mark#POINTER_INNER].
            POINTER
        }

        /// Where a [Kind#POINTER] line begins, as a fraction of the box's radius.
        ///
        /// A proportion rather than a length, for the reason the tick and the dash
        /// are proportions: the same drawing has to be right on the design
        /// system's 32px knob and on its 48px one, and on whatever size an
        /// application's stylesheet asks
        /// for. It stops short of the centre because a line through the middle of
        /// a dial reads as a diameter rather than as a direction.
        public static final double POINTER_INNER = 0.35;

        /// Where it ends. Short of the rim, so the pointer sits *on* the dial
        /// rather than touching the ring outside it — two strokes meeting is a
        /// join, and a join says the two are one thing.
        public static final double POINTER_OUTER = 0.78;

        /// The angle a ring starts at when nothing says otherwise — twelve
        /// o'clock, which is `-π/2` because zero points right.
        public static final double TOP = -Math.PI / 2;

        /// Three quarters of a turn — a `spinner`'s sweep.
        public static final double THREE_QUARTERS = 1.5 * Math.PI;

        public Mark {
            Objects.requireNonNull(kind, "kind");
            if (!Double.isFinite(thickness) || thickness <= 0) {
                throw new IllegalArgumentException("a mark needs a positive stroke width, not " + thickness);
            }
            if (!Double.isFinite(start) || !Double.isFinite(sweep)) {
                throw new IllegalArgumentException("an arc needs finite angles, not " + start + " and " + sweep);
            }
        }

        /// A mark whose shape its kind decides — every kind but [Kind#ARC], and
        /// an arc that wants the spinner's three quarters from the top.
        public Mark(Kind kind, int argb, double thickness) {
            this(kind, argb, thickness, TOP, THREE_QUARTERS);
        }

        /// This mark with its colour's alpha scaled — see [Box#fade(double)].
        Mark fade(double alpha) {
            return alpha >= 1 ? this : new Mark(kind, CssColor.fade(argb, alpha), thickness, start, sweep);
        }
    }

    /// Fully transparent — a box that lays out and paints nothing.
    public static final int TRANSPARENT = 0x00000000;

    /// Written out so that the parameters taking null for a default can say so.
    public Box(
            Background fill,
            Decoration decoration,
            double opacity,
            Transform transform,
            Cursor cursor,
            FlexDirection direction,
            Justify justifyContent,
            Align alignItems,
            Align alignSelf,
            Align alignContent,
            Wrap wrap,
            Length width,
            Length height,
            Limits limits,
            Insets margin,
            Insets padding,
            Length rowGap,
            Length columnGap,
            double flexGrow,
            double flexShrink,
            Length flexBasis,
            Position position,
            Insets inset,
            Overflow overflow,
            Presence presence,
            @Nullable Text text,
            @Nullable Glyph icon,
            @Nullable Mark mark,
            @Nullable Painter painting,
            @Nullable List<Box> children,
            @Nullable Object owner) {
        Objects.requireNonNull(decoration, "decoration");
        Objects.requireNonNull(transform, "transform");
        Objects.requireNonNull(cursor, "cursor");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(justifyContent, "justifyContent");
        Objects.requireNonNull(alignItems, "alignItems");
        Objects.requireNonNull(width, "width");
        Objects.requireNonNull(height, "height");
        Objects.requireNonNull(margin, "margin");
        Objects.requireNonNull(padding, "padding");
        Objects.requireNonNull(rowGap, "rowGap");
        Objects.requireNonNull(columnGap, "columnGap");
        if (!Double.isFinite(flexGrow) || flexGrow < 0) {
            throw new IllegalArgumentException("flex-grow must be a non-negative number");
        }
        if (!Double.isFinite(flexShrink) || flexShrink < 0) {
            throw new IllegalArgumentException("flex-shrink must be a non-negative number");
        }
        Objects.requireNonNull(alignContent, "alignContent");
        Objects.requireNonNull(flexBasis, "flexBasis");
        Objects.requireNonNull(presence, "presence");
        if (!Double.isFinite(opacity) || opacity < 0 || opacity > 1) {
            throw new IllegalArgumentException("opacity must be between 0 and 1, not " + opacity);
        }
        children = List.copyOf(children == null ? List.of() : children);
        // Yoga asks a measured node for its size and never lays its children
        // out, so a box that is both would silently lose them. Refused here
        // rather than at layout time, where the box that caused it is harder to
        // find. Text beside other content is a child box holding the text.
        if (icon != null && (text != null || !children.isEmpty())) {
            throw new IllegalArgumentException(
                    "a box with an icon may not also have text or children: it is sized by the"
                            + " icon. Put them side by side in a row.");
        }
        if (text != null && !children.isEmpty()) {
            throw new IllegalArgumentException("a box with text may not also have " + children.size() + " child(ren):"
                    + " its size comes from the text, so Yoga would never lay the"
                    + " children out. Put the text in a child of its own.");
        }
        // A mark is drawn to fill the box it is on, so anything else on that box
        // would be drawn under it. Refused for the same reason the two above are:
        // the alternative is a control that looks wrong for a reason nothing
        // reports.
        if (mark != null && (text != null || icon != null)) {
            throw new IllegalArgumentException(
                    "a box with a " + mark.kind() + " mark may not also have text or an icon:"
                            + " the mark fills the box. Put them side by side in a row.");
        }
        this.fill = Objects.requireNonNull(fill, "fill");
        this.decoration = decoration;
        this.opacity = opacity;
        this.transform = transform;
        this.cursor = cursor;
        this.direction = direction;
        this.justifyContent = justifyContent;
        this.alignItems = alignItems;
        this.alignSelf = alignSelf;
        this.alignContent = alignContent;
        this.wrap = wrap;
        this.width = width;
        this.height = height;
        this.limits = limits;
        this.margin = margin;
        this.padding = padding;
        this.rowGap = rowGap;
        this.columnGap = columnGap;
        this.flexGrow = flexGrow;
        this.flexShrink = flexShrink;
        this.flexBasis = flexBasis;
        this.position = position;
        this.inset = inset;
        this.overflow = overflow;
        this.presence = presence;
        this.text = text;
        this.icon = icon;
        this.mark = mark;
        this.painting = painting;
        this.children = children;
        this.owner = owner;
    }

    /// The same, filled with one colour — the shape every box had before a
    /// background could carry gradients, kept so a box built by hand still
    /// names its colour as an `int`.
    ///
    /// @param background `0xAARRGGBB`, not premultiplied
    public Box(
            int background,
            Decoration decoration,
            double opacity,
            Transform transform,
            Cursor cursor,
            FlexDirection direction,
            Justify justifyContent,
            Align alignItems,
            Align alignSelf,
            Align alignContent,
            Wrap wrap,
            Length width,
            Length height,
            Limits limits,
            Insets margin,
            Insets padding,
            Length rowGap,
            Length columnGap,
            double flexGrow,
            double flexShrink,
            Length flexBasis,
            Position position,
            Insets inset,
            Overflow overflow,
            Presence presence,
            @Nullable Text text,
            @Nullable Glyph icon,
            @Nullable Mark mark,
            @Nullable Painter painting,
            @Nullable List<Box> children,
            @Nullable Object owner) {
        this(
                Background.of(background),
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// An empty box that takes its size from its style and fills nothing.
    public static Box of() {
        return new Box(
                Background.none(),
                Decoration.NONE,
                1.0,
                Transform.NONE,
                Cursor.DEFAULT,
                FlexDirection.ROW,
                Justify.FLEX_START,
                Align.STRETCH,
                // "Defer to my container", which is Yoga's default and CSS's.
                Align.AUTO,
                // Wrapped lines stretch, which is Yoga's default under
                // `useWebDefaults` and CSS's `normal`.
                Align.STRETCH,
                Wrap.NO_WRAP,
                Length.UNDEFINED,
                Length.UNDEFINED,
                // No limit on any axis, which is Yoga's own default and CSS's.
                Limits.NONE,
                // Margin, then padding. Zero on every edge for both, which is
                // CSS's initial value for each.
                Insets.ZERO,
                Insets.ZERO,
                // No gap in either direction.
                Length.points(0),
                Length.points(0),
                0,
                // CSS's default, and Yoga's under `useWebDefaults` — so a box
                // built here behaves exactly as one did before this field
                // existed.
                1,
                // `auto`: the main size is the width, or the content when there
                // is no width.
                Length.AUTO,
                // In flow, and no inset — Yoga's defaults and CSS's, so a box
                // built here behaves exactly as one did before these existed.
                // `Insets.ZERO` would be wrong: an inset of zero pins a node to
                // its container's edge, which is not "no inset at all".
                Position.RELATIVE,
                Insets.all(Length.UNDEFINED),
                // Content spills rather than being cut off, which is CSS's
                // initial value and Yoga's. A box that never mentions `overflow`
                // must not clip, or a control whose focus ring is drawn outside
                // its border box would lose it.
                Overflow.VISIBLE,
                Presence.NORMAL,
                null,
                null,
                null,
                null,
                List.of(),
                null);
    }

    /// This box painted **after** its siblings, without moving in the layout:
    /// `z-index: 1` when it said less, and its own `z-index` when it is not
    /// raised.
    ///
    /// For a widget that pins itself, as a stuck `affix` does: a positioned
    /// element paints above its non-positioned siblings, which is why a
    /// `position: sticky` header in a browser is not scrolled over by the rows
    /// below it. A stylesheet's `z-index` above 1 is kept, so a rule can still
    /// put something over a pinned header.
    ///
    /// **Layout is untouched.** Yoga sees the children in the order they were
    /// given; only the painter and the hit test reorder, and they reorder
    /// together — a box drawn on top must also be clicked first.
    public Box elevated(boolean value) {
        return value && presence.zIndex() < 1 ? presence(presence.zIndex(1)) : this;
    }

    /// Whether this box is drawn after siblings that said nothing: its
    /// `z-index` is above `auto`.
    public boolean elevated() {
        return presence.zIndex() > 0;
    }

    /// A box whose size comes from the text in it.
    ///
    /// The box becomes a **measured leaf**: Yoga proposes a width, the paragraph
    /// wraps at it, and the height that comes back is what the flexbox algorithm
    /// sizes the box around. That is the whole reason text can take part in
    /// layout rather than being drawn over the top of it.
    ///
    /// @param argb `0xAARRGGBB`, not premultiplied
    public static Box text(Paragraph paragraph, int argb) {
        return of().text(new Text(paragraph, argb));
    }

    /// The same, told what the box's `white-space` and `text-overflow` resolved
    /// to.
    ///
    /// For a widget whose text is a **child box** rather than its own — `option`,
    /// a menu `item`'s label, `select-value` — where [#style(ComputedStyle)] is
    /// applied to the parent and never reaches the leaf. Those callers pass
    /// [ComputedStyle#textFlow()] explicitly, which is the anonymous box's way of
    /// inheriting.
    public static Box text(Paragraph paragraph, int argb, TextFlow flow) {
        return of().text(new Text(paragraph, argb, flow));
    }

    /// Returns this box with the given paragraph, text flow and foreground colour.
    public Box text(Text value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                value,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// A box that is one icon, sized by it.
    ///
    /// An icon is built at a size and that size *is* its intrinsic one, so the
    /// box is simply sized to the glyph: it needs no measure function and no
    /// callback into C.
    ///
    /// @param argb `0xAARRGGBB`, not premultiplied
    public static Box icon(Icon icon, int argb) {
        var size = Length.points((float) icon.size());
        return of().icon(new Glyph(icon, argb)).size(size, size);
    }

    /// Returns this box with the given glyph paint. Set the desired size separately.
    public Box icon(Glyph value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                value,
                mark,
                painting,
                children,
                owner);
    }

    /// A box that draws whatever `value` draws — a `canvas`.
    ///
    /// The painter is handed the frame translated to this box's content corner
    /// and clipped to it, inside a `save`/`restore` pair, so it may leave the
    /// context however it likes. Null takes the painter off.
    public Box painting(@Nullable Painter value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                value,
                children,
                owner);
    }

    /// A box that is one indicator — a checkbox's tick, a radio's dot.
    ///
    /// Unlike [#icon(Icon, int)] this does **not** size the box: a [Mark] is
    /// drawn to fill whatever rectangle it is given, and the design system puts
    /// that number — a 16px glyph — in a stylesheet where an application can
    /// override it.
    public Box mark(Mark value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                value,
                painting,
                children,
                owner);
    }

    /// A box filled with `argb` — `0xAARRGGBB`, not premultiplied, exactly as
    /// [dev.goldberry.paint.Frame] takes it.
    public static Box filled(int argb) {
        return of().background(argb);
    }

    /// The shape the pointer takes over this box.
    ///
    /// A property of the painted rectangle rather than of the widget, for the
    /// same reason hit testing is: what the cursor should be is a question about
    /// what is on screen, and the box tree is what is on screen.
    public Box cursor(Cursor value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                Objects.requireNonNull(value, "cursor"),
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// The background's colour, under any gradient layers on it.
    ///
    /// `0xAARRGGBB`, not premultiplied. What nearly every caller means by "the
    /// background"; [#fill()] is the whole of it.
    public int background() {
        return fill.colour();
    }

    /// This box with its background colour replaced and any gradient layers
    /// kept.
    ///
    /// @param argb `0xAARRGGBB`, not premultiplied
    public Box background(int argb) {
        return fill(fill.colour(argb));
    }

    /// This box filled with `value` — a colour and the gradients over it.
    public Box fill(Background value) {
        return new Box(
                Objects.requireNonNull(value, "fill"),
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// How opaque this box **and everything under it** is drawn.
    ///
    /// Inherited down the box tree by the painter rather than by the cascade,
    /// which is what `opacity` means in CSS: it is not an inherited property, but
    /// its effect is, because it applies to the rendered subtree.
    public Box opacity(double value) {
        return new Box(
                fill,
                decoration,
                value,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// How this box **and everything under it** is moved from where Yoga put it.
    ///
    /// Like `opacity`, and for the same reason: CSS's `transform` is not an
    /// inherited property, but its *effect* is — a transformed box takes its whole
    /// subtree with it. The painter accumulates the matrices down the tree exactly
    /// as it accumulates alpha.
    ///
    /// **It changes nothing about layout.** Yoga lays the tree out first and the
    /// transform is applied to the result, which is CSS's rule and the reason
    /// `transform` is cheap enough to animate at all: a control that scales on
    /// hover moves no sibling. It is also why `transition: width` is refused
    /// and `transition: transform` is not.
    public Box transform(Transform value) {
        return new Box(
                fill,
                decoration,
                opacity,
                Objects.requireNonNull(value, "transform"),
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// The radius, border and focus ring drawn around this box.
    public Box decoration(Decoration value) {
        return new Box(
                fill,
                Objects.requireNonNull(value, "decoration"),
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// Returns this box with the given flex main-axis direction.
    public Box direction(FlexDirection value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                value,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// Returns this box with the given distribution of children along the flex main axis.
    public Box justifyContent(Justify value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                value,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// Returns this box with the given default cross-axis alignment for its children.
    public Box alignItems(Align value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                value,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// Where this box sits in its parent's cross axis, overriding whatever the
    /// parent's `align-items` said — CSS's `align-self`.
    ///
    /// [Align#AUTO] is the default and means "defer to my container", which is
    /// the only value that reads differently here than it would on a parent.
    public Box alignSelf(Align value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                value,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// Whether a row that overruns falls onto a second line — CSS's `flex-wrap`.
    ///
    /// A row of chips is the case that wanted it: without it the chips shrink,
    /// because Yoga's default is one line however much it overflows and a shrink
    /// is what a flex item does when there is nowhere else to go.
    public Box wrap(Wrap value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                Objects.requireNonNull(value, "wrap"),
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// Returns this box with preferred width `w` and height `h`.
    public Box size(Length w, Length h) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                w,
                h,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// The same padding on every edge — the common case, and what most of the
    /// toolkit's own boxes want.
    public Box padding(Length value) {
        return padding(Insets.all(value));
    }

    /// This box with limits on how small and how large it may be.
    ///
    /// **For the caller that has a number a stylesheet cannot have**, which is
    /// the same door `Scroll.height` opens: an overlay capped at a fraction of a
    /// window it cannot measure. Everything else writes `min-width` and
    /// `max-width` in CSS and arrives here through [#style(ComputedStyle)].
    public Box limits(Limits value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                value,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// Returns this box with the given padding between its border and content.
    public Box padding(Insets value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                value,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// Room outside this box, on each edge.
    ///
    /// [Length#AUTO] on an edge **absorbs the free space** on that side, which is
    /// what `margin: 0 auto` does in CSS and what centres a box on the main axis
    /// — the axis `align-self` cannot reach. Yoga has the call for it; `padding`
    /// and `inset` do not, which is why they refuse `auto` at the cascade.
    public Box margin(Insets value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                Objects.requireNonNull(value, "margin"),
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// The same margin on every edge.
    public Box margin(Length value) {
        return margin(Insets.all(value));
    }

    /// Whether this box is laid out in flow, and what it is a containing block
    /// for.
    ///
    /// The layout half's answer to a box that is not where the flow would put it
    /// — everything in the catalog until `segmented`'s indicator was a box beside
    /// another box. An absolute box is taken out of flow and placed against its
    /// nearest ancestor that is not [Position#STATIC], so it can sit *over*
    /// its siblings and move without disturbing them.
    public Box position(Position value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                Objects.requireNonNull(value, "position"),
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// How far each edge sits from the containing block's — CSS's `inset`, and
    /// its `top` / `right` / `bottom` / `left`.
    ///
    /// Meaningful on an absolute box and an offset on a relative one, which is
    /// CSS's rule and Yoga's. An edge left [Length#UNDEFINED] is not
    /// constrained at all: an absolute box with no insets is placed by its
    /// parent's alignment, and one with all four is stretched to fill.
    public Box inset(Insets value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                Objects.requireNonNull(value, "inset"),
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// The gap, for a box whose two gaps agree. Where they differ this is the
    /// **row** gap; Yoga is handed [#rowGap()] and [#columnGap()].
    public Length gap() {
        return rowGap;
    }

    /// Both gutters at once.
    public Box gap(Length value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                value,
                value,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// The space between lines, or between items in a column.
    public Box rowGap(Length value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                value,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// The space between items in a row, or between columns.
    public Box columnGap(Length value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                value,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// Share of the free space this box takes along its parent's main axis.
    public Box grow(double value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                value,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// The main-axis size this box starts from, before `flex-grow` and
    /// `flex-shrink` argue about the rest.
    ///
    /// `Length.AUTO` — the default — means "ask `width`, then the content", and
    /// `Length.points(0)` is what a row of equal columns wants: every child
    /// starts from nothing, so `flex-grow: 1` shares the *whole* row between
    /// them rather than sharing what their content left over.
    public Box basis(Length value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                Objects.requireNonNull(value, "flex-basis"),
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// How this box's wrapped lines share its cross axis. Means nothing unless
    /// it wraps.
    public Box alignContent(Align value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                Objects.requireNonNull(value, "align-content"),
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// How much this box gives back when its parent runs out of room.
    ///
    /// **1 by default, which is CSS's default and Yoga's under
    /// `useWebDefaults`** — so a `width` is a *preferred* width and a cramped row
    /// is free to take it back. `0` is what a fixed-size thing wants: a
    /// checkbox's 16px glyph, a switch's 36px pill, a control's 32px hit target.
    /// Every one of those would otherwise be squashed by a narrow window.
    public Box shrink(double value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                value,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// This box tagged with whatever produced it.
    ///
    /// Set by the renderer; read by hit testing. Nothing between the two looks
    /// at it.
    public Box owner(Object value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                value);
    }

    /// This box and everything under it as scenery: drawn exactly as before, but
    /// owned by nobody and asking for no particular cursor.
    ///
    /// Hit testing passes over a box with no owner, so scenery can sit on top of
    /// everything and still never take a press. What a drag's ghost is made
    /// of: the source's own box, drawn again under the pointer, which must not
    /// become the thing the pointer is over.
    public Box scenery() {
        var bare = new ArrayList<Box>(children.size());
        for (var child : children) {
            bare.add(child.scenery());
        }
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                Cursor.DEFAULT,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                bare,
                null);
    }

    /// Returns this box with the supplied children in layout and painting order.
    public Box children(Box... value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text,
                icon,
                mark,
                painting,
                List.of(value),
                owner);
    }

    /// This box with every colour it carries faded by `alpha`.
    ///
    /// What `opacity` means once it has reached the painter. The alpha of the
    /// background, the text, the icon, the mark, the border and the ring are each
    /// multiplied; nothing else changes, and `alpha >= 1` returns this box
    /// unchanged so the ordinary case allocates nothing.
    ///
    /// **This is not CSS group opacity.** The specified behaviour is to render
    /// the subtree into a layer and composite that layer once, so two overlapping
    /// children at `opacity: .5` show the backdrop through both rather than
    /// showing one through the other. Multiplying alpha per box differs exactly
    /// where children overlap — and nothing in the widget canon overlaps: a
    /// control is a row of a mark, an icon and a label, laid out side by side by
    /// Yoga. The design system asks for opacity in one place, `:disabled` at 45%,
    /// and there it is indistinguishable. A translucent box **with children** is
    /// not faded this way at all: the render tree rasterizes its subtree into a
    /// [Layer] at full strength and composites that once, which is the specified
    /// behaviour. This multiply is what a leaf gets.
    ///
    /// @param alpha 0 to 1
    public Box fade(double alpha) {
        if (alpha >= 1) {
            return this;
        }
        return new Box(
                fill.fade(alpha),
                decoration.fade(alpha),
                // Applied, so it must not be applied again: the painter accumulates
                // down the tree and fades each box exactly once.
                1.0,
                // Kept. Unlike alpha, a transform cannot be folded into the box's
                // values -- there is nothing on a `Box` to fold it into -- so the
                // painter carries the accumulated matrix alongside the box and
                // this field stays what the style asked for.
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                presence,
                text == null ? null : text.fade(alpha),
                icon == null ? null : new Glyph(icon.icon(), CssColor.fade(icon.argb(), alpha)),
                mark == null ? null : mark.fade(alpha),
                painting, // Not applied to the children here. The painter walks the tree
                // and accumulates, so a nested opacity multiplies once per level
                // rather than once per level per ancestor.
                children,
                owner);
    }

    /// What happens to a child that does not fit — CSS's `overflow`.
    ///
    /// Two engines read one keyword. **Yoga** reads it for sizing: a box whose
    /// overflow is not [Overflow#VISIBLE] does not grow to contain a child that
    /// overruns it, which is what makes a viewport a fixed size with a taller
    /// thing inside it. **The painter** reads it for the clip: the subtree is
    /// drawn inside this box's rectangle and nothing of it escapes.
    ///
    /// The clip reaches hit testing as well as paint, so a row scrolled out of
    /// sight is not merely invisible — it is not clickable either.
    public Box overflow(Overflow value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                Objects.requireNonNull(value, "overflow"),
                presence,
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// This box with its presence replaced: its `aspect-ratio`, which Yoga
    /// reads, and whether it is drawn, hit and selected. `display` is not read
    /// here: a box that exists is displayed.
    public Box presence(Presence value) {
        return new Box(
                fill,
                decoration,
                opacity,
                transform,
                cursor,
                direction,
                justifyContent,
                alignItems,
                alignSelf,
                alignContent,
                wrap,
                width,
                height,
                limits,
                margin,
                padding,
                rowGap,
                columnGap,
                flexGrow,
                flexShrink,
                flexBasis,
                position,
                inset,
                overflow,
                Objects.requireNonNull(value, "presence"),
                text,
                icon,
                mark,
                painting,
                children,
                owner);
    }

    /// This box with its `aspect-ratio` replaced: width over height, or NaN
    /// for `auto`. Yoga reads it, and sizes the axis the box does not fix.
    public Box aspectRatio(double value) {
        return presence(presence.aspectRatio(value));
    }

    /// Width over height, or NaN for `auto`: `aspect-ratio`.
    public double aspectRatio() {
        return presence.aspectRatio();
    }

    /// This box with every property a [ComputedStyle] carries applied to it.
    ///
    /// The join between the CSS engine and the two rendering engines, and the
    /// reason the property split is worth stating as an invariant: the layout
    /// half of the style lands on the fields Yoga reads, and the paint half on
    /// the ones Blend2D does. Nothing here interprets a string.
    ///
    /// `text`, `mark` and `children` are **not** taken from the style — a
    /// stylesheet decides how a node looks, not what it contains. But
    /// [ComputedStyle#color] does reach all three, because that is what `color`
    /// means.
    ///
    /// [ComputedStyle#opacity] is **not** applied here either, and that is
    /// deliberate rather than an omission: it belongs to the subtree, not to this
    /// box, so the painter accumulates it down the tree and calls [#fade(double)].
    /// Applying it here would fade a parent and leave its children at full
    /// strength.
    public Box style(ComputedStyle style) {
        Objects.requireNonNull(style, "style");
        return new Box(
                style.fill(),
                style.decoration(),
                style.opacity(),
                style.transform(),
                style.cursor(),
                style.direction(),
                style.justifyContent(),
                style.alignItems(),
                style.alignSelf(),
                style.alignContent(),
                style.wrap(),
                style.width(),
                style.height(),
                style.limits(),
                style.margin(),
                style.padding(),
                style.rowGap(),
                style.columnGap(),
                style.flexGrow(),
                style.flexShrink(),
                style.flexBasis(),
                style.position(),
                style.inset(),
                style.overflow(),
                style.presence(),
                // `white-space` and `text-overflow` reach the paragraph exactly
                // as `color` does — a `text` element is one box with one style,
                // and the cascade is where both were resolved.
                text == null
                        ? null
                        : new Text(
                                text.paragraph(),
                                style.color(),
                                style.textFlow(),
                                text.spans(),
                                style.typography().lettering().shadows(),
                                text.ranges()),
                // `color` reaches an icon exactly as it reaches text: Lucide's
                // set is drawn to be tinted, and a stylesheet saying `color`
                // means the same thing to both.
                icon == null ? null : new Glyph(icon.icon(), style.color()),
                mark == null
                        ? null
                        : new Mark(mark.kind(), style.color(), mark.thickness(), mark.start(), mark.sweep()),
                painting,
                children,
                owner);
    }
}
