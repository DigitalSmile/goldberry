# ADR-0834: Cross-compilation shares inputs and isolates targets

- **Status:** Proposed
- **Date:** 2026-12-21
- **Relates to:** [Local linkers](0832-gradle-links-windows-and-macos-executables-on-linux.md)
  and [signed catalog updates](0833-stable-catalogs-require-qualified-routes.md)

## Context

The plugin already accepts a list of distribution targets and prepares
them from one catalog. Building each executable in a separate Gradle
invocation can select different revisions of a moving catalog. Reusing
one compiler directory for every destination also lets a later build
replace an earlier image or its resource metadata.

## Decision

Keep the existing target list and validate every direction when Gradle
constructs the task graph. The three cross-compilation task names select
the corresponding per-target tasks. Use the classifier in upper camel
case as the suffix, including for a single destination. Reject a direct
compiler invocation for an unselected target.

Share one preparation task, the woven application JAR and staged
application resources. Give each target separate native classifiers,
metadata, compiler scratch space, executable and distribution. Record
progress using the individual task's target even when Gradle skips it
or restores cached work. Finish distribution reporting after writing
the target's result file.

## Alternatives considered

A loop inside a single task would give Gradle one outcome and one set
of inputs for all the compilers. Independent tasks let Gradle schedule
the work, reuse unchanged inputs and apply its usual failure handling.

## Consequences

Use `--continue` to finish independent targets after a failed link.
Failures in shared preparation or weaving affect all dependent targets.
Concurrent Native Image processes can require substantial memory.
Gradle's worker limit controls how many tasks may run at once.
The destination directories and result file format stay the same.

[Plan](../../cross-compilation.md#gradle-build-flow) ·
[Verification](../../verification.md#multi-target-cross-compilation)
