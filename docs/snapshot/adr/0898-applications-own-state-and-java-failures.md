# ADR-0898 — Applications own state and Java failures

## Status

Accepted on 2027-01-01. Supersedes the lifetime and throwable
representation in [ADR-0897](0897-managed-classes-live-on-the-worker.md).

## Context

A second worker can observe a field written by the first or rethrow
an exception created there. Its native stack cannot recover the
original Java frames. Optimizations can also inline Java calls.
WALA treats static field instructions as nonthrowing even though
initializing the declaring class can fail at that instruction.

## Decision

Scope the heap, static fields, initialization results and last uncaught
exception to one application. Allow one active worker to mutate that
heap. A worker joins before the next call. Application shutdown drops
the roots and collects the remainder. A one-shot launch uses a fresh
application.

Give each reachable throwable class an internal identifier. Dispatch
using WALA's hierarchy and the original exception table. Capture Java
method and source locations when constructing the throwable. Store
causes, suppressed exceptions and application references in traced
slots. An independent kernel can report a failure through a callback
on the worker heap without introducing a link dependency.

Represent a protected static read or write as an equivalent call in
the analysis copy. Preserve its width, stack effect and original field
reference. Identify generated accessors from the transformed module
and omit them from traces. Reject uncertain local values when no
sound predecessor can be established.

## Consequences

An application can hand off class state across workers without running
two collectors on the same heap. Overlapping calls fail until there
is a coordinated multi-threaded collector. Throwable snapshots consume
heap space. The reserved allocation error remains available when a
snapshot would exceed the budget.

[Compiler](../../../compiler/README.md#class-state-and-exceptions) ·
[Checks](../../verification.md#throwables-and-application-state)
