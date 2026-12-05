# ADR-0771: Java packages follow implementation responsibilities

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** [Layer map](../../ARCHITECTURE.md#2-layer-map)

## Context

Several packages mixed entry points with whole groups of supporting classes.
Reviewing a change to a binding table, widget part or decoder meant looking
through unrelated implementation files. Some large packages also contain
published types or share package-private access to a lifetime owner.

## Decision

Split supporting types along their existing responsibilities, aiming for five
to eight top-level types per package. Keep published entry points under their
established names, and keep tightly coupled state with its owner when a package
split would expose implementation details. Use qualified exports for toolkit
dependencies and keep other implementation packages internal. Move focused
tests alongside their subjects. Update resource owners, service registration,
weaver discovery and native-image metadata where a Java name changes.

## Consequences

Composition and rendering helpers, platform bindings, decoder internals and
Showcase screens have smaller packages that indicate where new code belongs.
Some public API families and ownership groups can exceed the target. A
package move requires compilation and tests on the module path when it affects
exports, services or resources.
