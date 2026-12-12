# ADR-0785: One Gradle application plugin owns desktop launches

- **Status:** Proposed
- **Date:** 2026-12-06
- **Relates to:** [Gradle application plugin plan](../../gradle-plugin-plan.md) ·
  [ADR-0438](../../../book/src/adr/0438-a-jvm-consumer-carries-no-platform-so-a-variant-has-nothing-to-match.md)

## Context

Goldberry publishes platform classifier jars. A JVM application can carry
several classifiers and select one on the destination. A GraalVM executable
uses the native libraries and linker for one OS and architecture. The existing
weave marker serves libraries and applications. The IDE integration needs the
same launch and packaging behavior as a standalone Gradle consumer.

## Decision

Use `dev.goldberry.application` as the single Goldberry plugin ID for new
applications and libraries. Both use the same catalogue and model weaving.
Projects opt into launch and packaging conventions by applying Gradle's
built-in `application` plugin, whose extension owns the entry point. Keep
`dev.goldberry.weave` as a compatibility marker with its weave-only behavior.
Both markers resolve `dev.goldberry:goldberry-gradle-plugin` and ship with
the Goldberry release. Both use that release for the weaver. Application
builds align the BOM and native classifiers with it. This updates the
version-selection rule in [ADR-0685](../../../book/src/adr/0685-the-weaver-is-published-with-a-gradle-plugin-that-runs-it.md).

The application conventions select native artifacts for each task. JVM runs
use the host classifiers, JVM distributions use the selected destination
classifiers, and executables use the classifiers of their matching builder.
Classifier selection starts from the resolved Java runtime graph, so Camera
can bring in Media transitively. The Java runtime configuration feeds both
paths. The application adds host classifiers to `run` and adds selected
classifiers to the distribution's `lib/` and launch paths. Unix launchers
select the first-thread flag on the destination at launch time.
The IDE invokes these commands and uses the same consumer project as its
starter. Groovy and Kotlin build files use the same typed `goldberry`
properties.

Native Image consumes the user's existing metadata, the toolkit metadata and
Goldberry-generated resource registrations together. Register application
resources against the application's module and native classifier payloads
against the classpath. Generation and tracing write to separate build
directories. This keeps the application metadata under source control with
its original conditions and entries.

The native tasks use the Showcase invocation. Stage the normal catalogue-woven
jar, weave models into that copy and give it to the compiler on the module
path with the Java dependencies. Put host classifiers on the compiler's
classpath. The JVM lifecycle and the native tasks can share a build because
the native task owns its staged copy.

Running an executable and collecting live tracing data both require a
fresh process on the host. The shared execution task declares that its
results cannot be restored from the build cache. Automatic JDK selection
asks Gradle for Native Image capability so compatible distributions from
different vendors can qualify.

For a hosted build, resolve the application's pushed commit separately from
the workflow ref. Use the dispatched run ID for progress and retrieval so
concurrent workflow runs cannot supply artifacts to each other. The
collector validates each target's revision and smoke status before placing
the executable and its log in the target directory. Prepare the selected
directories before building and keep successful results when another worker
fails. Unix payloads travel in TAR archives so their executable modes survive
GitHub's artifact packaging.

## Alternatives considered

- Adding application conventions to the published `dev.goldberry.weave`
  entry point would change existing projects that already use Gradle's
  `application` plugin and configure their own launches.
- Selecting classifiers in the IDE would leave command-line launches and
  distribution scripts with a second implementation to maintain.
- Using the local `run` classpath for packaging would omit other target
  classifiers and carry host-specific launcher settings to other systems.
- GraalVM Native Build Tools could express the split through raw arguments
  and a replacement classpath. Tracking files on the module path took
  separate input wiring, and choosing an arbitrary GraalVM directory would
  require a Gradle launcher adapter or prior toolchain discovery. A typed
  invocation owns both paths, the metadata inputs and installation selection.

## Consequences

The release publishes one canonical marker and one compatibility marker for
the same implementation artifact. Rehearsals check the generated Maven
publications and resolve both markers in standalone builds through
`pluginManagement`. This tests the coordinates consumers use as well as the
plugin behavior. The application plugin owns dependency
views and launchers that have to be tested on the supported platforms.
Executable distribution needs a matching builder and a target-side smoke test
for each advertised target. Record that evidence before accepting this
decision. [Verification](../../verification.md#gradle-application-and-ide-plugin-acceptance)
