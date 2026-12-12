/// Frame preparation and presentation shared inside Core.
///
/// [FrameSequence] runs the steps before a window or offscreen render paints.
/// [DragGhost] draws the drag preview and [GpuLayers] retains placements
/// outside the damage of a partial repaint.
///
/// This package is internal to Core. Applications can drive a frame through
/// [Offscreen][dev.goldberry.offscreen.Offscreen].
///
/// `@NullMarked`, which puts this package under NullAway.
///
/// Read more: [What a frame costs](https://goldberry.dev/docs/performance/index.html#the-frame-loop).
@NullMarked
package dev.goldberry.frame;

import org.jspecify.annotations.NullMarked;
