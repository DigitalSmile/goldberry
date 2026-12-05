# ADR-0763: The Gradle wrapper verifies its distribution

- **Status:** Accepted
- **Date:** 2026-12-05

## Context

Developer and CI builds both obtain Gradle through the checked-in wrapper.
The distribution runs build logic before Goldberry's own checks can run.
The public distribution URL and the generated wrapper JAR identify the
release. The ZIP also needs an integrity check before extraction.

## Decision

Keep the official binary distribution URL and its published SHA-256 together
in `gradle-wrapper.properties`. Regenerate the wrapper with its release task
and compare the resulting JAR with Gradle's published wrapper checksum.

## Alternatives considered

Checking the ZIP manually would cover only the machine that prepared the
update. The wrapper can check every fresh download itself.

## Consequences

Every wrapper update needs a fresh distribution checksum. Cached installations
are reused, so checking the download path calls for a fresh Gradle user home.
[Gradle release checksums](https://gradle.org/release-checksums/)
