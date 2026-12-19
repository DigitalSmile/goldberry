# ADR-0822: A managed build runs one project task in a disposable guest

- **Status:** Proposed
- **Date:** 2026-12-18
- **Relates to:** [ADR-0813](0813-guest-plans-keep-host-tasks-independent.md),
  [ADR-0818](0818-a-guest-build-uses-a-private-agent-channel.md),
  [ADR-0820](0820-linux-builds-boot-snapshots-of-a-verified-toolchain-disk.md),
  [ADR-0821](0821-native-library-names-resolve-from-a-movable-directory.md)

## Context

Projects own their compiler tasks, native tests and application-specific
smoke checks. A coordinator that resolves a producer on the host can
compile a library for the wrong platform. Sharing the checkout also
exposes local state and lets a failed job leave stale outputs.

## Decision

Run one application task through the project's offline Wrapper. Transfer
explicitly selected files into a fresh workspace. Bind the request to a
job UUID, application path, target, toolchain, runtime declarations and
expected executable. The guest validates the request and has no dispatch
tasks. Resolve classifier artifacts in the project's repositories and
wire native producer outputs only in the selected guest application.

The application task stages a distribution and reports. The agent adds a
receipt after a successful Wrapper exit. Check transfer integrity, wait for
shutdown and require the requested executable and test evidence. Each job
has a separate directory. Serialize emulated builds in a Gradle invocation.

## Consequences

The same disk can serve successive source revisions. Projects supply
offline inputs, choose tests and define their success criteria. The job
receipt associates a result with an invocation. It cannot establish the
quality of a project's tests or authenticate an untrusted build script.
Review the selected sources, worker archive, toolchain and image before
running a build.

[Managed build](../goldberry-gradle-plugin.md#build-in-a-linux-x64-guest)
· [Verification](../../verification.md#managed-linux-x64-application-build)
