# ADR-0809: Coverage pairs probes with the tested classes

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0560

## Context

The model weaver rewrites class files in place. JaCoCo identifies bytecode
by a checksum. Analyzing two runs against one final directory loses hits
for the other version of each rewritten class. Resolving coverage through
runtime dependencies also pulls in generated native bindings and omits
the build-time weaver.

## Decision

List the Java libraries, Weaver and Showcase explicitly. Save the main
classes for each binding mode alongside the ordinary test execution data.
CI requires both complete sets. Merge probes for identical bytecode across
all suites. For distinct versions of a method, match the class, method
descriptor and source line. Keep the better covered version of each line
in a single JaCoCo bundle for XML and HTML.

## Alternatives considered

Two independent dashboards do not answer whether either binding path
reached a line. Summing instruction counts doubles the denominator and
combining probe indices across different class ids can credit unrelated
code.

## Consequences

The report counts a source line once if either path reaches it. Branch
and instruction counts for rewritten lines describe one version of each
line. They cannot establish that complementary branches ran across both
versions. The merge uses the pinned JaCoCo implementation's coverage
nodes. The two-version fixture must keep passing when JaCoCo changes.

Each mode costs a copy of the class files. Both runs must use the same
sources. Local reports can describe one complete mode. Coverage remains
advisory.
