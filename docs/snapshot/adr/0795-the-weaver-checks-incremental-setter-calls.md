# ADR-0795: The weaver checks incremental setter calls

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0125, ADR-0134 and ADR-0137

## Context

The weaver runs in place. An incremental build can contain a freshly
compiled model beside a class whose assignments were turned into setter
calls on an earlier build. Removing a binding or changing its field type
can leave that class calling a method the new model will never provide.
The first write would then fail at run time.

## Decision

Record the superclass of every class in the compilation directory.
Follow those links through ordinary classes to reject a model with a
model ancestor. The same inventory distinguishes a class that lost its
model annotation from a type outside the directory.

While determining setter visibility, check existing generated calls against
the current field names and method descriptors. If a local target no longer
provides the setter, stop before rewriting files and identify the caller
that needs recompilation.

## Alternatives considered

Restoring a field write from the old call would assume that the field still
exists with the same type and access. Recompiling every class on every build
would discard incremental compilation even when all calls remain valid.

## Consequences

An unchanged writer keeps its compiled code when the setter still matches.
Recompiling a stale writer lets javac resolve the assignment again and the
weaver apply the current bindings. The scan covers each input directory
independently and does not load application classes.
