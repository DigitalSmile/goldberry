# ADR-0758: Optional libraries share a Gradle parent

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to** the [optional module dependency map](../../ARCHITECTURE.md#optional-modules)

## Context

The source tree put required and opt-in projects side by side. The
published artifacts already let applications pick individual capabilities.
Camera uses media's picture source, and media can use GPU presentation
when the GPU module is resolved. Those dependency scopes matter to
applications that install only a few of the libraries.

## Decision

Put camera, emoji, GPU, HTML, media, microphone, spelling and vector under
the `optional/` directory and the `:optional` Gradle parent. Each child
keeps its own build, JPMS descriptor and Maven publication. The parent
groups the projects in the source build. The publication registry supplies
the child project paths and Maven artifact IDs to the BOM and toolkit.

## Alternatives considered

A flat Gradle graph could point each existing project at a nested directory.
That would group files on disk while leaving the optional projects dispersed
in the task and IDE project trees. One combined artifact would make
downstream applications carry unrelated code, resources and dependencies
whenever they opt into a single capability.

## Consequences

Contributors use paths such as `:optional:media:testWithoutGpu`.
Automation and repository tests discover sources and native artifacts
at their nested locations. Applications continue to select the same
Maven coordinates, JPMS modules and native classifiers.
