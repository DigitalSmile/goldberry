# ADR-0797: Gradle handles dependency download retries

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0357 and ADR-0560

## Context

A CI runner can restore a Gradle cache and still need artifacts from Maven
Central. Several runners resolving dependencies at once can encounter
HTTP 429 before any tests start.

## Decision

Allow four dependency download attempts with an initial backoff of 15
seconds in each build root's `gradle.properties`. Gradle waits 15, 30
and 60 seconds between attempts. The last wait lets a repository recover
for a full minute after three consecutive rate limits. The toolkit,
standalone build logic and counter fixture can each start a Gradle invocation.
TestKit copies the counter's properties with its settings script.

Declare the jqwik API for test compilation and its engine at test runtime
so the build fetches only the modules it uses.

Give the HTML, Media and Vector workflows distinct job IDs. The Gradle
action uses the job ID and matrix values to identify a runner's cached
Gradle home. Two jobs with the same ID and matrix can restore the same
entry and compete to save different sets of dependencies. HTML verifies
the packaged classifier. Media and Vector also exercise their decoders
and SVG renderer respectively.
[Gradle cache keys](https://github.com/gradle/actions/blob/v5/docs/setup-gradle.md#cache-keys)

Run the full module checks in the Java build. Each classifier job runs
the suites that consume its artifact. This keeps the formatter, PMD and
SpotBugs downloads out of the classifier jobs while retaining their checks
before publication.

Declare Maven Central first and the
[Google-hosted Maven Central mirror](https://docs.cloud.google.com/docs/buildpacks/java)
second for project dependencies, the included build and the root plugin
classpath. Use the same order locally and in CI. Allow Gradle to continue
to the mirror when it disables Central during metadata resolution.
Both repositories use HTTPS.

Nightly's PIT invocation opts into the reverse order with
`-Pgoldberry.mirrorFirst=true`. This selects the mirror before resolving
the tool's parent POMs and allows fallback to Central. Keep the option
local to that invocation. It leaves plugin and included-build resolution
unchanged. [Rate-limit reproduction](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#snapshot-140-and-nightly-95)

Keep the Gradle Plugin Portal last in the two plugin resolution paths.
It redirects requests for many libraries to Central, so putting it first
can stop project import before Gradle tries the mirror. The included build
resolves dependencies to compile the plugins. The root build resolves
their runtime dependencies again when it loads them.

## Alternatives considered

A per-command flag alone would leave new workflows and local builds uncovered.
Repeating a whole Gradle invocation can rerun failed tests and hide the
original failure. A cache alone cannot cover a missing artifact.
Repeating the full Java checks for each classifier multiplies requests
for tools whose results are independent of the native library.

## Consequences

Gradle may select the mirror when Central lacks a module or fails during
metadata lookup. Once a repository supplies the metadata, Gradle requests
that module's artifacts from the same repository. A throttled JAR can
still fail after 105 seconds of backoff. The two retry settings are
internal to Gradle. Repeat the [repository checks](../../verification.md#project-dependency-repository-order)
when updating the wrapper.
[Gradle resolution rules](https://docs.gradle.org/current/userguide/graph_resolution.html)

Add any new native test suite to the corresponding classifier workflow
and its [verification procedure](../../testing.md#14-native-layer).
