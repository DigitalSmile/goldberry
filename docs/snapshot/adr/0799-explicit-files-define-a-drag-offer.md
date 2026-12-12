# ADR-0799: Explicit files define a drag offer

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0714, item D4

## Context

A picture can travel as PNG bytes to an image editor and as a named file
to a file manager. Adding a temporary PNG to an offer that already has
the exported file makes a single drag copy two pictures.

## Decision

Use the application's file list as supplied. Create a temporary PNG at
drag start only when the offer includes an image and no files. Obtain the
bytes before creating the file and remove a partial write on failure.
Keep the image supplier available for direct image requests.

## Alternatives considered

A filename extension cannot tell us which picture the application supplied.
Comparing contents would require reading the files and encoding the image
before the drag could start.

## Consequences

The same rule applies on all four desktop adapters. An application offering
an image and unrelated documents must include the exported image path
if a file manager should receive both. An image alone can still incur
encoding and disk I/O even if the user later cancels the drag.
