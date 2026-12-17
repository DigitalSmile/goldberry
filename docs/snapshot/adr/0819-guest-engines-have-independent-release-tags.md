# ADR-0819: Guest engines have independent release tags

- **Status:** Proposed
- **Date:** 2026-12-17
- **Relates to:** [ADR-0815](0815-each-shared-engine-runs-in-a-fresh-worker.md),
  [ADR-0818](0818-a-guest-build-uses-a-private-agent-channel.md)

## Context

One host worker contains two QEMU system libraries, the disk tool,
firmware and a Java runtime. The same worker can serve multiple projects
and toolkit versions. Pinning it to the toolkit release would repeat
large builds and downloads for unrelated Java API changes.

## Decision

Keep the sources in the same repository. Give the engine its own
`guest-engine-MAJOR.MINOR.PATCH` tag and workflow. Build one archive per
host, test the extracted worker and record the ABI, source commit and
archive digests together. A manual run produces review artifacts. A matching
tag opens a draft outside the toolkit's `v*` publication sequence. Reserve
GitHub's Latest designation for toolkit releases.

Promote the verified version, ABI and host digests into the application
plugin in a separate change. Use the digest in the plugin to authenticate
the exact downloaded archive. A maintainer can supply a local archive with
an explicit trusted digest for a rehearsal. Cache the archive and verified
installation by version, host and digest under the Gradle user home.
The application classpath and VM disks have separate lifetimes.

## Alternatives considered

A second repository would separate release listings but also split the
engine, adapter and compatibility tests. Selecting the newest available
assets at runtime would make a build depend on mutable release ordering.

## Consequences

Both release families appear on the same GitHub page. An engine release
can be tested before a plugin adopts it. Reusing the cache requires disk
space for the compressed and unpacked files and a verification pass.
Publication still requires review of platform dependencies, signing and
third-party source and notice coverage.

[Runbook](../../releasing.md#guest-engine-releases) ·
[Verification](../../verification.md#guest-engine-releases)
