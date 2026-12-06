# ADR-0780: Dashboard changes belong to the application

- **Status:** Accepted
- **Date:** 2026-12-06
- **Relates to:** [Charts](../../../book/src/components/charts.md) · [Verification](../../verification.md#chart-dashboard)

## Context

An editable dashboard needs to show user-selected charts and keep targeting
the same card when its title, contents or position changes. Applications
already own the data and the meaning of each chart. They also choose which
chart types users can select, how editors work and where preferences are saved.

## Decision

Compose existing widgets in ordered, titled cards with unique application IDs.
The dashboard exposes optional actions for add, edit and remove. Edit and
remove send the target ID to the application. Render the next snapshot when
the application supplies a new dashboard value through Java or a typed markup
binding. Use toolkit controls so actions participate in keyboard traversal
and expose their names to the semantics tree.

## Consequences

One composition supports read-only and editable dashboards. A dashboard can
accept an application's chart widgets and editor without sharing their data
model. Applications supply their own editor and persistence, and preserve a
card's ID across edits.
