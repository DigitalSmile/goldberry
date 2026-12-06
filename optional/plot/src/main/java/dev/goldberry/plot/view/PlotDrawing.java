package dev.goldberry.plot.view;

import java.util.List;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.value.CssColor;
import dev.goldberry.paint.Frame;
import dev.goldberry.paint.Path;
import dev.goldberry.paint.stroke.Stroke;
import dev.goldberry.plot.axis.PlotAxis;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.text.Paragraph;

record PlotDrawing(
        List<Mark> marks,
        Viewport viewport,
        PlotAxis xAxis,
        PlotAxis yAxis,
        List<Tick> xTicks,
        List<Tick> yTicks,
        List<Tick> fittedYTicks,
        Paragraph xTitle,
        Paragraph yTitle,
        Paragraph defaultTick,
        @Nullable Sample selected,
        @Nullable Paragraph reading,
        int ink,
        int surface,
        int marker,
        int lowColor,
        int highColor,
        @Nullable Legend legend,
        Consumer<@Nullable Geometry> onPaint) {

    private static final double GAP = 6;
    private static final double RAMP_WIDTH = 10;
    private static final int RAMP_STEPS = 32;
    private static final Path MARK = Path.circle(0, 0, 4);
    private static final Path HIGHLIGHT = Path.circle(0, 0, 6);
    private static final Stroke STROKE = Stroke.of(1.5);
    private static final Stroke SELECTION = Stroke.of(3);

    record Tick(double value, Paragraph label) {}

    record Legend(Paragraph min, Paragraph max, boolean constant) {
        double width() {
            return 3 * GAP + RAMP_WIDTH + Math.max(PlotDrawing.width(min), PlotDrawing.width(max));
        }
    }

    void paint(Frame frame, LogicalSize size) {
        var textHeight = defaultTick.layout(Paragraph.UNCONSTRAINED).height();
        var gutter = fittedYTicks.stream()
                .mapToDouble(tick -> width(tick.label()))
                .max()
                .orElse(0);
        var left = Math.min(gutter + GAP, size.width() * 0.4) + GAP;
        var visibleLegend = legend != null && legend.width() <= size.width() / 3 ? legend : null;
        var legendWidth = visibleLegend == null ? 0 : visibleLegend.width();
        var right = size.width() - GAP - legendWidth;
        var top = textHeight + 2 * GAP;
        var bottom = size.height() - 2 * textHeight - 2 * GAP;
        if (right <= left || bottom <= top) {
            onPaint.accept(null);
            return;
        }

        var width = (right - left) / viewport.span();
        var height = (bottom - top) / viewport.span();
        var x = left - width * viewport.x();
        var y = bottom + height * viewport.y();
        var geometry = new Geometry(left, top, right, bottom, xAxis.map(x, x + width), yAxis.map(y, y - height));
        onPaint.accept(geometry);
        paintAxes(frame, geometry, textHeight);
        paintMarks(frame, geometry);
        paintYLabels(frame, geometry, textHeight);
        if (visibleLegend != null) {
            paintLegend(frame, geometry, visibleLegend, textHeight);
        }
    }

    private void paintAxes(Frame frame, Geometry geometry, double textHeight) {
        var left = geometry.left();
        var top = geometry.top();
        var bottom = geometry.bottom();
        var right = geometry.right();
        var grid = CssColor.fade(ink, 0.17);
        var nextLabel = left;
        for (var tick : xTicks) {
            var x = geometry.x().at(tick.value());
            if (x < left - 0.01 || x > right + 0.01) {
                continue;
            }
            fill(frame, x, top, 1, geometry.height(), grid);
            var width = width(tick.label());
            var start = Math.clamp(x - width / 2, left, Math.max(left, right - width));
            if (width <= geometry.width() && start >= nextLabel) {
                tick.label().paint(frame, start, bottom + GAP, Paragraph.UNCONSTRAINED, ink);
                nextLabel = start + width + GAP;
            }
        }
        for (var tick : yTicks) {
            var y = geometry.y().at(tick.value());
            if (y >= top - 0.01 && y <= bottom + 0.01) {
                fill(frame, left, y, geometry.width(), 1, grid);
            }
        }

        var xWidth = width(xTitle);
        if (xWidth <= geometry.width()) {
            xTitle.paint(
                    frame,
                    left + (geometry.width() - xWidth) / 2,
                    bottom + textHeight + GAP,
                    Paragraph.UNCONSTRAINED,
                    ink);
        }
        var yWidth = width(yTitle);
        var readingWidth = reading == null ? 0 : width(reading);
        var showReading = reading != null && readingWidth <= geometry.width();
        if (yWidth <= geometry.width() && (!showReading || yWidth + GAP + readingWidth <= geometry.width())) {
            yTitle.paint(frame, left, GAP, Paragraph.UNCONSTRAINED, ink);
        }
        if (reading != null && showReading) {
            reading.paint(frame, right - readingWidth, GAP, Paragraph.UNCONSTRAINED, ink);
        }
    }

    private void paintYLabels(Frame frame, Geometry geometry, double textHeight) {
        var next = geometry.bottom() + textHeight;
        for (var tick : yTicks) {
            var y = geometry.y().at(tick.value());
            var top = y - textHeight / 2;
            if (y < geometry.top() - 0.01 || y > geometry.bottom() + 0.01 || top + textHeight > next) {
                continue;
            }
            var width = width(tick.label());
            var left = geometry.left() - GAP - width;
            if (left < 0) {
                if (viewport.equals(Viewport.FIT) || width > geometry.width() / 2) {
                    continue;
                }
                // Keep the viewport's origin stable when zoomed labels gain decimal places.
                left = 0;
                fill(frame, left, top, width + 2, textHeight, surface);
            }
            tick.label().paint(frame, left, top, Paragraph.UNCONSTRAINED, ink);
            next = top;
        }
    }

    private void paintMarks(Frame frame, Geometry geometry) {
        frame.save();
        try {
            var outset = viewport.equals(Viewport.FIT) ? GAP : 0;
            frame.clipTo(
                    geometry.left() - outset,
                    geometry.top() - outset,
                    geometry.width() + 2 * outset,
                    geometry.height() + 2 * outset);
            for (var mark : marks) {
                switch (mark) {
                    case Mark.Dot(var x, var y) ->
                        frame.fillPath(geometry.x().at(x), geometry.y().at(y), MARK, marker);
                    case Mark.Bar(var x1, var y1, var x2, var y2) -> rectangle(frame, geometry, x1, y1, x2, y2, marker);
                    case Mark.Cell(var x1, var y1, var x2, var y2, var intensity) ->
                        rectangle(frame, geometry, x1, y1, x2, y2, color(intensity));
                    case Mark.Line(var x1, var y1, var x2, var y2, var intensity) ->
                        frame.strokePath(
                                line(geometry, x1, y1, x2, y2), STROKE, intensity < 0 ? ink : color(intensity));
                }
            }
            var sample = selected;
            if (sample != null) {
                paintSelection(frame, geometry, sample);
            }
        } finally {
            frame.restore();
        }
        fill(frame, geometry.left(), geometry.top(), 1, geometry.height(), ink);
        fill(frame, geometry.left(), geometry.bottom(), geometry.width(), 1, ink);
    }

    private void paintSelection(Frame frame, Geometry geometry, Sample sample) {
        switch (sample.kind()) {
            case POINT -> {
                var x = geometry.x().at(sample.x());
                var y = geometry.y().at(sample.y());
                frame.fillPath(x, y, HIGHLIGHT, ink);
                frame.fillPath(x, y, MARK, marker);
            }
            case REGION -> {
                var x1 = geometry.x().at(sample.x1());
                var x2 = geometry.x().at(sample.x2());
                var y1 = geometry.y().at(sample.y1());
                var y2 = geometry.y().at(sample.y2());
                frame.strokePath(
                        Path.rect(Math.min(x1, x2), Math.min(y1, y2), Math.abs(x2 - x1), Math.abs(y2 - y1)),
                        STROKE,
                        ink);
            }
            case SEGMENT ->
                frame.strokePath(line(geometry, sample.x1(), sample.y1(), sample.x2(), sample.y2()), SELECTION, ink);
        }
    }

    private void paintLegend(Frame frame, Geometry geometry, Legend legend, double textHeight) {
        var x = geometry.right() + 2 * GAP;
        var step = geometry.height() / RAMP_STEPS;
        for (var index = 0; index < RAMP_STEPS; index++) {
            var position = legend.constant() ? 0.5 : (double) index / (RAMP_STEPS - 1);
            fill(frame, x, geometry.bottom() - (index + 1) * step, RAMP_WIDTH, step + 0.3, color(position));
        }
        var textX = x + RAMP_WIDTH + GAP;
        if (legend.constant()) {
            legend.min()
                    .paint(
                            frame,
                            textX,
                            (geometry.top() + geometry.bottom() - textHeight) / 2,
                            Paragraph.UNCONSTRAINED,
                            ink);
        } else {
            legend.max().paint(frame, textX, geometry.top(), Paragraph.UNCONSTRAINED, ink);
            legend.min().paint(frame, textX, geometry.bottom() - textHeight, Paragraph.UNCONSTRAINED, ink);
        }
    }

    private int color(double value) {
        return CssColor.mix(lowColor, highColor, value);
    }

    static void paintEmpty(Frame frame, LogicalSize size, Paragraph message, int ink) {
        if (size.width() > 0) {
            var width = Math.min(size.width(), width(message));
            var height = message.layout(width).height();
            if (height <= size.height()) {
                message.paint(frame, (size.width() - width) / 2, (size.height() - height) / 2, width, ink);
            }
        }
    }

    private static double width(Paragraph text) {
        return text.layout(Paragraph.UNCONSTRAINED).width();
    }

    private static Path line(Geometry geometry, double x1, double y1, double x2, double y2) {
        return Path.line(
                geometry.x().at(x1),
                geometry.y().at(y1),
                geometry.x().at(x2),
                geometry.y().at(y2));
    }

    private static void rectangle(Frame frame, Geometry geometry, double x1, double y1, double x2, double y2, int ink) {
        var a = geometry.x().at(x1);
        var b = geometry.x().at(x2);
        var c = geometry.y().at(y1);
        var d = geometry.y().at(y2);
        fill(frame, Math.min(a, b), Math.min(c, d), Math.abs(b - a), Math.abs(d - c), ink);
    }

    private static void fill(Frame frame, double x, double y, double width, double height, int ink) {
        frame.fillRect((float) x, (float) y, (float) width, (float) height, ink);
    }
}
