# Charts

## `chart-dashboard`

A chart dashboard puts application-supplied charts in titled cards. Give each
card a stable ID and a title. IDs must be unique, and IDs and titles must be
nonblank. Cards appear in the order the application supplies.

The dashboard offers **Add chart**, **Edit**, and **Remove** when the application
supplies those actions. Edit and Remove report the card's ID. The application
opens any editor, saves the configuration if needed, and publishes a new
dashboard value after a change. The charts keep their own data and interactions.

<div class="gb-tabs">

```kdl,ignore
chart-dashboard id="dashboard" bind="dashboard.value"
```

```java
import java.util.List;
import java.util.function.Consumer;

import dev.goldberry.bind.Bind;
import dev.goldberry.bind.Model;
import dev.goldberry.bind.Property;
import dev.goldberry.widgets.data.dashboard.ChartDashboard;
import dev.goldberry.widgets.data.dashboard.ChartDashboard.Entry;
import dev.goldberry.widgets.data.sparkline.Sparkline;

@Model
public final class DashboardModel {
    @Bind("dashboard.value")
    private final Property<ChartDashboard> value;

    public DashboardModel(Runnable add, Consumer<String> edit, Consumer<String> remove) {
        var uptime = new Entry("uptime", "Uptime", new Sparkline(List.of(98.0, 99.0, 97.0)));
        value = Property.of(new ChartDashboard(List.of(uptime), add, edit, remove));
    }

    public void show(ChartDashboard dashboard) {
        value.set(dashboard);
    }
}
```

</div>

Give `Widgets.inflater(icons, model)` the `DashboardModel` instance used by
your application. Call `show` with the updated cards and actions when the user
saves an edit. Use `new ChartDashboard(entries)` for a populated read-only
dashboard. A bound node can set the dashboard's `id` and add CSS classes with
`class`. Set other attributes on the dashboard value in Java. The markup node
has no child nodes. Without `bind=`, it shows the empty dashboard message.

```kdl
chart-dashboard id="empty-dashboard"
```

The CSS type is `chart-dashboard`. Style the card area with
`.chart-dashboard-cards` and individual cards with `.chart-dashboard-card`.
The header and title use `.chart-dashboard-header` and `.chart-dashboard-title`.
The three buttons use `.chart-dashboard-add`, `.chart-dashboard-edit`, and
`.chart-dashboard-remove`.

Tab and Shift+Tab move among the buttons and the focusable controls in each
chart. Enter or Space activates a focused button. The Edit and Remove buttons
include the card's title in their accessible names.

On Showcase's **Charts** screen, use the **Chart dashboard** card to add a
chart, edit its title or chart type, or remove it. In the editor, **Save**
applies the changes and **Cancel** closes it.

## `waterfall-chart`

A waterfall traces changes to a balance. Each bar starts at the preceding
balance and ends at the new balance. The chart starts at zero and appends a
**Total** bar from zero to the final balance. Use a single `series` with a
label and finite signed change for each point.

```kdl
waterfall-chart {
    series name="Budget" {
        point "Income" 120
        point "Staff" -48
        point "Fees" -12
        point "Refund" 9
    }
}
```

In Java, pass a `Series` and the ordered labels to `WaterfallChart`. Hover a
bar to read its change and running balance. With the chart focused, Left and
Right step through the bars, Home and End reach the first and last bars, and
Escape clears the reading. Set the chart's height in CSS when placing it on
its own.

## `bullet-chart`

A bullet chart compares one metric to a target. The scale shows three
performance bands. A bar gives the actual value and a marker gives the target.
The value, target, limits and thresholds also appear in text.

```kdl
bullet-chart "Review coverage (%)" actual=86 target=90 low=60 high=80
```

`min` and `max` default to `0` and `100`. The `low` and `high` cutoffs must
be strictly inside that range and in increasing order. The actual and target
may be at either end of the range. In Java, use
`new BulletChart("Review coverage (%)", 86, 90, 0, 100, 60, 80)`. The chart
exposes its readings as a figure and has no interactive keyboard controls.

## `state-timeline`

A state timeline shows named states over time on named lanes. Use the same
state name for the same category across lanes. The chart gives each named
state a palette slot. Lanes follow their first occurrence in the data, and
intervals in the same lane must be disjoint or meet at their endpoints.

```kdl
state-timeline zone="UTC" {
    state-interval "Queued" lane="Import" start="2026-12-01T09:00:00Z" end="2026-12-01T09:45:00Z"
    state-interval "Running" lane="Import" start="2026-12-01T09:45:00Z" end="2026-12-01T10:45:00Z"
    state-interval "Queued" lane="Publish" start="2026-12-01T09:15:00Z" end="2026-12-01T10:45:00Z"
}
```

In Java, pass `StateInterval` values to `StateTimeline`. `zone` controls clock
labels and defaults to `UTC`. Hover a bar or focus the chart and use Left and
Right to read its interval. Home and End move to the first and last
intervals, and Escape clears the reading. The chart sizes to its rows and the
theme's text size by default.

### `state-interval`

The argument is the state name. `lane` names its row, and `start` and `end`
are ISO-8601 instants. The end must be later than the start.

## `gantt-chart`

A Gantt chart shows scheduled tasks on a shared time axis with one row per
task. A task may report the fraction of work completed. Supply the
schedule and progress values from the application.

```kdl
gantt-chart zone="UTC" {
    gantt-task "Audit" start="2026-12-01T09:00:00Z" end="2026-12-01T10:00:00Z" progress=1
    gantt-task "Draft" start="2026-12-01T09:30:00Z" end="2026-12-01T11:30:00Z" progress=0.6
    gantt-task "Review" start="2026-12-01T11:00:00Z" end="2026-12-01T12:00:00Z"
}
```

In Java, pass `GanttTask` values to `GanttChart`. `zone` controls clock labels
and defaults to `UTC`. Hover a task or focus the chart and use Left and Right
to read it. Home and End move to the first and last tasks, and Escape clears
the reading. The chart sizes to its tasks and the theme's text size by default.

### `gantt-task`

The argument is the task title. `start` and `end` are ISO-8601 instants with
the end strictly later than the start. `progress`, when supplied, ranges
from `0` for no progress to `1` for complete.

| Widget | Chapter |
|---|---|
| [`bullet-chart`](charts.md#bullet-chart) | Charts |
| [`chart-dashboard`](charts.md#chart-dashboard) | Charts |
| [`gantt-chart`](charts.md#gantt-chart) | Charts |
| [`gantt-task`](charts.md#gantt-task) | Charts |
| [`state-interval`](charts.md#state-interval) | Charts |
| [`state-timeline`](charts.md#state-timeline) | Charts |
| [`waterfall-chart`](charts.md#waterfall-chart) | Charts |
