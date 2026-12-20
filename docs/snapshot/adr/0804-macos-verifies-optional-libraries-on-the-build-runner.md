# ADR-0804: macOS verifies optional libraries on the build runner

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** [CI matrix](../../verification.md#ci-matrix)

## Context

An Apple Silicon runner can finish building a library while a separate
verification job waits for another runner. If GitHub cannot assign that
second runner, the whole snapshot stops before publication. HTML, Media
and Vector can run the Java checks on the same macOS image used to build
their libraries.

## Decision

For each of HTML, Media and Vector, keep the macOS build runner through the
classifier check. Upload the installed files, download the same artifact
into the verification directory and use the same JDK 25 checks as Linux
and Windows. Media still requires the system decoders. A rerun can
replace the macOS artifacts from a failed attempt.
Keep all four targets mandatory for publication.

During publication, run all three optional builds on the desktop Mac
after the desktop and GPU checks. Each library keeps its own artifact
name, upload, download and verification. Standalone builds, including
Showcase dependencies, use the same action on their own runners.

Download by the ID returned by the upload. GitHub can list an artifact
before serving its bytes. On a failed download, move any partial output
aside and try the same ID once after a short delay. Keep digest checking
and the final download mandatory. Run the classifier tests only once.
[Observed failure](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#snapshot-140-and-nightly-95)

## Alternatives considered

Step retries cannot help a job that never starts. Testing the install
directory directly would skip the handoff through the artifact service.
Combining the Linux jobs would also move the Java checks into the
manylinux build containers.

## Consequences

Snapshot requests one Apple Silicon runner. It can still wait for
[hosted capacity](../../verification.md#apple-silicon-runner-capacity).
Serial builds take longer on the Mac. A rerun after a classifier failure
repeats the Mac job and replaces its earlier uploads. Linux and Windows
verification can proceed independently of the Mac.
