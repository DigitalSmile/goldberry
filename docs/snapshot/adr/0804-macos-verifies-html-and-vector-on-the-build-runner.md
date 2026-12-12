# ADR-0804: macOS verifies HTML and Vector on the build runner

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** [CI matrix](../../verification.md#ci-matrix)

## Context

An Apple Silicon runner can finish building a library while a separate
verification job waits for another runner. If GitHub cannot assign that
second runner, the whole snapshot stops before publication. Neither HTML
nor Vector needs a different macOS environment for the Java checks.

## Decision

For each of HTML and Vector, keep the macOS build runner through the
classifier check. Upload the installed files, download the same artifact
into the verification directory and use the same JDK 25 checks as Linux
and Windows. A rerun can replace the macOS artifact from a failed attempt.
Keep all four targets mandatory for publication.

## Alternatives considered

Step retries cannot help a job that never starts. Testing the install
directory directly would skip the handoff through the artifact service.
Combining the Linux jobs would also move the Java checks into the
manylinux build containers.

## Consequences

Snapshot requests two fewer Apple Silicon runners. The initial jobs
still need capacity. A failed macOS check requires rebuilding that
library on retry. Linux and Windows verification jobs wait for the
native matrix, which now includes macOS verification.
