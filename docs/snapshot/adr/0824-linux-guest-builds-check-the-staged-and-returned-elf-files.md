# ADR-0824: Linux guest builds check the staged and returned ELF files

- **Status:** Proposed
- **Date:** 2026-12-19
- **Relates to:** [ADR-0821](0821-native-library-names-resolve-from-a-movable-directory.md),
  [ADR-0822](0822-a-managed-build-runs-one-project-task-in-a-disposable-guest.md)

## Context

A compiler image can supply a library that a user lacks. A project task
can also omit a supporting file or change its location after tests run.
The host may have a different loader and set of system libraries.

## Decision

Use a bounded Java reader for little-endian ELF64 program headers and
dynamic metadata. It works on stripped binaries and requires no extra
host tools. Inspect the combined application library directory before
publishing it to guest tests. Inspect the actual distribution again on
the host after checking the receipt and test evidence. Keep hashes and
loader findings outside the runtime descriptor and the guest's reports.

For Linux x64, compare direct dependencies with an explicit Ubuntu 26.04
system list and the filenames reachable from each importer's own
`$ORIGIN` search paths. Require a direct path even where inherited
RPATH or a process-wide loader setting could make the library available.
Keep desktop requirements from the optional toolkit WebView sidecar
visible separately. Use the existing directory layouts and materialize
local aliases under their declared names.

## Consequences

A missing file, foreign architecture or unsupported loader path fails the
build without loading a guest binary on the host. A change to the target
baseline requires checking the allowed names and version ceilings again.
The static report cannot establish symbol compatibility or exercise
runtime loading. Qualify the relocated application in a clean VM.

[Guide](../goldberry-gradle-plugin.md#check-linux-library-dependencies) ·
[Verification](../../verification.md#linux-x64-guest-elf-inspection)
