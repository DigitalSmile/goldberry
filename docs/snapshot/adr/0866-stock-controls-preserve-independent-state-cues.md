# ADR-0866: Stock controls preserve independent state cues

- **Status:** Accepted
- **Date:** 2026-12-29
- **Related:** [Theme review](../../goldberry-default-theme-design-review.md) · [Design system](../../design-system.md)

## Context

On a raised dark surface a neutral button shared its parent's fill. In a
tree, hovering the row replaced the fill under a checked mark. A status
chip could lose its selection, while a selected time cell could hide the
active wheel. Tests of isolated tokens passed. At larger text sizes, a
fixed height could also hide ink even when no layout overrun was reported.

## Decision

Keep Nord, Inter and JetBrains Mono. Give filled controls a surface shared
across the two densities. Pick standalone ink, indicator strokes and text
on solid fills for the background on which each is drawn. Keep the fill and
its foreground paired through feedback. Express independent state with
separate cues. For example, a chip keeps its status colour and gains a
selection edge, and the time wheel adds a contrasting inner ring to the
active value. A chart can dim the hidden series swatch while its command
stays legible. Reserve elevation for overlap and interactive lift.
Showcase examples use the stock card fill, border and padding so adjacent
examples remain distinct even with their notes hidden.

Keep single-line actions compact and pass computed flow to their labels.
Authors can opt into wrapping and intrinsic height. Size edits from the
resolved line and insets, and align horizontal captions to the first value.
Check both sides of a centred child for overflow. Exempt deliberate
decoration and clipping where their structure is known.

Keep column keys for data and reconciliation. A table owns its public ID,
uses it to qualify row focus names, and exposes header IDs only by request.
Dialog roles determine ordering and cancellation. Emphasis and the Enter
default are separate choices. Preserve the short constructors' defaults.

## Alternatives considered

Changing one global accent cannot make both pale and dark foregrounds
legible on it. Higher-specificity fixes in individual examples leave other
applications exposed. Scaling the entire interface for enlarged text would
also enlarge unrelated padding, borders and icons. Making every dialog's
most prominent action the default would give a destructive command an
implicit keyboard shortcut.

## Consequences

Applications with custom themes should check the new aliases and resolved
state combinations. Column selectors and Java record patterns may need
migration. Applications must leave vertical room for enlarged fields and
wrapping buttons. Changing a theme requires rendered checks of stock
children on their actual surfaces as well as visual review of working
screens. [Verification](../../verification.md#default-theme-acceptance)
