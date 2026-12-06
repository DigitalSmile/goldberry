package dev.goldberry.widgets.data.intervalchart;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.contrast.Contrast;
import dev.goldberry.css.value.CssColor;
import dev.goldberry.paint.Frame;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.text.Paragraph;
import dev.goldberry.text.flow.TextFlow;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widgets.data.ChartStatus;
import dev.goldberry.widgets.data.SeriesPalette;
import dev.goldberry.widgets.data.intervalchart.IntervalChart.Mark;
import dev.goldberry.widgets.data.intervalchart.IntervalChart.Reading;
import dev.goldberry.widgets.data.plot.Scale;
import dev.goldberry.widgets.data.plot.TimeTicks;

/// Paints labelled intervals and keeps the last painted rectangles for input.
final class IntervalDrawing {

    private static final float GAP = 6;
    private static final int BLACK = 0xff000000;
    private static final int WHITE = 0xffffffff;

    private final List<Paragraph> rows;
    private final List<MarkInk> marks;
    private final List<Tick> ticks;
    private final Reading reading;
    private final @Nullable Paragraph caption;
    private final @Nullable Paragraph startText;
    private final @Nullable Paragraph endText;
    private final float lineHeight;
    private final float rowHeight;
    private final float labelWidth;
    private final int ink;
    private final int grid;
    private final int highlight;
    private final Instant start;
    private final Instant end;

    IntervalDrawing(
            IntervalChart chart,
            @Nullable Mark selected,
            Reading reading,
            ComputedStyle style,
            Paints.Context context) {
        this.reading = reading;
        rows = chart.rows().stream().map(row -> context.paragraph(style, row)).toList();
        marks = chart.marks().stream()
                .map(mark -> new MarkInk(
                        mark,
                        chart.rows().get(mark.row()).equals(mark.label())
                                ? null
                                : context.paragraph(style, mark.label()),
                        SeriesPalette.of(context, mark.colour()),
                        mark.equals(selected)))
                .toList();
        var base = context.paragraph(style, ChartStatus.NO_DATA);
        lineHeight = (float) base.layout(Paragraph.UNCONSTRAINED).height();
        rowHeight = Math.max(28, lineHeight + 2 * GAP);
        labelWidth = (float) rows.stream()
                .mapToDouble(label -> label.layout(Paragraph.UNCONSTRAINED).width())
                .max()
                .orElse(0);
        ink = style.color();
        grid = context.color("--gb-chart-grid", CssColor.fade(ink, 0.25));
        highlight = context.color("--gb-focus", ink);
        caption =
                selected == null ? (marks.isEmpty() ? base : null) : context.paragraph(style, chart.heading(selected));
        startText = selected == null
                ? null
                : context.paragraph(
                        style, "From " + chart.timestamp(selected.start()).replace('T', ' '));
        endText = selected == null
                ? null
                : context.paragraph(
                        style, "To " + chart.timestamp(selected.end()).replace('T', ' '));
        start = chart.marks().stream()
                .map(Mark::start)
                .min(Comparator.naturalOrder())
                .orElse(Instant.EPOCH);
        end = chart.marks().stream()
                .map(Mark::end)
                .max(Comparator.naturalOrder())
                .orElse(Instant.EPOCH);
        var labelling = TimeTicks.of(start, end, 6, chart.zone());
        var times = labelling.values().isEmpty() ? List.of(start, end) : labelling.values();
        ticks = times.stream()
                .map(time -> new Tick(offset(time), context.paragraph(style, labelling.label(time, chart.zone()))))
                .toList();
    }

    float height() {
        return marks.isEmpty() ? 2 * GAP + lineHeight : rows.size() * rowHeight + 4 * lineHeight + 4 * GAP;
    }

