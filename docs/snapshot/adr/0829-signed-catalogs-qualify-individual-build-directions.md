# ADR-0829: Signed catalogs qualify individual build directions

- **Status:** Proposed
- **Date:** 2026-12-20
- **Relates to:** [Nightly CE measurements](0828-nightly-ce-measurements-are-candidates.md)

## Context

One nightly ZIP can contain measurements for many more platforms and CE
versions than we have tested together. Even the two directions between the
same machines can select different providers, libraries and linkers.
Developers also need to repeat an approved build offline.

## Decision

Keep nightly measurement and signing separate. A JDK 25 producer signs
the exact index bytes with Ed25519. The index authenticates every payload
and records a revision, validity interval, approved directions and
withdrawals. Each approval binds one host, target and CE tag to both
manifest digests, a compiler adapter, a link method and a test report.
The published Gradle plugin verifies these records on Java 17 or newer.
Only plugin code can select or run a compiler.

Require the ZIP digest and a separately trusted public key for a signed
catalog. Preserve the last accepted signed ZIP per key outside Gradle's
download cache. Serialize replacement and check prior withdrawals even
when the previous ZIP expired. To recover, issue a higher revision
preserving every withdrawal. Record an accepted withdrawal before resolving
the requested build so a failing selection cannot undo it.

## Alternatives considered

Signing the nightly ZIP as a whole would imply approval for pairs with
no target run. Keeping the revision beside a cached download would let
routine cache eviction erase the rollback check.

## Consequences

Explicit candidate pins remain useful for experiments. They carry no
approval. Signed builds need a policy owner to distribute the key and
current pin. A fresh Gradle user home or a new key starts a separate
history. Offline clients can only know about withdrawals they have
received. [ADR-0833](0833-stable-catalogs-require-qualified-routes.md)
extends this decision to automatic updates. Production key distribution
remains open.

[Catalog format](../../cross-compilation.md#sign-a-reviewed-catalog) ·
[Verification](../../verification.md#signed-catalogs-and-linux-control)
