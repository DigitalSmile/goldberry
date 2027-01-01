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
native worker is useful. Give one launch
exclusive ownership of rpmalloc and a dedicated libuv worker. Keep the
heap private to that worker and trace only explicit roots and object
reference slots. Use a non-moving, iterative collector. Shut down the
worker and release the heap before finalizing the allocator.

Give services stable `gb_rt_*` names. Expose `gb_rt_abi_version()` for
the host to compare with its header at startup. Give each incompatible
generation one required symbol, currently `gb_rt_require_abi_1`. The
compiler calls it before using any managed service. It validates the
heap and clears the previous failure on success. That work makes the
reference survive optimization and linker section removal. Independent
kernels omit the guard. The generated `gb_managed_v1` entry has its
own calling convention and can evolve separately.

On a breaking change, advance `GB_RT_ABI_VERSION`, rename the guard
and update the emitter's expected generation together. Adding a service
leaves the generation intact when existing contracts still hold. An
object using the new service already requires its symbol at link time.

## Alternatives considered

Versioning every service makes an incompatible change rename unrelated
functions. A startup query alone lets an incompatible managed object
link. A function table would require indirect calls for fixed services.
One required symbol preserves direct calls on all target formats.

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
[ABI checks](../../verification.md#runtime-abi-guard) ·
[Initial runtime](../../verification.md#native-runtime-kernel)
