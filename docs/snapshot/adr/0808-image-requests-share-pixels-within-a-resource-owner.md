# ADR-0808: Image requests share pixels within a resource owner

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0807

## Context

Two plugins can both supply `classpath:logo.gif`. They can even supply
different classes with the same binary name as the resource anchor. A
loader can override equality, and an identity hash can collide. A crop
depends on the same owner as its original.

A view can also disappear before decoding finishes. Canceling its future
must leave the other views and subsequent cache hits usable.

## Decision

Scope classpath keys to the exact class loader or anchor class. Assign a
process-local number through a weak reference. Core and Widgets use the
same identity table through a qualified module export. Capture the loader
before dispatching a read. Use the scoped keys for decoded images, regions
and CSS pending and failure records.

The cache owns the decoding future. Each caller receives a dependent
copy. A byte source copies its input at construction and returns a copy
when asked for the encoded data.

## Alternatives considered

Using the address alone can return another plugin's pixels or suppress a
lookup after a miss. Strong keys would retain the owner's class loader
for the lifetime of a cache entry. A shared mutable future would allow a
caller to complete or cancel someone else's request.

## Consequences

Resource keys remain strings but only have meaning in the current process.
Looking up an owner scans the live resource owners. Each caller gets a
small future of its own while sharing the decoded pixels. The last caller
can cancel its wait and the cache can still finish the decode.
