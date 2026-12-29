# ADR-0865: The Gradle plugin contains the weaver

- **Status:** Accepted
- **Date:** 2026-12-29
- **Supersedes** the separate weaver publication and daemon baseline in
  [ADR-0685](../../../book/src/adr/0685-the-weaver-is-published-with-a-gradle-plugin-that-runs-it.md)
  and the separate weaver project in [ADR-0759](0759-native-bindings-and-build-tools-share-a-gradle-parent.md)
- **Related:** [Application plugin](0785-one-gradle-application-plugin-owns-desktop-launches.md) ·
  [Portal publication](0812-the-plugin-portal-reuses-the-central-release.md)

## Context

The application plugin and weaver always run as a matching pair. Publishing
the weaver separately required another artifact lookup in the project's
dependency repositories. A project could resolve the plugin successfully
and still fail to generate its widget catalogue. The separate publication
also allowed the plugin to run in a Java 17 daemon while the weaver used
the JDK 25 class-file API.

## Decision

Compile both components for Java 25 in `:native:gradle-plugin`. Publish one
implementation JAR, `dev.goldberry:goldberry-gradle-plugin`, with the
`dev.goldberry.application` marker. Keep `dev.goldberry.weaver.WeaverMain`
as the JAR's main class for Maven and command-line builds.

Require Gradle 9.1.0 or newer with a daemon JVM of 25 or newer. Use a
JDK 25 toolchain by default in applications and libraries. Continue to run
the weaver in a separate process with the project's classes and compile
classpath so frame generation can resolve application types.

## Alternatives considered

Embedding a second JAR would retain older daemon support but require
separate compilation targets and extraction before running the weaver.
Running weaving inside the daemon would expose it to application classes
and couple class resolution to Gradle's class loaders.

## Consequences

Projects using older daemon JVMs must update their Gradle JVM setting.
Manual consumers select the plugin artifact version explicitly. The
tool stays off the application runtime classpath. A clean consumer
must be able to weave classes with the plugin JAR alone.

[Migration](../changelog-breaking-changes.md) ·
[Verification](../../verification.md#single-plugin-jar)
