# ADR-0862: Native build tasks consume the generated configuration

- **Status** Accepted
- **Date** 2026-12-27
- **Applies to** [Media](../../../book/src/adr/0651-media-decodes-with-the-reference-codecs-bound-directly-and-ffmpeg-leaves.md)
  and [Vector](../../../book/src/adr/0741-libgoldberry-vector-is-built-by-a-superbuild-of-its-own.md)

## Context

Changing a native dependency directory changes the arguments to CMake.
Gradle can rerun configuration while treating an existing installation
as up to date. Task ordering alone supplies no evidence that a new
configuration affected the installation.

## Decision

Declare `CMakeCache.txt` and `build.ninja` as configuration outputs.
Make the matching build task consume both outputs, as the desktop
library does. Use the same wiring for every registered variant.
Keep the source and tool caches outside that input set. Walking those
trees would add unrelated files and make each check more expensive.

## Consequences

The [cache-switch test](../../verification.md#media-and-vector-build-inputs)
rebuilds the installation when the generated configuration changes.
An unchanged configuration and installation remain reusable. The
[source cache procedure](../../testing.md#media-and-vector-caches) still
applies when a toolchain or checkout path changes.
