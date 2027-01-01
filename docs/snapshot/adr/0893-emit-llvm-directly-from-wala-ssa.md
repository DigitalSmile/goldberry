# ADR-0893 — Emit LLVM directly from WALA SSA

## Status

Accepted on 2027-01-01.
Extended by [the optional native runtime](0894-link-native-services-through-a-small-c-abi.md).

## Context

The compiler needs the declarations, data dependencies and control flow
of the original Java program. Matching a particular sequence of javac
instructions makes support depend on incidental choices of the producer.

## Decision

Use WALA's class hierarchy, application call graph and SSA as the compiler
frontend. Associate LLVM values with WALA value numbers. Wire phi inputs
using WALA's predecessor order. Keep Java-specific behavior close to the
operations that need it. For example, the shifted operand determines the
result width even when the distance is an int.

Emit a relocatable object with a caller-owned result slot. Return a
status so an arithmetic failure in a helper reaches the caller without
exiting its process. LLVM verifies and optimizes the module. The caller
chooses how to link it.

## Consequences

Integer kernels need no supporting runtime. Operations outside the
supported subset stop compilation. Additional Java features need their
own semantics and executable comparisons with the JDK.

[Build instructions](../../../compiler/README.md) ·
[Implementation plan](../../compiler-plan.md) ·
[Verification](../../verification.md#wala-compiler)