    void paint(Frame frame, LogicalSize size) {
        var width = size.width();
        oneLine(caption, frame, GAP, GAP, width - 2 * GAP, ink);
        oneLine(startText, frame, GAP, GAP + lineHeight, width - 2 * GAP, ink);
        oneLine(endText, frame, GAP, GAP + 2 * lineHeight, width - 2 * GAP, ink);

        var left = Math.min(labelWidth + 2 * GAP, width / 3);
        var right = width - GAP;
        var top = 3 * lineHeight + 2 * GAP;
        var rowSpace = Math.min(rowHeight, (size.height() - top - lineHeight - 2 * GAP) / Math.max(1, rows.size()));
        if (marks.isEmpty() || right - left < 1 || rowSpace < 1) {
            reading.painted(List.of());
            return;
        }

        var bottom = top + rowSpace * rows.size();
        var scale = Scale.linear(0, offset(end), left, right);
        paintAxis(frame, width, scale, left, top, bottom, right);
        for (var row = 0; row < rows.size(); row++) {
            var at = top + row * rowSpace;
            if (rowSpace >= lineHeight) {
                oneLine(rows.get(row), frame, GAP, at + (rowSpace - lineHeight) / 2, left - 2 * GAP, ink);
            }
        }

        var hits = new ArrayList<Hit>(marks.size());
        var barHeight = Math.max(1, rowSpace - GAP);
        for (var entry : marks) {
            var mark = entry.mark();
            var x = (float) Math.min(scale.at(offset(mark.start())), right - 1);
            var endX = (float) scale.at(offset(mark.end()));
            var y = top + mark.row() * rowSpace + (rowSpace - barHeight) / 2;
            var bounds = LogicalRect.of(x, y, Math.max(1, endX - x), barHeight);
            paintMark(frame, bounds, entry);
            hits.add(new Hit(mark, bounds));
        }
        reading.painted(List.copyOf(hits));
    }

    private double offset(Instant instant) {
        var duration = Duration.between(start, instant);
        return duration.getSeconds() + duration.getNano() / 1_000_000_000.0;
    }

    private void paintAxis(Frame frame, float width, Scale scale, float left, float top, float bottom, float right) {
        frame.fillRect(left, bottom, right - left, 1, grid);
        var lastEnd = 0.0;
        for (var tick : ticks) {
            var x = (float) scale.at(tick.offset());
            frame.fillRect(x, top, 1, bottom - top, grid);
            var label = tick.label();
            var labelSize = label.layout(Paragraph.UNCONSTRAINED).width();
            if (labelSize > width - 2 * GAP) {
                continue;
            }
            var at = Math.clamp(x - labelSize / 2, GAP, width - GAP - labelSize);
            if (at >= lastEnd) {
                label.paint(frame, at, bottom + GAP, Paragraph.UNCONSTRAINED, ink);
                lastEnd = at + labelSize + GAP;
            }
        }
    }

    private void paintMark(Frame frame, LogicalRect bounds, MarkInk entry) {
        var x = bounds.left();
        var y = bounds.top();
        var width = bounds.width();
        var height = bounds.height();
        var col = entry.colour();
        var progress = entry.mark().progress();
        if (progress.isPresent()) {
            frame.fillRect(x, y, width, height, CssColor.fade(col, 0.35));
            frame.fillRect(x, y, (float) (width * progress.getAsDouble()), height, col);
            frame.fillRect(x, y + height - 1, width, 1, col);
        } else {
            frame.fillRect(x, y, width, height, col);
        }
        if (entry.selected()) {
            frame.fillRect(x, y, width, Math.min(2, height), highlight);
            frame.fillRect(x, y + Math.max(0, height - 2), width, Math.min(2, height), highlight);
        }
        if (entry.label() != null && height >= lineHeight && width > 3 * GAP && Contrast.isOpaque(col)) {
            var foreground = Contrast.ratio(BLACK, col) >= Contrast.ratio(WHITE, col) ? BLACK : WHITE;
            oneLine(entry.label(), frame, x + GAP, y + (height - lineHeight) / 2, width - 2 * GAP, foreground);
        }
    }

    private static void oneLine(@Nullable Paragraph paragraph, Frame frame, float x, float y, float width, int colour) {
        if (paragraph != null && width > 0) {
            paragraph.paint(frame, x, y, width, colour, TextFlow.ELLIPSIS);
        }
    }

    record Hit(Mark mark, LogicalRect bounds) {}

    private record Tick(double offset, Paragraph label) {}

    private record MarkInk(Mark mark, @Nullable Paragraph label, int colour, boolean selected) {}
}
