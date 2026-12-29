# ADR-0864: GraalVM builds on the host

- **Status:** Accepted
- **Date:** 2026-12-29
- **Related:** [Native task ownership](0816-one-plugin-owns-the-native-tasks-in-each-project.md)

## Context

The experimental cross-compiler patched GraalVM internals and required
release-specific measurements, toolchains and testing for each pair of
platforms. A JVM distribution can include several platform libraries
without compiling an executable. Hosted runners can build executables
using the toolchain installed on each destination.

## Decision

Keep compiler settings in the optional [`goldberry.compiler` block](../goldberry-gradle-plugin.md#goldberry-settings).
Default `type` to `graalvm` and reject other values during configuration.
Use the host compiler for `nativeCompile`. Use `compiler.targets` for
JVM distributions, archive selection and hosted builds. Packaging,
runtime library declarations and hosted credentials stay at the top level.

## Consequences

Build scripts that set compiler options must [move them into the block](../changelog-breaking-changes.md).
The existing Gradle property overrides still work. A build for a different
platform needs a runner there. The plugin no longer ships a patched builder
or consumes a toolchain catalog. The standalone compiler remains independent.

[Verification](../../verification.md#gradle-compiler-settings)
