# ADR-0896 — Kernels own their initialization state

## Status

Accepted on 2027-01-01. Extends [WALA emission](0893-emit-llvm-directly-from-wala-ssa.md)
and [the native ABI](0894-link-native-services-through-a-small-c-abi.md).

## Context

An integer kernel can read tables built by a Java class initializer.
Running the initializer during compilation would execute application code
on the build JVM. Process globals would couple callers and require an
owner for synchronization, failure and shutdown.

## Decision

Give each invocation its own prepared fields, initialization state and
bounded tables. WALA discovers dependencies independently of the exported
method. Generated code marks a class started before initializing its
parents. Recursive use sees the values already written. Restrict writes
to the declaring initializer and reject shared table mutation and cycles
whose first use may depend on the inputs.

Determine storage from the reachable allocation sites. This keeps the
compiler and host from making inconsistent choices. Every object provides
one worker entry accepting the heap and the caller's root frame.
Self-contained kernels retain their direct entry. Heap users
publish object headers in zeroed slots before any call that can
collect. Slots can retain objects until the frame returns. Both entries
commit the caller's result only on success.

## Consequences

An independent caller can run concurrently with other invocations.
Rebuilding tables on each call costs time and stack space. Persistent
Java class state, failed initialization across calls and managed static
references need an application lifetime. Clearing dead references
earlier needs liveness analysis including exceptional paths.

[Compiler plan](../../compiler-plan.md) · [Verification](../../verification.md#qr-and-managed-arrays)
