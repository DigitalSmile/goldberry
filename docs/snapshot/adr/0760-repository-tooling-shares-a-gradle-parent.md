# ADR-0760: Repository tooling shares a Gradle parent

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to** the [tooling map](../../ARCHITECTURE.md#distribution-and-assets)

## Context

The asset compiler, publication projects, convention plugins, analysis
configuration and contributor scripts all support the repository build.
They had separate top-level directories. Each has a separate role in
Gradle. The BOM publishes a Java platform, the umbrella publishes the
toolkit dependency graph, and core consumes the asset compiler while
preparing resources.

## Decision

Put these files under `tooling/`. The `:tooling` Gradle parent holds
`:tooling:assets`, `:tooling:bom`, and `:tooling:toolkit`. Gradle loads
`tooling/build-logic` as the `:build-logic` included build during plugin
management. The analysis configuration and scripts live in
`tooling/config/` and `tooling/tools/`.

## Alternatives considered

A single Gradle project would need custom publication components for the
Java platform and library. It would also need an isolated asset-tool
variant, because the toolkit depends on core and core needs the compiler
to produce its resources. Grouping the existing projects keeps those
dependencies and their tasks explicit.

## Consequences

Use the `:tooling:` prefix when invoking a task on assets, BOM or toolkit.
Repository checks still run with `./gradlew :build-logic:test`. The
published coordinates remain `dev.goldberry:goldberry-bom` and
`dev.goldberry:goldberry`. Build conventions, CI and scripts use the
tooling directories when locating inputs.
