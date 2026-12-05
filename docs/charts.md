# Goldberry — Charts

The five dashboard charts ship in `goldberry-widgets`. The user guide covers
their nodes, models, interaction and styling. This note records the series
palette and the design boundary for chart work.
[Chart guide](../book/src/components/charts.md)

## 1. Drawing and interaction

The charts share the canvas and text pipeline, ticks, scales, geometry and
downsampling. The crosshair and readout paint in the chart. The interactive
legend uses ordinary widgets, so it participates in layout and pointer dispatch.
[Canvas](../book/src/components/drawing.md#canvas),
[Chart interactions](../book/src/components/charts.md#what-the-five-share)

## 2. The series palette, derived and validated

The series colours use hue angles derived from Nord. The raw aurora and frost
hues fail the palette tests for distinct series.

| Check | Nord's nine hues, used literally |
|---|---|
| Lightness band | **FAIL** — `nord13` at L 0.855, `nord8` at 0.775 |
| Chroma floor | **FAIL** — six of eight below C 0.10; they read as gray and stop doing identity work |
| CVD separation | WARN — `nord14`↔`nord13` ΔE 6.5 under protanopia |
| Normal-vision floor | **FAIL** — `nord9`↔`nord8` ΔE 8.5; two frost blues 5° apart in hue |
| Contrast vs surface | WARN — six of eight below 3:1 on white |

Five of six checks fail. The reason is visible in one line of measurement: Nord's
frost family spans **23° of hue** across its four members, and `nord9`/`nord10`
are 5° apart — the same hue at two lightnesses, which is an elevation ramp rather
than two identities.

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
**All six checks pass in both modes**: worst adjacent CVD ΔE 12.4 (protanopia),
worst normal-vision ΔE 21.9, every slot ≥ 3:1 on its surface.

**The order is the safety mechanism, and it was searched rather than chosen.** All
40 320 orderings were scored against the validator in both modes; the sequence
above is the one maximising the worst adjacent pair. Ordering by hue wheel or by
Nord's own numbering both collapse — `nord12` orange beside `nord14` green is
ΔE 0.8 under deuteranopia, which is two series a reader cannot tell apart.

Slots follow input series order. The current theme provides eight slots, and
series beyond eight reuse slot eight. Hiding a series keeps the other colours
assigned to their original slots. A donut accepts three to eight slices. Under
a custom theme, check adjacent slots in light and dark modes. Semantic
threshold colours follow the theme's danger, warning, success and info tokens.
[Palette contract](../book/src/components/charts.md#what-the-five-share),
[Donut chart](../book/src/components/charts.md#donut-chart)

## 3. Dashboard chart scope

The five widgets cover line, grouped bar, stacked area, donut and sparkline.
Series data and refresh policy stay with the application. The chart chooses
ticks, paints the palette and legends, and handles pointer and keyboard
navigation. Colours are assigned through CSS palette tokens. Independent
scales belong in separate charts or series indexed to a common base.
[Chart limits](../book/src/components/charts.md#what-is-not-a-chart-here)

## 4. Scientific plotting

The axis, scale and canvas code can support a separate scientific plotting
design. Histogram, heatmap, scatter and pan and zoom are proposed there.
[Content module plans](content-widgets.md#4-scientific-plotting)
