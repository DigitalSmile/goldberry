# ADR-0901 — Narrow values use int operands

## Status

Accepted on 2027-01-01. Relates to [direct LLVM emission](0893-emit-llvm-directly-from-wala-ssa.md)
and [array component identity](0899-arrays-retain-their-component-type.md).

## Context

A Java method with a byte parameter can observe 255 if the caller's
bytecode passes that int directly. Returning the same operand from a
method declared to return byte yields −1. Java source normally inserts
conversions before either operation. Testing only compiled source can
hide a misplaced conversion.

## Decision

Keep 32-bit operands across Java calls. Narrow on stores and at the
declared return, then sign-extend byte and short or zero-extend char
and boolean for computation. Keep only the low bit for boolean. Use
the declared width for static and throwable fields, including constants.

WALA reports a byte store for both byte and boolean arrays. Infer the
array reference type to choose the conversion. Preserve the existing
32-bit element slots so checked copies, clones and heap accounting keep
their contracts. Give boolean, short and char distinct component codes
and require a new allocation symbol for them. An older provider would
otherwise report allocation failure for an unknown component.

## Consequences

The scalar entry and existing runtime ABI remain valid. Objects that use
the new allocator require a rebuilt runtime. Packing array elements
would require matching changes to indexing, storage budgets and copies.

[Supported values](../../../compiler/README.md#narrow-primitive-values) ·
[HotSpot and hardware evidence](../../verification.md#narrow-primitive-values)
