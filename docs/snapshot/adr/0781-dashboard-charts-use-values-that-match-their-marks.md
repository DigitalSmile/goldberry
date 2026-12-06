# ADR-0781: Dashboard charts use values that match their marks

- **Status:** Accepted
- **Date:** 2026-12-06
- **Relates to:** [Charts](../../../book/src/components/charts.md) · [Verification](../../verification.md#comparison-and-schedule-charts)

## Context

Applications need to explain changes to a balance, compare a metric to a
target, and show states and tasks over time. Each view makes different
claims about its data. A contribution changes a running balance. A bullet
chart compares one value with a target on a declared scale. A state interval
or task has two time endpoints, and a task may report its progress.

## Decision

Give each chart a model that expresses those claims directly. The waterfall
accepts ordered signed changes and computes the resulting balances and final
total. The bullet chart accepts an actual reading, a target and two cutoffs on
an explicit range. State timelines and Gantt charts share time layout and
interaction, with named lanes for states and individual rows for tasks. The
application supplies the intervals, schedule and progress as chart values.

## Consequences

Applications can place these charts in the same dashboard and update them
through the same model flow. Marks and readouts stay tied to the same values.
Project scheduling and persistence belong to the application.
