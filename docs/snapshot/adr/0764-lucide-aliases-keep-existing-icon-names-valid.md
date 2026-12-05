# ADR-0764: Lucide aliases keep existing icon names valid

- **Status:** Accepted
- **Date:** 2026-12-05

## Context

Goldberry publishes Lucide names through Java and KDL. Lucide 1.88.0 moves
some SVGs to new names and records their former names as aliases. Each
published name needs a path after the upgrade. The Showcase also needs
Lucide's category names, including categories inherited from another icon.

## Decision

Read Lucide's aliases from the pinned release archive. Resolve each alias to
its canonical icon's compiled outline. Use the canonical icon names and
their resolved categories to build the Showcase sheet.

## Alternatives considered

A local rename table would duplicate release metadata and require review on
every pin change. A tile for each alias would repeat the same icon throughout
the catalogue.

## Consequences

Existing names resolve in Java and KDL, including `bold` and `circle-alert`.
The Showcase presents the upstream canonical names once per category.
The asset preparation tests cover alias resolution and category inheritance.
