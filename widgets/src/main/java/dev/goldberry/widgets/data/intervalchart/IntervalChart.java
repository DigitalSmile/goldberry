package dev.goldberry.widgets.data.intervalchart;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;

import org.jspecify.annotations.Nullable;

import dev.goldberry.render.model.LogicalPoint;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;

/// Shared interval-chart data and the active reading held by its element.
public record IntervalChart(
        String type, String name, List<String> rows, List<Mark> marks, ZoneId zone, Attributes attributes)
        implements Widget.Stateful {

    public IntervalChart {
        rows = List.copyOf(rows);
        marks = List.copyOf(marks);
    }

    /// One horizontal mark, placed in a row of the chart.
    public record Mark(int row, String label, Instant start, Instant end, int colour, OptionalDouble progress) {}

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public State<?> createState() {
        return new Reading();
    }

    String heading(Mark mark) {
        var row = rows.get(mark.row());
        var caption = row.equals(mark.label()) ? row : row + " · " + mark.label();
        return mark.progress().isPresent()
                ? caption + " · " + Math.round(mark.progress().getAsDouble() * 100) + "%"
                : caption;
    }

    String range(Mark mark) {
        return timestamp(mark.start()) + " – " + timestamp(mark.end());
    }

    String timestamp(Instant value) {
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(zone).format(value);
    }

    static final class Reading extends State<IntervalChart> {

        private @Nullable Mark current;
        private List<IntervalDrawing.Hit> hits = List.of();

        @Override
        public Widget build(BuildContext context) {
            var chart = widget();
            var selected = current != null && chart.marks().contains(current) ? current : null;
            return new IntervalSurface(chart, selected, this);
        }

        void painted(List<IntervalDrawing.Hit> value) {
            hits = value;
        }

        void pick(float x, float y) {
            var point = new LogicalPoint(x, y);
            for (var hit : hits.reversed()) {
                if (hit.bounds().contains(point)) {
                    select(hit.mark());
                    return;
                }
            }
            select(null);
        }

        boolean select(@Nullable Mark mark) {
            if (Objects.equals(mark, current)) {
                return false;
            }
            setState(() -> current = mark);
            return true;
        }

        void step(int direction) {
            var marks = widget().marks();
            var index = current == null ? -1 : marks.indexOf(current);
            if (index < 0) {
                end(direction > 0);
            } else {
                select(marks.get(Math.clamp(index + direction, 0, marks.size() - 1)));
            }
        }

        void end(boolean first) {
            var marks = widget().marks();
            if (!marks.isEmpty()) {
                select(first ? marks.getFirst() : marks.getLast());
            }
        }
    }
}
