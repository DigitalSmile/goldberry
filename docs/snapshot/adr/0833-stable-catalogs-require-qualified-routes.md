# ADR-0833: Stable catalogs require qualified routes

- **Status:** Proposed
- **Date:** 2026-12-21
- **Relates to:** [Nightly candidates](0828-nightly-ce-measurements-are-candidates.md)
  and [signed decisions](0829-signed-catalogs-qualify-individual-build-directions.md)

## Context

A digest pin makes a build repeatable but requires an edit to receive
withdrawals. The nightly job measures JDKs on four systems. The evidence
for a particular builder and destination comes from separate application
tests. A publisher needs to keep working directions available when one
candidate fails.

## Decision

Keep nightly publication separate. An offline signer can merge complete
passing reports from a trusted directory into a new revision. Retain a
previous approval only when its evidence still matches the exact host
and target manifests. Require an explicit withdrawal to remove a route
or take away an approved local link.

Give one publisher the signed ZIP, an independently trusted public key
and registry write access. Verify the previous decision, the new test
coverage and the anonymous download by digest before moving `stable`.
Check that the tag has stayed put during the upload. Serialize publishers
because a second writer can still race the final tag update.

Let a project opt in by supplying its trusted public key without a ZIP
pin. Resolve the registry tag once per refresh and share the verified
snapshot across targets. Use the same history lock and revision checks
for explicit pins and automatic updates. Bind the refresh time to the
digest actually obtained from the moving tag. An explicit pin alone
cannot establish that a ZIP was promoted.

## Alternatives considered

Trusting the public key supplied by the registry would let a replacement
catalog choose its own signer. Following the latest measurement could
select a direction for which no application ran. Restoring an older ZIP
could reintroduce a withdrawal.

## Consequences

Normal refreshes are a day apart. Expiry or an explicit refresh can
bring the next check forward. Offline builds and transient outages can
use only an unexpired, verified stable snapshot. Integrity failures stop
the build. Recovery requires a higher signed revision which preserves
withdrawals. A new user home or a different key has separate history.

[Producer and consumer](../../cross-compilation.md#moving-catalog) ·
[Verification](../../verification.md#signed-catalog-updates)
