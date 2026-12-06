# Scientific plots

<p class="gb-lede">Plot paired measurements, distributions, and scalar fields with the optional Goldberry Plot module.</p>

| Plot | Use it to |
|---|---|
| [Scatter plot](#scatter-plot) | Compare paired measurements on two numeric axes |
| [Histogram](#histogram-plot) | Count observations in numeric intervals |
| [Heatmap](#heatmap-plot) | See how measurements vary across a regular grid |
| [Contour plot](#contour-plot) | Trace equal values through a sampled scalar field |
| [Box plot](#box-plot) | Compare the shape and spread of named samples |

<div class="gb-shot">
<img class="gb-light" src="images/screen-plots-light.webp" width="1360" height="1400" alt="Showcase displays thermistor samples, a particle diameter histogram and box plot, and heatmap and contour views of the same scan"><img class="gb-dark" src="images/screen-plots-dark.webp" width="1360" height="1400" alt="Showcase displays thermistor samples, a particle diameter histogram and box plot, and heatmap and contour views of the same scan">
<p>Showcase’s Plots screen.</p>
</div>

## Install the plot module

Add `dev.goldberry:goldberry-plot` to the application. On the module path,
declare `requires dev.goldberry.plot;`. The module supplies a catalogue
for KDL inflation and uses the toolkit's native renderer.

Add `PlotStyles.stylesheet()` from `dev.goldberry.plot.scatter` alongside the
other toolkit stylesheets. Each plot uses its KDL name as its CSS type.
Plots fill the available width and default to 240 logical pixels in height.
Set `name=` to give a figure an accessible name. Add units to `x-label` and
`y-label` where applicable, or supply an empty label to hide its title.

The application owns the measurements and supplies a new immutable plot
value when its data changes. In KDL, use `slot bind="model.plot"` to place a
plot supplied by the application's model.
[Binding a widget](../../book/src/components/collections.md#slot)

## Inspect, pan and zoom

Hover a mark or focus the plot and use Left and Right to walk its readings.
Home and End move to the first and last readings. Escape clears the current
reading. The semantics tree exposes the current reading even when the
visible text does not fit. Keyboard inspection brings the selected mark
into view when zoomed in.

Use Ctrl+wheel or pinch on a trackpad to zoom at the pointer. With a plot
focused, `+` and `-` zoom at the centre, Shift+arrow keys pan, and `0` fits the
data again. To pan with the pointer, press the primary button inside the
plot and drag after zooming in. Zoom is limited to 64 times the fitted
scale. The viewport stays within the fitted bounds. Changing the data
restores the fitted view and clears the reading.

## `scatter-plot`

Each measurement pair places a marker on independent linear axes. Numeric
spacing follows the supplied values. The titles default to X and Y. Hover
within eight logical pixels of a marker to read it, or use the keyboard to
visit points in input order. The markers use `--gb-chart-1`.

### Point input

<div class="gb-tabs">

```kdl
scatter-plot name="Resistance by temperature" x-label="Temperature (°C)" y-label="Resistance (Ω)" {
    scatter-point 10 101.8
    scatter-point 22 107.9
    scatter-point 25 109.2
    scatter-point 41 117.6
}
```

```java
import java.util.List;

import dev.goldberry.plot.scatter.ScatterPlot;
import dev.goldberry.plot.scatter.ScatterPoint;
import dev.goldberry.widget.attr.Attributes;

var plot = new ScatterPlot(List.of(
        new ScatterPoint(10, 101.8),
        new ScatterPoint(22, 107.9),
        new ScatterPoint(25, 109.2),
        new ScatterPoint(41, 117.6)))
        .withAxisLabels("Temperature (°C)", "Resistance (Ω)")
        .withAttributes(Attributes.NONE.name("Resistance by temperature"));
```

</div>

#### `scatter-point`

Give each `scatter-point` two finite numerical arguments, X followed by Y.
Points may share an X or Y coordinate.

## `histogram-plot`

A histogram counts finite measurements in bins of equal width over the
observed range. Each bin includes its lower bound. The final bin also
includes its upper bound. Tightly spaced boundaries can merge when they
round to the same value. A constant sample produces one bin.

The requested bin count defaults to 10 and accepts whole numbers from 1
through 256. The titles default to Value and Count. Inspect a bin to see
its bounds and count. Keyboard navigation follows ascending bin order.

<div class="gb-tabs">

```kdl
histogram-plot 1 4 5 5 8 bins=4 x-label="Latency (ms)" y-label="Count"
```

```java
import java.util.List;

import dev.goldberry.plot.histogram.HistogramPlot;

var plot = new HistogramPlot(List.of(1.0, 4.0, 5.0, 5.0, 8.0), 4)
        .withAxisLabels("Latency (ms)", "Count");
```

</div>

## `heatmap-plot`

A heatmap paints one cell per grid sample. The supplied coordinates give
cell centres and each cell extends half a step in each direction along
its axes. The continuous colour scale spans the smallest and largest
values. A constant grid uses the middle colour. Hover a cell or use the
keyboard to visit cells in row order. The reading identifies the value and
its cell centre in the semantics tree. The legend can round its endpoints
to six significant digits when they remain distinct. The cell reading
preserves the original value.

### Grid input

<div class="gb-tabs">

```kdl
heatmap-plot x-min=100 y-min=10 x-step=2 y-step=5 x-label="Wavelength (nm)" y-label="Position (mm)" {
    grid-row 0 1 2
    grid-row 1 2 3
    grid-row 2 3 4
}
```

```java
import java.util.List;

import dev.goldberry.plot.grid.NumericGrid;
import dev.goldberry.plot.heatmap.HeatmapPlot;

var grid = new NumericGrid(100, 10, 2, 5, List.of(
        List.of(0.0, 1.0, 2.0),
        List.of(1.0, 2.0, 3.0),
        List.of(2.0, 3.0, 4.0)));
var plot = new HeatmapPlot(grid).withAxisLabels("Wavelength (nm)", "Position (mm)");
```

</div>

#### `grid-row`

Heatmaps and contour plots use `grid-row` children with one finite scalar
argument per column. Give every row the same number of columns. Column zero
starts at `x-min` and row zero at `y-min`. Both default to zero. The
`x-step` and `y-step` spacings default to one and must be positive and
finite. Subsequent columns and rows advance by the corresponding step.
The axis titles default to X and Y.

## `contour-plot`

A contour plot draws lines through positions with the same interpolated
value. Use the same grid format as for a heatmap, with at least two rows
and columns in a populated grid. The samples are at grid intersections.
The plot interpolates crossings between adjacent samples and resolves
saddles using the bilinear surface in the cell.

Supply distinct finite levels as positional numbers. With a varying grid
and an empty level list, the plot uses the midpoint of the value range.
The colour scale follows the grid's value range. Hover a line segment to
read its level or use the keyboard to visit segments in the supplied level
order.

<div class="gb-tabs">

```kdl
contour-plot 1.5 2.5 x-min=100 y-min=10 x-step=2 y-step=5 x-label="Wavelength (nm)" y-label="Position (mm)" {
    grid-row 0 1 2
    grid-row 1 2 3
    grid-row 2 3 4
}
```

```java
import java.util.List;

import dev.goldberry.plot.contour.ContourPlot;
import dev.goldberry.plot.grid.NumericGrid;

var grid = new NumericGrid(100, 10, 2, 5, List.of(
        List.of(0.0, 1.0, 2.0),
        List.of(1.0, 2.0, 3.0),
        List.of(2.0, 3.0, 4.0)));
var plot = new ContourPlot(grid, List.of(1.5, 2.5)).withAxisLabels("Wavelength (nm)", "Position (mm)");
```

</div>

## `box-plot`

Each box shows the median and the middle half of a named sample. The
quartiles are medians of the sorted halves, with the overall median excluded
from both halves for odd sample sizes. The whiskers end at the furthest
observed values within 1.5 interquartile ranges of the relevant quartile.
Values beyond the whiskers appear individually as outliers. Inspect a
group to read its summary or an outlier to read its value.

### Grouped input

<div class="gb-tabs">

```kdl
box-plot x-label="Group" y-label="Recovery (s)" {
    box-series "Control" 2 3 4 5 6 7 28
    box-series "Trial" 4 6 7 8 10
}
```

```java
import java.util.List;

import dev.goldberry.plot.boxplot.BoxPlot;
import dev.goldberry.plot.boxplot.BoxSeries;

var plot = new BoxPlot(List.of(
        BoxSeries.of("Control", 2, 3, 4, 5, 6, 7, 28),
        BoxSeries.of("Trial", 4, 6, 7, 8, 10)))
        .withAxisLabels("Group", "Recovery (s)");
```

</div>

#### `box-series`

Give each `box-series` a nonblank group name followed by one or more finite
sample values. Groups appear in input order. The titles default to Group
and Value.

| Widget | Chapter |
|---|---|
| [`box-plot`](plots.md#box-plot) | Scientific plots |
| [`box-series`](plots.md#box-series) | Scientific plots |
| [`contour-plot`](plots.md#contour-plot) | Scientific plots |
| [`grid-row`](plots.md#grid-row) | Scientific plots |
| [`heatmap-plot`](plots.md#heatmap-plot) | Scientific plots |
| [`histogram-plot`](plots.md#histogram-plot) | Scientific plots |
| [`scatter-plot`](plots.md#scatter-plot) | Scientific plots |
| [`scatter-point`](plots.md#scatter-point) | Scientific plots |
