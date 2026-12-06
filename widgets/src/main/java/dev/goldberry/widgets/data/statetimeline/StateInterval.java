package dev.goldberry.widgets.data.statetimeline;

import java.time.Instant;
import java.util.List;

import dev.goldberry.kdl.KdlNode;
import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.data.intervalchart.IntervalValues;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// A state that holds from `start` up to `end` in one [StateTimeline] lane.
///
/// @param lane  the nonblank lane name
/// @param state the nonblank state name, shared by intervals of the same state
/// @param start when the state starts, inclusive
/// @param end   when the state ends, exclusive and strictly after `start`
///
/// Read more [Charts](https://goldberry.dev/docs/components/charts.html#what-the-five-share).
@Markup("state-interval")
public record StateInterval(String lane, String state, Instant start, Instant end) implements Widget.Leaf {

    public StateInterval {
        IntervalValues.name(lane, "a lane name");
        IntervalValues.name(state, "a state name");
        IntervalValues.range(start, end);
    }

    /// Reads a `state-interval` inside a `state-timeline`.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        if (!children.isEmpty()) {
            throw new IllegalArgumentException("a state-interval has no child nodes at " + node.position());
        }
        return new StateInterval(
                IntervalValues.required(node, "lane"),
                IntervalValues.argument(node),
                IntervalValues.time(node, "start"),
                IntervalValues.time(node, "end"));
    }
}
