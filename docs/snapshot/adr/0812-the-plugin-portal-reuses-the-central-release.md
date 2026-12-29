# ADR-0812: The Plugin Portal reuses the Central release

- **Status:** Proposed
- **Date:** 2026-12-15
- **Relates to:** [ADR-0785](0785-one-gradle-application-plugin-owns-desktop-launches.md), [ADR-0810](0810-native-packaging-starts-from-a-staged-application.md)

## Context

The Goldberry application plugin selects a matching toolkit BOM and native
classifiers. The plugin JAR also pins the native release
ZIPs. Gradle's default plugin resolver looks in the Plugin Portal. Maven
Central hosts the application dependencies and the existing Gradle plugin
publications. A Central deployment may wait for approval after CI finishes.

## Decision

Use one shared declaration for `dev.goldberry.application`. Both
repositories publish only this marker. Reject a JAR with any additional
Gradle plugin descriptor during Portal verification.

Run a separate publishing build on explicit dispatch against a release
tag. Resolve the implementation, sources and Javadoc directly from Central
at the version selected by the tag and checkout. Use those three files for
the outgoing Java variants. Preserve the [Java 25 daemon baseline](0865-the-gradle-plugin-contains-the-weaver.md).
Check the implementation class, weaver, descriptor, embedded version and the seven
native archive pins against the public GitHub Release. Test the application
using the released toolkit before providing Portal credentials.

Validation is the default. Submission requires an explicit selection and
the release environment's credentials. A local rehearsal stages the
snapshot in a second file repository and cannot submit to the Portal.

## Alternatives considered

Applying the publisher directly to the Central project would couple
the Portal submission to the existing release signing configuration.
Rebuilding the plugin on a different runner would also require importing
the exact native release pins. Automatic submission from the tag workflow
could advertise the plugin before users can resolve the toolkit.

## Consequences

The Portal has a separate approval and retry process. The repositories
can have different generated publication metadata. Consumers receive
the same JAR contents. The rehearsal exercises both Gradle DSLs with
independent plugin and dependency repositories and checks that an empty
plugin repository really fails. Public availability still needs checking
after acceptance.

[Release steps](../../releasing.md#gradle-plugin-portal) ·
[Verification](../../verification.md#gradle-plugin-portal-rehearsal)
