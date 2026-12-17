# ADR-0813: Guest plans keep host tasks independent

- **Status:** Proposed
- **Date:** 2026-12-16
- **Relates to:** [ADR-0785](0785-one-gradle-application-plugin-owns-desktop-launches.md),
  [managed guest builds](../../gradle-plugin-building-plan.md)

## Context

An application can run on a Linux development machine, distribute a JVM
archive to macOS and request a Windows build. Those choices can coexist in
one Gradle project. A native producer evaluated on Linux can select Linux
headers and tools even if the application needs its Windows output.

## Decision

Keep guest registrations separate from the distribution classifier list.
Use canonical IDs such as `linux-arm64` in guest declarations. Translate them
to existing classifier names such as `linux-aarch64` at the artifact boundary.
An aggregate option restricts the registered set while Gradle determines
dependencies. Each selected task receives a versioned immutable plan for
one application project and target. Planning has no reason to start a
worker or resolve the project's runtime classpath.

Select runtime dependencies by logical name and guest ID. Only explicit
target restrictions permit absence. Record a local source relative to the
declaring project, a classifier artifact or an absolute guest task path.
The primary entry is relative to the selected source after prefix removal.
Keep producer references as data until the project is evaluated in the
guest through its own Wrapper. The resulting file digests belong to a
later materialized plan. Keep the host plugin compatible with Java 17
daemons and place Java 25 FFM operations in a separate worker.

Keep the optional `goldberry.macos.image` directory local to the selected
macOS doctor task. At execution time, check the files that identify a
prebuilt VM and warn about the download, personalization and applicable
license when they are absent. Leave the path and the VM's identity out
of the portable plan. Checking file metadata keeps the doctor offline
and lets it observe a new image after configuration cache reuse.

## Alternatives considered

Reusing the distribution list would change the contents of JVM archives
when a developer requests a guest. A host `TaskProvider` could schedule the
producer for the wrong OS. Filtering in a task action would leave unrelated
prerequisites in the graph. Replacing the host compiler tasks with Native
Build Tools would also change the existing weaving and packaging pipeline.

## Consequences

The two target spellings need a tested mapping. The doctor can detect
missing declarations and inspect local inputs, but module availability,
producer outputs and loader compatibility require later checks. The
guest integration uses [one native task owner per project](0816-one-plugin-owns-the-native-tasks-in-each-project.md).
Revisit the boundary with
a multi-project Wrapper build that runs a producer inside a real guest,
leaves the host producer untouched and launches a relocated distribution.
[Planning evidence](../../verification.md#managed-guest-planning)
