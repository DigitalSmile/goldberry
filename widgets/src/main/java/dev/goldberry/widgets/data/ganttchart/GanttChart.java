package dev.goldberry.widgets.data.ganttchart;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.kdl.KdlNode;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.data.intervalchart.IntervalChart;
import dev.goldberry.widgets.data.intervalchart.IntervalChart.Mark;
import dev.goldberry.widgets.data.intervalchart.IntervalValues;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// Displays scheduled tasks on a time axis, one task per row. When a task has
/// progress its solid fill shows the completed fraction of its bar. Point to a
/// task or use the arrow keys, Home and End to read its dates and progress.
///
/// ```kdl
/// gantt-chart zone="UTC" {
///     gantt-task "Design" start="2026-12-01T09:00:00Z" end="2026-12-01T10:00:00Z" progress=0.5
/// }
/// ```
///
/// @param tasks      the tasks, displayed in their given order
/// @param zone       the time zone used to show ticks and readouts
/// @param attributes common widget attributes
///
/// Read more [Charts](https://goldberry.dev/docs/components/charts.html#what-the-five-share).
@Markup("gantt-chart")
public record GanttChart(List<GanttTask> tasks, ZoneId zone, Attributes attributes)
        implements Widget.Stateless, Attributed<GanttChart> {

    public GanttChart {
        tasks = List.copyOf(tasks);
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(attributes, "attributes");
    }

    /// Displays these tasks in UTC.
    public GanttChart(List<GanttTask> tasks) {
        this(tasks, ZoneOffset.UTC);
    }

    /// Displays these tasks in `zone`.
    public GanttChart(List<GanttTask> tasks, ZoneId zone) {
        this(tasks, zone, Attributes.NONE);
    }

    @Override
    public GanttChart withAttributes(Attributes value) {
        return new GanttChart(tasks, zone, value);
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public Widget build(BuildContext context) {
        var marks = new ArrayList<Mark>(tasks.size());
        for (var row = 0; row < tasks.size(); row++) {
            var task = tasks.get(row);
            marks.add(new Mark(row, task.title(), task.start(), task.end(), row, task.progress()));
        }
        return new IntervalChart(
                "gantt-chart",
                "Gantt chart",
                tasks.stream().map(GanttTask::title).toList(),
                marks,
                zone,
                attributes);
    }

    /// Builds a `gantt-chart` from `gantt-task` children.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        var tasks = new ArrayList<GanttTask>(children.size());
        for (var child : children) {
            if (!(child instanceof GanttTask task)) {
                throw new IllegalArgumentException("a gantt-chart accepts gantt-task children at " + node.position());
            }
            tasks.add(task);
        }
        return new GanttChart(tasks, IntervalValues.zone(node), Attributes.of(node));
    }
}
