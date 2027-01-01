# ADR-0899 — Arrays retain their component type

## Status

Accepted on 2027-01-01. Extends the [native service ABI](0894-link-native-services-through-a-small-c-abi.md).

## Context

A Java variable declared as `Throwable[]` can refer to a
`RuntimeException[]`. A store of an `Error` must fail even after the array
has passed through a helper, a branch or a clone. A bulk copy can fail
after writing some elements. Its caller can observe those writes in
a catch block.

## Decision

Use WALA's type and alias information to keep bounded, same-kind
primitive copies in independent kernels when the destination is private.
Check both ranges before forming addresses. Choose the traversal
direction to preserve unread elements on overlap. Keep the loop inline
so the object can link without a C library.

Record the component on every managed array. The runtime knows the
primitive and built-in reference kinds. The compiled module supplies
the assignability predicate for program-specific components from its
WALA hierarchy. The predicate runs synchronously without allocating.
Single stores and checked copies use the same test. When compatibility
is guaranteed, use `memmove`. Otherwise check and store in index order
until the first incompatible value. This path always has distinct arrays.

Root the source during clone allocation. Preserve the component and
copy the scalar payload and traced slots into a new object. The new
header belongs to the collector. Referenced children retain their
original identities.

## Consequences

The runtime can collect during a clone even when the source is dead
after the call. Reference slots must contain managed objects or null.
Strings and class tokens that live outside the heap need a managed
representation before they can occupy these slots. General object
cloning also requires field layout and `Cloneable` checks.

[Array services](../../../compiler/runtime/README.md#copy-and-clone-services) ·
[Verification](../../verification.md#array-copy-and-clone)
