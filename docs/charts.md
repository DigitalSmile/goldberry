# Goldberry — Charts

`goldberry-widgets` provides dashboard charts and a customizable dashboard.
This note records the series palette and the design boundary for chart work.
[Chart guide](../book/src/components/charts.md)

## 1. Drawing and interaction

The charts share the canvas and text pipeline, ticks, scales, geometry and
downsampling. The crosshair and readout paint in the chart. The interactive
legend uses ordinary widgets, so it participates in layout and pointer dispatch.
[Canvas](../book/src/components/drawing.md#canvas),
[Chart interactions](../book/src/components/charts.md#what-the-five-share)

## 2. The series palette, derived and validated

The series colours use hue angles derived from Nord. The frost hues are
close together, so the chart palette spaces them for series identity.
[Palette checks and results](verification.md#chart-palette)

### 2.1 What ships instead

Eight slots, each **re-stepped from a Nord hue angle** to a fixed lightness and a
chroma that clears the floor, so a series still reads as Nord and can also do the
job. Light and dark are separate steps from the same angles, not a flip.

| Slot | Hue | Light (on `--gb-surface` `#ffffff`) | Dark (on `#3b4252`) |
|---|---|---|---|
| 1 | `nord14` green | `#679732` | `#73a340` |
| 2 | `nord15` purple | `#b663aa` | `#c46fb7` |
| 3 | `nord13` yellow | `#aa7e05` | `#b88a07` |
| 4 | `nord10` blue | `#4488d8` | `#5094e5` |
| 5 | `nord11` red | `#cc5e6a` | `#da6a76` |
| 6 | `nord8` cyan | `#0796b2` | `#02a3c1` |
| 7 | `nord12` orange | `#cb6443` | `#d9704f` |
| 8 | `nord7` teal | `#0d9999` | `#06a7a7` |

Light steps at OKLCH L 0.62, dark at L 0.66, both at C 0.14 clipped into gamut.
The palette order maximises the worst adjacent pair in both themes.

Slots follow input series order. The current theme provides eight slots, and
series beyond eight reuse slot eight. Hiding a series keeps the other colours
assigned to their original slots. A donut accepts three to eight slices. Semantic
threshold colours follow the theme's danger, warning, success and info tokens.
[Palette contract](../book/src/components/charts.md#what-the-five-share),
[Donut chart](../book/src/components/charts.md#donut-chart)

## 3. Dashboard chart scope

The original plot widgets cover line, grouped bar, stacked area, donut and sparkline.
Series data and refresh policy stay with the application. The chart chooses
ticks, paints the palette and legends, and handles pointer and keyboard
navigation. Colours are assigned through CSS palette tokens. Independent
scales belong in separate charts or series indexed to a common base.
[Chart limits](../book/src/components/charts.md#what-is-not-a-chart-here)

`chart-dashboard` composes application-supplied chart widgets into ordered
cards. The app builds the chart data and publishes new dashboard values when
the user adds, edits or removes a card. It also owns editing and persistence.
[Dashboard guide draft](snapshot/charts.md#chart-dashboard) ·
[Dashboard verification](verification.md#chart-dashboard)

### Comparison and schedule charts

The snapshot adds four types to the dashboard and the Charts Showcase.

| Widget | Dashboard use |
|---|---|
| `state-timeline` | Show when services, devices or jobs changed state. |
| `waterfall-chart` | Show how positive and negative changes produced a total. |
| `bullet-chart` | Compare an actual value to a target and performance bands. |
| `gantt-chart` | Show scheduled work and progress on overlapping tasks. |

[Guide draft](snapshot/charts.md#waterfall-chart) ·
[Verification](verification.md#comparison-and-schedule-charts)

## 4. Scientific plotting

`goldberry-plot` provides scatter plots, histograms, heatmaps, contour plots
and box plots. It shares the chart scales, ticks and paint machinery.
The plots offer inspection, pan and zoom.
[Scientific plots guide draft](snapshot/plots.md) ·
[Scientific plotting scope](content-widgets.md#4-scientific-plotting)
