# ADR-0900 — Class mirrors belong to the compiled module

## Status

Accepted on 2027-01-01. Extends [independent Java execution](0895-goldberry-owns-java-execution.md).
The [floating-point decision](0902-java-controls-the-floating-point-environment.md)
supersedes the direct `TYPE` reads for `Float` and `Character`.

## Context

A class literal, a component query and `getClass()` can all name the
same type. An application can save a mirror and compare it again after
collection on another worker. Loading a literal must leave the named
class's initialization state alone. A symbolic reference in application
code can also resolve to a bootstrap class.

## Decision

Resolve the defining type with WALA, including the innermost element
of an array. Emit one immutable LLVM global per resolved type. Its
address supplies identity. Link it to its superclass, component and
module. The current input scope has two owners, `java.base` with the
bootstrap loader and the unnamed module with the application loader.
Primitives and `void` belong to `java.base`.

Map the existing [array component codes](0899-arrays-retain-their-component-type.md)
and throwable kinds to these mirrors. Compute assignment relationships
from the image's types, including interface membership and recursive
array covariance. Keep metadata out of the collector's traced slots.
Mutable class state remains per application.

Resolve the public `TYPE` reads on JDK 25's `Boolean`, `Character` and
`Float` directly. These initializers also construct boxed values or
configure assertions. Those effects are outside the supported subset.
Other active uses still require the ordinary initializer.

## Alternatives considered

Per-worker objects lose identity across calls. A runtime registry would
need synchronization, allocation and a key for every defining loader.
The compiler already knows every type that can appear in this image.

## Consequences

Literal comparisons can link independently. Worker queries require no
new C ABI. Metadata pointers cannot occupy reference arrays or traced
object fields. New heap shapes need an explicit runtime class mapping.
Revisit the fixed assignment relationships and loader identities when
admitting classes supplied after compilation.

[Supported queries](../../../compiler/README.md#class-mirrors) ·
[Hardware checks](../../verification.md#class-mirrors)
