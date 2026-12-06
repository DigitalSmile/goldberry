package dev.goldberry.plot.view;

import java.util.List;

/// The data bounds, marks in paint order, and readings in navigation order.
public record PlotData(double minX, double maxX, double minY, double maxY, List<Mark> marks, List<Sample> samples) {

    private static final PlotData EMPTY = new PlotData(0, 0, 0, 0, List.of(), List.of());

    /// Snapshots the input lists.
    public PlotData {
        marks = List.copyOf(marks);
        samples = List.copyOf(samples);
    }

    /// An empty plot with a no-data message.
    public static PlotData empty() {
        return EMPTY;
    }

    boolean isEmpty() {
        return equals(EMPTY);
    }
}
