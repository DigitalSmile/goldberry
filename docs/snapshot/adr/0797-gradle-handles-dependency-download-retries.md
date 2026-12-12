# ADR-0797: Gradle handles dependency download retries

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0357 and ADR-0560

## Context

A CI runner can restore a Gradle cache and still need artifacts from Maven
Central. Several runners resolving dependencies at once can encounter
HTTP 429 before any tests start.

## Decision

Set the initial backoff for Gradle's existing dependency retries to 15
seconds in each build root's `gradle.properties`. The toolkit, standalone
build logic and counter fixture can each start a Gradle invocation.
TestKit copies the counter's properties with its settings script.

Declare the jqwik API for test compilation and its engine at test runtime
so the build fetches only the modules it uses.

## Alternatives considered

Per-command flags leave new workflows and local builds uncovered.
Repeating a whole Gradle invocation can rerun failed tests and hide the
original failure. A cache alone cannot cover a missing artifact.

## Consequences

Persistent repository failures still fail the job. The backoff setting is
internal to Gradle. Check its behavior with a throttled local repository
when updating the wrapper.
