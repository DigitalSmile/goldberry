# ADR-0832: Gradle links Windows and macOS executables on Linux

- **Status:** Proposed. [ADR-0834](0834-cross-compilation-shares-inputs-and-isolates-targets.md)
  extends target selection to several destinations per build.
- **Date:** 2026-12-21
- **Relates to:** [Signed catalogs](0829-signed-catalogs-qualify-individual-build-directions.md),
  [private builders](0830-linux-arm64-cross-builds-use-a-private-host-jdk.md)
  and [Windows objects](0831-the-linux-windows-build-stops-at-a-checked-coff-object.md)

## Context

The Windows and Apple Silicon experiments can produce checked objects
and link them on Linux. Both originally supplied Counter-specific classes
and resources. A Gradle application needs its own entry point, woven JAR,
module dependencies and resource metadata. The Linux executable path
assumes the compiler also runs the linker and returns an ELF file.

## Decision

Expose one experimental target per `goldberryCrossCompile` invocation
on Linux x64. Reuse the native application tasks and select classifiers
and metadata for the destination. Pin the CE 25i6 pair, use an isolated
host JDK and verify each application's generated queries. The plugin
ships the builder sources. The catalog supplies data only.

Use a separate linker after object verification. On Windows builds,
check the two user-supplied Microsoft archives, extract only the required
import libraries and invoke `lld-link` on Linux. On Apple Silicon builds,
reuse the Python inspection and link code with the target JDK and
`ld64.lld`. Keep the checks on providers, ARM64 instructions and ad hoc
signature. Only standalone Counter tests require the demo's symbols.

## Alternatives considered

Running the prototype scripts unchanged would bind the task to the
example project. Maintaining a second implementation of the Mach-O
and runtime checks would let the prototype and plugin disagree about
the same object. Shipping the Microsoft libraries with the plugin would
also make them part of every installation.

## Consequences

The Windows and Mac directions require different host tools. Additional
native imports or changes to the audited compiler can fail a build.
An explicitly pinned candidate lets developers try the route. A signed
catalog must still authorize that direction. Record a successful link as
`linked`. Qualification requires separate execution on the destination.

[Plan](../../cross-compilation.md#gradle-build-flow) ·
[Verification](../../verification.md#gradle-windows-and-macos-cross-builds)
