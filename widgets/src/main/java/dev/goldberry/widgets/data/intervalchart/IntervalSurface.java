package dev.goldberry.widgets.data.intervalchart;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.input.handler.Handles;
import dev.goldberry.layout.Length;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.data.ChartStatus;
import dev.goldberry.widgets.data.intervalchart.IntervalChart.Mark;
import dev.goldberry.widgets.data.intervalchart.IntervalChart.Reading;

/// The interval plot, including its hit target and keyboard readout.
record IntervalSurface(IntervalChart chart, @Nullable Mark selected, Reading reading)
        implements Widget.Leaf, Styled, Paints, Handles, Semantics {

    @Override
    public String cssType() {
        return chart.type();
    }

    @Override
    public @Nullable String id() {
        return chart.attributes().id();
    }

    @Override
    public Set<String> classes() {
        return chart.attributes().classes();
    }

    @Override
    public Role role() {
        return Role.FIGURE;
    }

    @Override
    public String accessibleName() {
        var name = Objects.requireNonNullElse(chart.attributes().name(), chart.name());
        if (selected != null) {
            return name + ": " + chart.heading(selected) + ", " + chart.range(selected);
        }
        return chart.marks().isEmpty() ? name + ": " + ChartStatus.NO_DATA : name;
    }

    @Override
    public boolean isFocusable() {
        return !chart.marks().isEmpty();
    }

    @Override
    public Box render(ComputedStyle style, List<Box> children, Context context) {
        var drawing = new IntervalDrawing(chart, selected, reading, style, context);
        var box = Box.of().style(style).painting(drawing::paint);
        return style.height() instanceof Length.Keyword
                ? box.size(style.width(), Length.points(drawing.height()))
                : box;
    }

    @Override
    public void onPointer(PointerEvent event) {
        switch (event.kind()) {
            case EXITED -> reading.select(null);
            case MOVED, ENTERED, PRESSED -> {
                var point = event.content();
                reading.pick(point.x(), point.y());
            }
            default -> {}
        }
    }

    @Override
    public void onKey(KeyEvent event) {
        if (event.kind() != KeyEvent.Kind.PRESSED
                || !event.modifiers().none()
                || chart.marks().isEmpty()) {
            return;
        }
        switch (event.key()) {
            case LEFT -> reading.step(-1);
            case RIGHT -> reading.step(1);
            case HOME -> reading.end(true);
            case END -> reading.end(false);
            case ESCAPE -> {
                if (!reading.select(null)) {
                    return;
                }
            }
            default -> {
                return;
            }
        }
        event.consume();
    }
}
