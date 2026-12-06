package dev.goldberry.widgets.data.statetimeline;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;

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

/// Shows when a named lane held each state. A gap in a lane displays the period
/// between recorded states. Lanes follow their first occurrence in `intervals`.
/// Colours are assigned by sorted state name, so reordering or moving intervals
/// with the same set of states keeps their colours. Point to a mark or use the
/// arrow keys, Home and End on the focused chart to read its time range.
///
/// ```kdl
/// state-timeline zone="UTC" {
///     state-interval "Queued" lane="Orders" start="2026-12-01T09:00:00Z" end="2026-12-01T10:00:00Z"
/// }
/// ```
///
/// @param intervals  the intervals, which may touch but must not overlap within a lane
/// @param zone       the time zone used to show ticks and readouts
/// @param attributes common widget attributes
///
/// Read more [Charts](https://goldberry.dev/docs/components/charts.html#what-the-five-share).
@Markup("state-timeline")
public record StateTimeline(List<StateInterval> intervals, ZoneId zone, Attributes attributes)
        implements Widget.Stateless, Attributed<StateTimeline> {

    public StateTimeline {
        intervals = List.copyOf(intervals);
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(attributes, "attributes");
        var latestEnd = new HashMap<String, StateInterval>();
        for (var interval : chronological(intervals)) {
            var previous = latestEnd.put(interval.lane(), interval);
            if (previous != null && previous.end().isAfter(interval.start())) {
                throw new IllegalArgumentException("overlapping states in lane " + interval.lane());
            }
        }
    }

    /// Displays these intervals in UTC.
    public StateTimeline(List<StateInterval> intervals) {
        this(intervals, ZoneOffset.UTC);
    }

    /// Displays these intervals in `zone`.
    public StateTimeline(List<StateInterval> intervals, ZoneId zone) {
        this(intervals, zone, Attributes.NONE);
    }

    @Override
    public StateTimeline withAttributes(Attributes value) {
        return new StateTimeline(intervals, zone, value);
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public Widget build(BuildContext context) {
        var lanes = new LinkedHashMap<String, ArrayList<StateInterval>>();
        for (var interval : intervals) {
            lanes.computeIfAbsent(interval.lane(), _ -> new ArrayList<>()).add(interval);
        }
        var states =
                intervals.stream().map(StateInterval::state).distinct().sorted().toList();
        var palette = new HashMap<String, Integer>();
        for (var i = 0; i < states.size(); i++) {
            palette.put(states.get(i), i);
        }

        var marks = new ArrayList<Mark>(intervals.size());
        var labels = List.copyOf(lanes.keySet());
        var row = 0;
        for (var lane : lanes.values()) {
            for (var interval : chronological(lane)) {
                marks.add(new Mark(
                        row,
                        interval.state(),
                        interval.start(),
                        interval.end(),
                        palette.getOrDefault(interval.state(), 0),
                        OptionalDouble.empty()));
            }
            row++;
        }
        return new IntervalChart("state-timeline", "State timeline", labels, marks, zone, attributes);
    }

    private static List<StateInterval> chronological(List<StateInterval> intervals) {
        return intervals.stream()
                .sorted(Comparator.comparing(StateInterval::start))
                .toList();
    }

    /// Builds a `state-timeline` from `state-interval` children.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        var intervals = new ArrayList<StateInterval>(children.size());
        for (var child : children) {
            if (!(child instanceof StateInterval interval)) {
                throw new IllegalArgumentException(
                        "a state-timeline accepts state-interval children at " + node.position());
            }
            intervals.add(interval);
        }
        return new StateTimeline(intervals, IntervalValues.zone(node), Attributes.of(node));
    }
}
