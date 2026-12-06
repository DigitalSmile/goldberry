package dev.goldberry.widgets.data.ganttchart;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;

import dev.goldberry.kdl.KdlNode;
import dev.goldberry.kdl.KdlValue;
import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.data.intervalchart.IntervalValues;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// A scheduled task, displayed on its own row in a [GanttChart].
///
/// @param title    the nonblank task name
/// @param start    when the task begins
/// @param end      when the task ends, strictly after `start`
/// @param progress the completed fraction from zero to one, or empty when unstated
///
/// Read more [Charts](https://goldberry.dev/docs/components/charts.html#what-the-five-share).
@Markup("gantt-task")
public record GanttTask(String title, Instant start, Instant end, OptionalDouble progress) implements Widget.Leaf {

    public GanttTask {
        IntervalValues.name(title, "a task title");
        IntervalValues.range(start, end);
        Objects.requireNonNull(progress, "progress");
        if (progress.isPresent()) {
            var fraction = progress.getAsDouble();
            if (!Double.isFinite(fraction) || fraction < 0 || fraction > 1) {
                throw new IllegalArgumentException("task progress must be a fraction from zero to one");
            }
        }
    }

    /// A task whose progress is unstated.
    public GanttTask(String title, Instant start, Instant end) {
        this(title, start, end, OptionalDouble.empty());
    }

    /// A task that has completed a fraction of its scheduled work.
    public GanttTask(String title, Instant start, Instant end, double progress) {
        this(title, start, end, OptionalDouble.of(progress));
    }

    /// Reads a `gantt-task` inside a `gantt-chart`.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        if (!children.isEmpty()) {
            throw new IllegalArgumentException("a gantt-task has no child nodes at " + node.position());
        }
        var progress = switch (node.property("progress").orElse(null)) {
            case null -> OptionalDouble.empty();
            case KdlValue.Num(double value) -> OptionalDouble.of(value);
            default -> throw new IllegalArgumentException("progress= needs a number at " + node.position());
        };
        return new GanttTask(
                IntervalValues.argument(node),
                IntervalValues.time(node, "start"),
                IntervalValues.time(node, "end"),
                progress);
    }
}
