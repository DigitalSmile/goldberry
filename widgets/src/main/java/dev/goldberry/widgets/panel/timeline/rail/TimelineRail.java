package dev.goldberry.widgets.panel.timeline.rail;

import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.icon.Icon;
import dev.goldberry.layout.Length;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.panel.timeline.Entry;
import dev.goldberry.widgets.panel.timeline.Timeline;

/// The axis beside one entry: its marker, and the line running on from it — a
/// part, so a stylesheet can select it and a document cannot write it.
///
/// The rail stretches to the entry's full height, so the line is drawn from
/// this marker to the next whatever the body beside it holds; the line is
/// left out after the last marker unless the timeline is pending.
///
/// The marker sits in a [TimelineMarkerCell] as tall as one line of the head
/// beside it, centred — so the dot is on the label's centre whatever the
/// line-height token is, rather than a padding that assumed one.
///
/// @param icon      an icon for the marker, or null for a dot
/// @param colour    the dot's colour, or 0 for the stylesheet's
/// @param marker    a widget drawn in place of the dot, or null
/// @param placement where the entry is
public record TimelineRail(
        @Nullable Icon icon, int colour, @Nullable Widget marker, Entry.Placement placement)
        implements Widget.Leaf, Styled, Paints {

    @Override
    public String cssType() {
        return "timeline-rail";
    }

    @Override
    public Set<String> classes() {
        return Set.of();
    }

    @Override
    public List<Widget> children() {
        var cell = new TimelineMarkerCell(new TimelineMarker(icon, colour, marker, placement.pending()));
        return placement.continues() ? List.of(cell, new TimelineLine()) : List.of(cell);
    }

    @Override
    public Box render(ComputedStyle style, List<Box> boxes, Context context) {
        var box = Box.of().style(style).children(boxes.toArray(Box[]::new));
        // Size every rail from the same body line so a growing badge cannot shift one entry's axis.
        var horizontal = placement.direction() == Timeline.Direction.HORIZONTAL;
        var cross = horizontal ? style.height() : style.width();
        var line = context.font(style).lineHeight();
        if (cross instanceof Length.Points(var extent) && line > extent) {
            var size = Length.points((float) Math.ceil(line));
            return horizontal ? box.size(style.width(), size) : box.size(size, style.height());
        }
        return box;
    }
}
