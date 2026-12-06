package dev.goldberry.plot.view;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.i18n.Labels;
import dev.goldberry.i18n.ToolkitLabel;
import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.input.handler.Handles;
import dev.goldberry.paint.Box;
import dev.goldberry.plot.axis.PlotAxis;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.data.SeriesPalette;

record PlotSurface(
        PlotView plot,
        Viewport viewport,
        PlotAxis x,
        PlotAxis y,
        int selected,
        Consumer<@Nullable Geometry> onPaint,
        Consumer<PointerEvent> pointer,
        Consumer<KeyEvent> keyInput)
        implements Widget.Leaf, Attributed<PlotSurface>, Styled, Paints, Handles, Semantics {

    private static final MathContext LEGEND_PRECISION = new MathContext(6);

    @Override
    public String cssType() {
        return plot.cssType();
    }

    @Override
    public Attributes attributes() {
        return plot.attributes();
    }

    @Override
    public PlotSurface withAttributes(Attributes value) {
        return new PlotSurface(plot.withAttributes(value), viewport, x, y, selected, onPaint, pointer, keyInput);
    }

    @Override
    public @Nullable String id() {
        return attributes().id();
    }

    @Override
    public Set<String> classes() {
        return attributes().classes();
    }

    @Override
    public Role role() {
        return Role.FIGURE;
    }

    @Override
    public String accessibleName() {
        var name = Objects.requireNonNullElse(attributes().name(), plot.defaultName());
        if (plot.data().isEmpty()) {
            return name + ": " + Labels.text(ToolkitLabel.NO_PLOT_DATA);
        }
        return selected < 0
                ? name
                : name + ": " + plot.data().samples().get(selected).reading();
    }

    @Override
    public boolean isFocusable() {
        return !plot.data().isEmpty();
    }

    @Override
    public void onPointerCapture(PointerEvent event) {
        // A captured click can still be stopped before application click actions run.
        if (event.kind() == PointerEvent.Kind.CLICKED) {
            pointer.accept(event);
        }
    }

    @Override
    public void onPointer(PointerEvent event) {
        pointer.accept(event);
    }

    @Override
    public void onKey(KeyEvent event) {
        keyInput.accept(event);
    }

    @Override
    public Box render(ComputedStyle style, List<Box> children, Context context) {
        if (plot.data().isEmpty()) {
            var message = context.paragraph(style, Labels.text(ToolkitLabel.NO_PLOT_DATA));
            return Box.of().style(style).painting((frame, size) -> {
                onPaint.accept(null);
                PlotDrawing.paintEmpty(frame, size, message, style.color());
            });
        }

        var sample = selected < 0 ? null : plot.data().samples().get(selected);
        var color = plot.colorScale();
        var drawing = new PlotDrawing(
                plot.data().marks(),
                viewport,
                x,
                y,
                xTicks(style, context),
                numericTicks(y.visibleTicks(viewport.y(), viewport.span()), style, context),
                numericTicks(y.ticks(), style, context),
                context.paragraph(style, plot.xLabel()),
                context.paragraph(style, plot.yLabel()),
                context.paragraph(style, "0"),
                sample,
                sample == null ? null : context.paragraph(style, sample.display()),
                style.color(),
                context.color("--gb-surface", 0xFFFFFFFF),
                SeriesPalette.of(context, 0),
                context.color("--gb-plot-low", 0xFF354E82),
                context.color("--gb-plot-high", 0xFFF6D766),
                color == null ? null : legend(color, style, context),
                onPaint);
        return Box.of().style(style).painting(drawing::paint);
    }

    private static PlotDrawing.Legend legend(PlotView.ColorScale color, ComputedStyle style, Context context) {
        var constant = Double.compare(color.min(), color.max()) == 0;
        var min = legendNumber(color.min());
        var max = legendNumber(color.max());
        if (!constant && min.equals(max)) {
            min = PlotAxis.number(color.min());
            max = PlotAxis.number(color.max());
        }
        return new PlotDrawing.Legend(context.paragraph(style, min), context.paragraph(style, max), constant);
    }

    private static String legendNumber(double value) {
        return PlotAxis.number(BigDecimal.valueOf(value).round(LEGEND_PRECISION).doubleValue());
    }

    private List<PlotDrawing.Tick> xTicks(ComputedStyle style, Context context) {
        if (plot.xLabels().isEmpty()) {
            return numericTicks(x.visibleTicks(viewport.x(), viewport.span()), style, context);
        }
        var fractions = x.map(0, 1);
        return IntStream.rangeClosed(1, plot.xLabels().size())
                .filter(index -> {
                    var position = fractions.at(index);
                    return position >= viewport.x() && position <= viewport.x() + viewport.span();
                })
                .mapToObj(index -> new PlotDrawing.Tick(
                        index, context.paragraph(style, plot.xLabels().get(index - 1))))
                .toList();
    }

    private static List<PlotDrawing.Tick> numericTicks(List<Double> values, ComputedStyle style, Context context) {
        return values.stream()
                .map(value -> new PlotDrawing.Tick(value, context.paragraph(style, PlotAxis.number(value))))
                .toList();
    }
}
