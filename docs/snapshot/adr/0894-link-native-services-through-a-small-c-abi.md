# ADR-0894 — Link native services through a small C ABI

## Status

Accepted on 2027-01-01. Extends [direct WALA emission](0893-emit-llvm-directly-from-wala-ssa.md).
Extended by [independent Java execution](0895-goldberry-owns-java-execution.md),
[kernel state](0896-kernels-own-their-initialization-state.md)
and [array services](0899-arrays-retain-their-component-type.md).

## Context

The scalar compiler produces objects that can run inside a native caller.
A program with a managed heap needs an owner for storage, live references
and worker shutdown. The native host also needs to handle a failed call
without reading an unwritten result or terminating the embedding process.

## Decision

Keep the scalar entry independently linkable. Build an optional C17
runtime with Zig's C compiler and link it to the same object when a
native worker is useful. Version the service symbols. Give one launch
exclusive ownership of rpmalloc and a dedicated libuv worker. Keep the
heap private to that worker and trace only explicit roots and object
reference slots. Use a non-moving, iterative collector. Shut down the
worker and release the heap before finalizing the allocator.

## Alternatives considered

Forcing a runtime dependency into every object would burden arithmetic
callers. Replacing libc allocation would couple the lifetime of unrelated
native libraries to the worker. Conservative stack scanning cannot
distinguish a scalar payload from a managed reference reliably. Explicit
roots let a compiler declare precisely which values may be traced.

## Consequences

The host and collector can be tested independently of Java object support.
Generated code must publish all live references at a collection point
before it can use the heap. Shared Java heaps, threads and callbacks
require additional coordination. The current ABI disallows overlapping
launches and sharing objects between workers.

An application with an existing Java runtime can also call the scalar
object directly. The caller owns its result slot and translates status
codes. This boundary leaves object lifetime and exceptions on the Java
side. It provides no shared managed object representation.

[Runtime plan](../../compiler-runtime-plan.md) ·
[Host comparison](../../verification.md#compiler-host-reuse) ·
[Verification](../../verification.md#native-runtime-kernel)
