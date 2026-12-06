package dev.goldberry.widgets.data.waterfallchart;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.value.CssColor;
import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.input.handler.Handles;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.Frame;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.text.Paragraph;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.data.SeriesPalette;
import dev.goldberry.widgets.data.linechart.geometry.PaintedGeometry;
import dev.goldberry.widgets.data.linechart.geometry.PlotGeometry;
import dev.goldberry.widgets.data.plot.Ticks;

/// A banded plot that gives pointer and keyboard readers the same selection.
record WaterfallSurface(
        WaterfallData data, String name, int selected, PaintedGeometry painted, IntPredicate onRead, IntConsumer onWalk)
        implements Widget.Leaf, Styled, Paints, Handles, Semantics {

    @Override
    public String cssType() {
        return "waterfall-plot";
    }

    @Override
    public Role role() {
        return Role.FIGURE;
    }

    @Override
    public String accessibleName() {
        return selected < 0 ? name : name + ": " + data.bars().get(selected).reading();
    }

    @Override
    public boolean isFocusable() {
        return true;
    }

    @Override
    @SuppressWarnings("ReturnValueIgnored")
    public void onPointer(PointerEvent event) {
        switch (event.kind()) {
            case EXITED, WHEEL -> onRead.test(-1);
            case MOVED, ENTERED, PRESSED, RELEASED, CLICKED -> {
                var geometry = painted.geometry();
                var local = event.local();
                var index = geometry != null && geometry.holds(local.x(), local.y())
                        ? geometry.indexAt(local.x(), data.bars().size(), true)
                        : -1;
                onRead.test(index);
            }
            default -> {}
        }
    }

    @Override
    @SuppressWarnings("ReturnValueIgnored")
    public void onKey(KeyEvent event) {
        if (event.kind() != KeyEvent.Kind.PRESSED || !event.modifiers().none()) {
            return;
        }
        switch (event.key()) {
            case RIGHT -> onWalk.accept(1);
            case LEFT -> onWalk.accept(-1);
            case HOME -> onRead.test(0);
            case END -> onRead.test(data.bars().size() - 1);
            case ESCAPE -> {
                if (!onRead.test(-1)) {
                    return;
                }
            }
            default -> {
                return;
            }
        }
        event.consume();
    }

    @Override
    public Box render(ComputedStyle style, List<Box> children, Context context) {
        var unit = data.unit();
        var min = data.min() / unit;
        var max = data.max() / unit;
        var ticks = new ArrayList<Tick>();
        for (var value : Ticks.extended(min, max, 5).values()) {
            var actual = value * unit;
            if (Double.isFinite(actual)) {
                ticks.add(new Tick(value, context.paragraph(style, WaterfallData.number(actual))));
            }
        }
        if (ticks.isEmpty()) {
            ticks.add(new Tick(0, context.paragraph(style, "0")));
        }
        var labels = data.bars().stream()
                .map(bar -> context.paragraph(style, bar.label()))
                .toList();
        var readout = selected < 0
                ? null
                : context.paragraph(style, data.bars().get(selected).reading());
        var painter = new Painted(
                data.bars(),
                ticks,
                labels,
                Math.min(min, ticks.getFirst().value()),
                Math.max(max, ticks.getLast().value()),
                unit,
                selected,
                readout,
                style.color(),
                context.color("--gb-surface", 0xFF3B4252),
                context.color("--gb-text", style.color()),
                SeriesPalette.of(context, 0),
                SeriesPalette.of(context, 1),
                SeriesPalette.of(context, 2),
                painted);
        return Box.of().style(style).painting(painter::paint);
    }

    private record Tick(double value, Paragraph label) {}

    private record Painted(
            List<WaterfallData.Bar> bars,
            List<Tick> ticks,
            List<Paragraph> labels,
            double min,
            double max,
            double unit,
            int selected,
            @Nullable Paragraph readout,
            int ink,
            int background,
            int readoutInk,
            int gain,
            int loss,
            int total,
            PaintedGeometry painted) {

        void paint(Frame frame, LogicalSize size) {
            var geometry = PlotGeometry.of(
                    ticks.stream().map(Tick::label).toList(), true, min, max, false, size.width(), size.height(), null);
            painted.paintedAs(geometry);
            if (geometry == null) {
                return;
            }
            var band = geometry.plotWidth() / bars.size();
            if (selected >= 0) {
                var left = geometry.left() + selected * band;
                fill(frame, left, geometry.top(), band, geometry.plotHeight(), CssColor.fade(ink, 0.1));
            }
            paintGrid(frame, geometry);
            paintBars(frame, geometry, band);
            paintNames(frame, geometry);
            if (readout != null) {
                paintReadout(frame, geometry, readout);
            }
        }

        private void paintGrid(Frame frame, PlotGeometry geometry) {
            var grid = CssColor.fade(ink, 0.14);
            for (var tick : ticks) {
                var y = geometry.y().at(tick.value());
                fill(frame, geometry.left(), y, geometry.plotWidth(), 1, grid);
                var label = tick.label();
                var layout = label.layout(Paragraph.UNCONSTRAINED);
                label.paint(
                        frame,
                        geometry.left() - PlotGeometry.GAP - layout.width(),
                        y - layout.height() / 2,
                        Paragraph.UNCONSTRAINED,
                        ink);
            }
            fill(frame, geometry.left(), geometry.y().at(0), geometry.plotWidth(), 1, CssColor.fade(ink, 0.38));
        }

        private void paintBars(Frame frame, PlotGeometry geometry, double band) {
            var width = band * 0.66;
            var connector = CssColor.fade(ink, 0.65);
            for (var i = 0; i < bars.size(); i++) {
                var bar = bars.get(i);
                var left = geometry.xOf(i, bars.size(), true) - width / 2;
                var from = geometry.y().at(bar.start() / unit);
                var to = geometry.y().at(bar.end() / unit);
                var colour = bar.total() ? total : bar.change() < 0 ? loss : gain;
                fill(frame, left, Math.min(from, to), width, Math.max(1, Math.abs(to - from)), colour);
                if (!bar.total()) {
                    fill(frame, left + width, to, band - width, 1, connector);
                }
            }
        }

        private void paintNames(Frame frame, PlotGeometry geometry) {
            var y = geometry.bottom() + PlotGeometry.GAP;
            var last = labels.size() - 1;
            var totalLabel = labels.getLast();
            var totalWidth = totalLabel.layout(Paragraph.UNCONSTRAINED).width();
            var totalLeft = labelLeft(geometry, last, totalWidth);
            var next = geometry.left();
            for (var i = 0; i < last; i++) {
                var label = labels.get(i);
                var width = label.layout(Paragraph.UNCONSTRAINED).width();
                var x = labelLeft(geometry, i, width);
                if (x >= next && x + width + PlotGeometry.GAP <= totalLeft) {
                    label.paint(frame, x, y, Paragraph.UNCONSTRAINED, ink);
                    next = x + width + PlotGeometry.GAP;
                }
            }
            if (totalWidth <= geometry.plotWidth()) {
                totalLabel.paint(frame, totalLeft, y, Paragraph.UNCONSTRAINED, ink);
            }
        }

        private double labelLeft(PlotGeometry geometry, int index, double width) {
            var centred = geometry.xOf(index, labels.size(), true) - width / 2;
            return Math.clamp(centred, geometry.left(), Math.max(geometry.left(), geometry.right() - width));
        }

        private void paintReadout(Frame frame, PlotGeometry geometry, Paragraph text) {
            var padding = 6;
            var maxText = geometry.plotWidth() - 2 * padding;
            if (maxText <= 0) {
                return;
            }
            var width = Math.min(maxText, text.layout(Paragraph.UNCONSTRAINED).width());
            var height = text.layout(width).height() + 2 * padding;
            if (height > geometry.plotHeight()) {
                return;
            }
            var outerWidth = width + 2 * padding;
            var selectedX = geometry.xOf(selected, bars.size(), true);
            var left = selectedX < geometry.left() + geometry.plotWidth() / 2
                    ? geometry.right() - outerWidth
                    : geometry.left();
            fill(frame, left, geometry.top(), outerWidth, height, background);
            text.paint(frame, left + padding, geometry.top() + padding, width, readoutInk);
        }

        private static void fill(Frame frame, double x, double y, double width, double height, int colour) {
            frame.fillRect((float) x, (float) y, (float) width, (float) height, colour);
        }
    }
}
