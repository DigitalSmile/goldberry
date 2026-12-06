package dev.goldberry.example.ui.charts;

import java.time.Instant;
import java.util.List;

import dev.goldberry.example.ui.gallery.cards.ShowcaseCard;
import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.data.Series;
import dev.goldberry.widgets.data.bulletchart.BulletChart;
import dev.goldberry.widgets.data.ganttchart.GanttChart;
import dev.goldberry.widgets.data.ganttchart.GanttTask;
import dev.goldberry.widgets.data.statetimeline.StateInterval;
import dev.goldberry.widgets.data.statetimeline.StateTimeline;
import dev.goldberry.widgets.data.waterfallchart.WaterfallChart;

final class ComparisonCards {

    private ComparisonCards() {}

    static List<Widget> cards() {
        return List.of(
                new ShowcaseCard(
                                "waterfall-chart-card",
                                "Waterfall chart",
                                "Follow each contribution from the previous balance to the final total.",
                                ChartsChapter.CHAPTER)
                        .of(waterfall()),
                new ShowcaseCard(
                                "bullet-chart-card",
                                "Bullet chart",
                                "Compare review coverage to its target and performance bands.",
                                ChartsChapter.CHAPTER)
                        .of(bullet()),
                new ShowcaseCard(
                                "state-timeline-card",
                                "State timeline",
                                "Read when each job queued and ran on the same clock.",
                                ChartsChapter.CHAPTER)
                        .of(states()),
                new ShowcaseCard(
                                "gantt-chart-card",
                                "Gantt chart",
                                "See which tasks overlap and how much of each task is complete.",
                                ChartsChapter.CHAPTER)
                        .of(gantt()));
    }

    static WaterfallChart waterfall() {
        return new WaterfallChart(Series.of("Budget", 120, -48, -12, 9), List.of("Income", "Staff", "Fees", "Refund"));
    }

    static BulletChart bullet() {
        return new BulletChart("Review coverage (%)", 86, 90, 0, 100, 60, 80);
    }

    static StateTimeline states() {
        return new StateTimeline(List.of(
                new StateInterval("Import", "Queued", at("09:00"), at("09:45")),
                new StateInterval("Import", "Running", at("09:45"), at("10:45")),
                new StateInterval("Publish", "Queued", at("09:15"), at("10:45")),
                new StateInterval("Publish", "Running", at("10:45"), at("11:45"))));
    }

    static GanttChart gantt() {
        return new GanttChart(List.of(
                new GanttTask("Audit", at("09:00"), at("10:00"), 1),
                new GanttTask("Draft", at("09:30"), at("11:30"), 0.6),
                new GanttTask("Review", at("11:00"), at("12:00"))));
    }

    private static Instant at(String time) {
        return Instant.parse("2026-12-01T" + time + ":00Z");
    }
}
