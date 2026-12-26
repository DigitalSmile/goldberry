# ADR-0828: Nightly CE measurements are candidates

- **Status:** Proposed
- **Date:** 2026-12-20

## Context

A compiler can emit code for another architecture while retaining host
filesystem, networking or ABI choices. A successful native probe identifies
the target's measurements. Qualifying a compiler direction also requires
comparing application behavior with a native control on that target.

## Decision

Use Java and Gradle to run a GraalVM Community Edition 25 or newer probe
on each published desktop platform. Discover standard and Innovation
releases once per run. Schedule one Apple Silicon measurement at a time
to limit concurrent requests for hosted Mac runners. Keep the Linux
and Windows measurements parallel. Key each release and platform independently by
archive digest, runner image, OS version and installed CE release metadata. A cache miss
measures the native C queries. Reuse an exact hit across repository
commits. Increment the cache format version when the probe contract changes.

Choose the required directive files from the verified compiler release.
Keep platform-specific evidence mandatory even when a release groups it
under a shared directive. Export only the files that the compiler produced.

Combine complete sets of four results in one candidate ZIP. Use the
upstream tag as the manifest filename and select by the exact GraalVM
version in the host release file. Matching the Java feature version alone
can select a different compiler. Verify completeness against the same
discovery result before publishing. Support existing single-release pins.
Keep the generated C, SDKs,
compiler binaries and project files outside the ZIP. The application
plugin checks the selected host tools on every invocation and requires
an explicit SHA-256 pin for the entire ZIP. It downloads only requested
foreign CE archives, verifies them and treats them as data. Keep the
JDK 25 measurement code outside the published plugin so Gradle daemons
can still load the plugin on Java 17.

Publish the candidate ZIP as one OCI layer on GitHub Container Registry.
Address each upload by a tag derived from the ZIP digest. Compare the
descriptor and downloaded bytes to that digest, since registry tags
can move. Advance `nightly` only after an anonymous read-back through
the same code the plugin uses. Keep the registry credentials and upload
implementation in the CI producer. Existing file and HTTPS inputs use
the same verified cache.

## Consequences

An explicit pin identifies the bytes a developer approved. It cannot
establish who approved them or signal a withdrawal. Never promote these
candidates to `stable` automatically. A moving default needs trusted signing
keys, expiry and rollback checks, plus evidence for each supported
direction. Preparation ends before application compilation. Configured
hosted builds remain an independent choice.

[Plan](../../cross-compilation.md) · [Checks](../../verification.md#nightly-ce-manifests)
