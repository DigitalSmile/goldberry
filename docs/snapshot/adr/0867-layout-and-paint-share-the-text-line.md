# ADR-0867: Layout and paint share the text line

- **Status:** Accepted
- **Date:** 2026-12-29
- **Related:** [Control states](0866-stock-controls-preserve-independent-state-cues.md)
- **Revises:** the deferred baseline binding in [ADR-0029](../../../book/src/adr/0029-yogas-node-api-and-who-owns-a-node.md) and the padding convention in [ADR-0281](../../../book/src/adr/0281-a-canvas-hears-what-it-draws-on.md)

## Context

A centred box can contain a line that paints off centre. A row of a
number and a smaller unit needs their text baselines to agree. A row of
independent controls needs the controls centred, with room for the text
and its accents. Both cases exposed differences between the height CSS
requested, the size Yoga measured and the coordinates used to draw glyphs.
Percentage padding could even change the number of lines between layout
and paint.

## Decision

Resolve font size and CSS line height at the user's text scale. Include
line height in the font book key used by the renderer. The paragraph
cache already distinguishes fonts by identity. Share the face, and split
the difference between the requested and natural line heights equally
above and below the glyphs. The default line height follows font size
with a 4/3 ratio. Direct font lookup retains natural metrics.

Supply Yoga with the first line's baseline including the top border and
padding when a row needs baseline alignment. The measure and baseline
callbacks have one lifetime. Use layout's resolved padding for painting
and pointer coordinates, including after a resize. A percentage on any
edge depends on the containing block's width.

Keep the density height as the starting size of a control. Leave room for
the line and its insets. Choice labels can wrap and grow. A single-line
action clips content that cannot fit even an ellipsis. A multiline action
keeps its icon beside the text when there is spare room. An editor uses
the value's shaped text for drawing, selection, scrolling and composition.

## Alternatives considered

A fixed offset aligns one family and size. It misses as soon as the text
scale changes. Recentring each word from its painted pixels would move the
baseline when a value changes from a digit to a word with descenders.
A widget-specific statistic adjustment would leave other baseline rows
without a baseline.

## Consequences

Multi-line content, compact controls and percentage-padded boxes can
change size. Theme authors should specify line height with large changes
in font size. The desktop library exports `YGNodeSetBaselineFunc`.
Older builds can still load but retain Yoga's fallback alignment. Use
matching desktop classifiers to obtain measured baselines.

[Verification](../../verification.md#text-alignment)
