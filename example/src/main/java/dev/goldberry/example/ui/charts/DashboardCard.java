package dev.goldberry.example.ui.charts;

import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

import org.jspecify.annotations.Nullable;

import dev.goldberry.example.ui.gallery.cards.ShowcaseCard;
import dev.goldberry.render.event.EventLoop.Timer;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.controls.radio.Radio;
import dev.goldberry.widgets.controls.radio.RadioGroup;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.core.Row;
import dev.goldberry.widgets.data.Series;
import dev.goldberry.widgets.data.areachart.AreaChart;
import dev.goldberry.widgets.data.barchart.BarChart;
import dev.goldberry.widgets.data.dashboard.ChartDashboard;
import dev.goldberry.widgets.data.donutchart.DonutChart;
import dev.goldberry.widgets.data.linechart.LineChart;
import dev.goldberry.widgets.data.sparkline.Sparkline;
import dev.goldberry.widgets.form.field.Field;
import dev.goldberry.widgets.form.textinput.TextInput;
import dev.goldberry.widgets.text.Text;

/// A window-local dashboard. The editor drafts a title and a chart type, and
/// only Save changes the dashboard entries.
record DashboardCard() implements Widget.Stateful {

    static final String ID = "chart-dashboard-card";
    static final String DASHBOARD_ID = "showcase-chart-dashboard";
    static final String TITLE_ID = "dashboard-title";

    private static final ShowcaseCard CARD = new ShowcaseCard(
            ID,
            "Chart dashboard",
            "Add a chart, give it a title and type, or edit and remove an existing chart.",
            ChartsChapter.CHAPTER);

    @Override
    public State<?> createState() {
        return new DashboardState();
    }

    private enum Type {
        LINE("Line"),
        BAR("Grouped bar"),
        AREA("Stacked area"),
        DONUT("Donut"),
        SPARKLINE("Sparkline"),
        WATERFALL("Waterfall"),
        BULLET("Bullet"),
        STATE_TIMELINE("State timeline"),
        GANTT("Gantt");

        private final String label;

        Type(String label) {
            this.label = label;
        }

        private Radio option() {
            return new Radio(name(), label).withAttributes(Attributes.NONE.id("dashboard-type-" + name()));
        }

        private Widget sample() {
            return switch (this) {
                case LINE -> new LineChart(List.of(new Series("Leagues", March.LEAGUES)), March.DAYS, Attributes.NONE);
                case BAR ->
                    new BarChart(List.of(new Series("Hours of rest", March.RESTS)), March.DAYS, Attributes.NONE);
                case AREA ->
                    new AreaChart(
                            List.of(new Series("Lembas", March.LEMBAS), new Series("Dried meat", March.DRIED_MEAT)),
                            March.DAYS,
                            Attributes.NONE);
                case DONUT ->
                    new DonutChart(
                            List.of(Series.of("Lembas", 62), Series.of("Dried meat", 24), Series.of("Nothing", 14)));
                case SPARKLINE -> new Sparkline(March.SAFE, true, true, Attributes.NONE);
                case WATERFALL -> ComparisonCards.waterfall();
                case BULLET -> ComparisonCards.bullet();
                case STATE_TIMELINE -> ComparisonCards.states();
                case GANTT -> ComparisonCards.gantt();
            };
        }
    }

    private record Chart(String id, String title, Type type) {

        private ChartDashboard.Entry entry() {
            return new ChartDashboard.Entry(id, title, type.sample());
        }
    }

    private static final class DashboardState extends State<DashboardCard> {

        private final LinkedHashMap<String, Chart> charts = new LinkedHashMap<>();
        private int nextId = 1;
        private @Nullable Chart draft;
        private boolean focusTitle;
        private @Nullable Timer focusing;

        private DashboardState() {
            var initial = newChart("Distance travelled");
            charts.put(initial.id(), initial);
        }

        @Override
        public Widget build(BuildContext context) {
            var entries = charts.values().stream().map(Chart::entry).toList();
            var attributes = Attributes.NONE.id(DASHBOARD_ID);
            var current = draft;
            if (current == null) {
                return CARD.of(
                        new ChartDashboard(entries, this::add, this::edit, this::remove).withAttributes(attributes));
            }
            if (focusTitle) {
                focusTitle = false;
                // The title field is mounted after this build returns.
                focusing = context.host()
                        .map(host -> host.after(Duration.ZERO, () -> host.focus(TITLE_ID, true)))
                        .orElse(null);
            }
            return CARD.of(editor(current), new ChartDashboard(entries).withAttributes(attributes));
        }

        @Override
        protected void dispose() {
            if (focusing != null) {
                focusing.cancel();
            }
        }

        private Chart newChart(String title) {
            return new Chart("dashboard-chart-" + nextId++, title, Type.LINE);
        }

        private void add() {
            setState(() -> open(newChart("")));
        }

        private void edit(String id) {
            var chart = charts.get(id);
            if (chart != null) {
                setState(() -> open(chart));
            }
        }

        private void open(Chart chart) {
            draft = chart;
            focusTitle = true;
        }

        private void remove(String id) {
            setState(() -> charts.remove(id));
        }

        private Widget editor(Chart current) {
            var title = charts.containsKey(current.id()) ? "Edit chart" : "Add chart";
            return new Column(
                    List.of(
                            new Text(title),
                            new Field("Title", new TextInput(current.title(), this::changeTitle).id(TITLE_ID))
                                    .required(true),
                            new Text("Chart type"),
                            new RadioGroup(
                                            current.type().name(),
                                            value -> changeType(Type.valueOf(value)),
                                            Arrays.stream(Type.values())
                                                    .map(Type::option)
                                                    .toArray(Radio[]::new))
                                    .withAttributes(Attributes.NONE.name("Chart type")),
                            new Row(
                                    List.of(
                                            new Button("Cancel", this::cancel).id("dashboard-cancel"),
                                            new Button("Save", this::save)
                                                    .withAttributes(Attributes.NONE
                                                            .id("dashboard-save")
                                                            .classes("primary"))
                                                    .disabled(current.title().isBlank())),
                                    Attributes.NONE.classes("toolbar"))),
                    Attributes.NONE.id("dashboard-editor"));
        }

        private void changeTitle(String title) {
            var current = draft;
            if (current != null) {
                setState(() -> draft = new Chart(current.id(), title, current.type()));
            }
        }

        private void changeType(Type type) {
            var current = draft;
            if (current != null) {
                setState(() -> draft = new Chart(current.id(), current.title(), type));
            }
        }

        private void save() {
            if (draft instanceof Chart(var id, var title, var type) && !title.isBlank()) {
                setState(() -> {
                    charts.put(id, new Chart(id, title.strip(), type));
                    draft = null;
                });
            }
        }

        private void cancel() {
            setState(() -> draft = null);
        }
    }
}
