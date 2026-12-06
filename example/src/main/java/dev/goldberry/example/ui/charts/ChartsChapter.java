package dev.goldberry.example.ui.charts;

import java.util.ArrayList;
import java.util.List;

import dev.goldberry.example.docs.DocLink;
import dev.goldberry.example.ui.gallery.GalleryContext;
import dev.goldberry.example.ui.gallery.cards.Wall;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;

/// The **Charts** screen shows the chart types, the dashboard and examples of
/// line chart options.
///
/// The line chart written with `series` and `point` nodes is a document,
/// `charts-markup.kdl`, because that is the form the guide shows those nodes in.
/// The rest is Java, because the data a chart draws in an application comes from
/// a model.
///
/// Read more: [Charts](https://goldberry.dev/docs/components/charts.html).
///
/// @param context what the screen is built from
public record ChartsChapter(GalleryContext context) implements Widget.Stateless {

    /// The chapter this screen mirrors.
    static final DocLink CHAPTER = DocLink.page("components/charts");

    @Override
    public Widget build(BuildContext buildContext) {
        var cards = new ArrayList<Widget>();
        cards.add(new SharedCrosshair());
        cards.addAll(context.documents().wall("charts-markup.kdl").children());
        cards.add(ChartCards.watch());
        cards.add(ChartCards.dropouts());
        cards.add(ChartCards.sightings());
        cards.add(ChartCards.provisions());
        cards.add(ChartCards.packs());
        cards.add(ChartCards.sparklines());
        cards.add(ChartCards.notHere());
        cards.add(new DashboardCard());
        cards.addAll(ComparisonCards.cards());
        return Wall.of(
                "charts",
                "Charts",
                "Compare values, follow changes over time, and build a dashboard from any chart on this screen.",
                CHAPTER,
                List.copyOf(cards));
    }
}
