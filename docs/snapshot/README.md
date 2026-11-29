# Release staging

Between releases, put new or changed guide sections here and record the
target chapter, heading and merge order in this file. Put new architecture
decisions in `adr/` using the [decision template](../../book/src/adr/0000-template.md).
Take the next unused number across the published log, staged files and
[retired numbers](../../book/src/adr/retired.md).

The last batch has moved into the book and the changelog. The
[previous manifest](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/README.md)
records its original fragments and destinations.

## Next batch

1. Move [ADR-0757](adr/0757-the-site-pins-showcase-downloads-to-the-release.md)
   to `book/src/adr/` and add it to the release topic in the decision index.

When staging a new widget, include its guide heading, catalogue row and a
working example. Place upgrade steps in `changelog-breaking-changes.md`.
See [Preparing a release](../releasing.md#preparing-a-release).
