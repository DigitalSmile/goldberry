# ADR-0816: One plugin owns the native tasks in each project

- **Status:** Proposed
- **Date:** 2026-12-16
- **Relates to:** [ADR-0813](0813-guest-plans-keep-host-tasks-independent.md)

## Context

Goldberry packages its own compiler's typed outputs. GraalVM Native Build
Tools registers the same `nativeCompile` and `nativeRun` names and also
manages test binaries. A guest needs to evaluate the application's build
with its original Wrapper, including any explicit launcher and compiler
options. A dependency on the build classpath can belong to another project.

## Decision

Choose the owner when Goldberry configures each application. Preserve the
host pipeline by default. When the application has already applied Native
Build Tools, check the release reported by that plugin's class loader and
keep its tasks. Attach model weaving to its native compilation tasks.
Retain the BOM, catalogue generation, JVM distributions and guest diagnostics.
Skip the host packaging and collection chain that requires Goldberry's
compiler type. Keep Native Build Tools a test dependency of Goldberry.

## Alternatives considered

Replacing tasks would invalidate providers captured by build scripts.
Waiting until project evaluation ends would break build scripts that look up
tasks during configuration. Applying the compiler unconditionally would
change existing host builds and force a version on library projects.

## Consequences

Plugin order is significant. Declare Native Build Tools before Goldberry.
A new release needs a compatibility run before changing the pin, including
its version lookup, since the plugin JAR has no implementation version.
The [two-project fixture](../../../native/gradle-plugin/src/test/fixtures/native-tools/)
exercises the Wrapper, cache, weaving and native tests. Guest provisioning,
application libraries and packaging with this compiler require further
[verification](../../verification.md#managed-guest-toolchain-and-engine).
