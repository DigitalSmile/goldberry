# ADR-0821: Native library names resolve from a movable directory

- **Status:** Proposed
- **Date:** 2026-12-17
- **Relates to:** [ADR-0813](0813-guest-plans-keep-host-tasks-independent.md),
  [ADR-0818](0818-a-guest-build-uses-a-private-agent-channel.md)

## Context

A Java binding knows a logical library name. A build selects a platform
variant with a primary file and supporting files. Absolute build paths
break on relocation. Searching the working directory can load an
unrelated file. Embedding the selected binaries in the executable would
couple library updates to Native Image compilation.

## Decision

Stage local runtime files and a UTF-8 descriptor in the same directory.
Select the host variant independently of the guest matrix. Sort logical
names and relative supporting paths. Use a versioned, tab-separated
file because the existing portable filename rules exclude control
characters. This keeps the application reader within the JDK. The
descriptor contains the target ID and paths. Build provenance and
checksums belong in a separate report.

Supply the absolute staging root to JVM launches. A native executable
uses its own directory. Check the target, names, relative paths and
containment before returning the selected entry. The caller owns
the FFM arena, foreign calls and metadata. The OS loader still resolves
dependencies of the primary file.

## Consequences

Applications can move or update their library directory independently
of compilation. The runtime reads the descriptor at each lookup. Local
file aliases become regular copies under their declared names so the
bundle remains independent of its source tree. The build rejects path
collisions. The descriptor cannot authenticate the distribution or
guarantee binary compatibility. Consumers need trusted build inputs
and an appropriate platform loader configuration.

[Local library example](../goldberry-gradle-plugin.md#load-a-local-native-library)
· [Verification](../../verification.md#native-library-descriptors)
