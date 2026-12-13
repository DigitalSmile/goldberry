# ADR-0797: Gradle handles dependency download retries

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0357 and ADR-0560

## Context

A CI runner can restore a Gradle cache and still need artifacts from Maven
Central. Several runners resolving dependencies at once can encounter
HTTP 429 before any tests start.

## Decision

Allow four dependency download attempts with an initial backoff of 15
seconds in each build root's `gradle.properties`. Gradle waits 15, 30
and 60 seconds between attempts. The last wait lets a repository recover
for a full minute after three consecutive rate limits. The toolkit,
standalone build logic and counter fixture can each start a Gradle invocation.
TestKit copies the counter's properties with its settings script.

Declare the jqwik API for test compilation and its engine at test runtime
so the build fetches only the modules it uses.

## Alternatives considered

Per-command flags leave new workflows and local builds uncovered.
Repeating a whole Gradle invocation can rerun failed tests and hide the
original failure. A cache alone cannot cover a missing artifact.

## Consequences

Persistent throttling still fails the job after up to 105 seconds of
backoff per download. A permission denial fails immediately. Both
settings are internal to Gradle. Check their behavior with a throttled
local repository when updating the wrapper.
