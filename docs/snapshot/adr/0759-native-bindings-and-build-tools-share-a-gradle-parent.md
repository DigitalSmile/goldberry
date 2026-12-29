# ADR-0759: Native bindings and build tools share a Gradle parent

- **Status:** Accepted
- **Weaver project and publication superseded by** [ADR-0865](0865-the-gradle-plugin-contains-the-weaver.md)
- **Date:** 2026-12-05
- **Relates to** the [native project map](../../ARCHITECTURE.md#native-projects)

## Context

Goldberry builds the FFM bindings and its native shared libraries in one
Gradle project. The weaver generates the catalog and binding bytecode
used by native images, and the Gradle plugin lets application builds
invoke it. Each serves a distinct role in the build or runtime graph.

## Decision

Group the projects under `:native` in the `native/` directory. Name the
bindings and CMake project `:native:libgoldberry` after the shared library
it builds. The weaver and plugin become `:native:weaver` and
`:native:gradle-plugin`. The publication registry records Gradle project
paths and Maven artifact IDs independently. Consumers use
`goldberry-natives`, its platform classifiers, the `dev.goldberry.natives`
module, `goldberry-weaver` and `goldberry-gradle-plugin`.

## Alternatives considered

An application-facing artifact rename would require coordinated changes
to dependency declarations, module-path launch commands and the native
resource loader. A combined Gradle project would put runtime bindings and
build tooling behind one default dependency variant. Separate child
projects give each role its own variants and tasks.

## Consequences

Contributor commands use paths such as
`./gradlew :native:libgoldberry:cmakeBuild`. The CMake source directory and
its default source cache live below `native/libgoldberry/`. CMake work
directories configured before the move refer to their original absolute
paths and need a fresh configuration at the new location.
