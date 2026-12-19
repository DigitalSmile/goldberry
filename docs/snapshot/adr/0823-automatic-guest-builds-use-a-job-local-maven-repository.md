# ADR-0823: Automatic guest builds use a job-local Maven repository

- **Status:** Proposed
- **Date:** 2026-12-18
- **Relates to:** [ADR-0820](0820-linux-builds-boot-snapshots-of-a-verified-toolchain-disk.md),
  [ADR-0822](0822-a-managed-build-runs-one-project-task-in-a-disposable-guest.md)

## Context

The host may load the plugin from a composite build and resolve its
dependencies through a private repository. The isolated guest cannot
see those paths. Copying an entire Gradle user home would expose
unrelated settings, credentials and cached binaries. Adding application
dependencies to the disk would tie its lifetime to each project.

## Decision

Keep the toolchain and Wrapper distribution on the verified disk.
Resolve the selected application and test configurations on the Linux
x64 host. Copy the running plugin JAR and selected Maven artifacts into
the job workspace, with POMs derived from the resolved dependency graph.
The agent passes a job-specific init script to the offline Wrapper.
Project sources, guest producers and the application's test logic run
in that guest. The host selects the distribution and smoke arguments.

## Consequences

The developer can change application dependencies without reprovisioning
Ubuntu. The default supports Maven artifacts, scopes and platform constraints.
Generated POMs cannot reproduce arbitrary Gradle variants or upstream
metadata signatures. Projects with specialized resolution or additional
build plugins can still provide an explicit workspace and custom task.
Dependency verification stays enabled where the project configures it.

[Guide](../goldberry-gradle-plugin.md#build-in-a-linux-x64-guest) ·
[Verification](../../verification.md#automatic-linux-x64-guest-builds)
