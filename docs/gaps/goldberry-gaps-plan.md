# Downstream gaps

This checklist tracks what remains from the Lantern and Tessera reviews.
Goldberry 2026.3 shipped ten of Lantern's requests and addressed the other
two through packaging guidance and a decision to leave renderer-free font
measurement out of scope. Tessera's released features and integration notes
are listed in its reply. [Lantern handoff](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/gaps/answers-lantern.md),
[Tessera handoff](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/gaps/answers-tessera.md), [2026.3 release](https://github.com/DigitalSmile/goldberry/releases/tag/v2026.3)

## Open work

### Implementation and research

| Request | Remaining work |
|---------|----------------|
| T-20 | Finish X11 drag images, cursor feedback and incremental transfers. Handle Wayland offers that contain only custom MIME data when the target is another Goldberry window. [Drag-out follow-ups](../drag-out.md) |
| T-31 | Review the browser plan before selecting a compiler for the Phase 0 spike. [Browser target](../web-target.md#8-status-and-log) |
| T-32 | Select a private, ephemeral data store when the native web view is created on WebKitGTK, WKWebView and WebView2. Cookie deletion, cookie clearing and a user-agent override shipped in 2026.3. [Web view sign-in](../../book/src/components/content.md#signing-in-through-a-page) |
| T-17 | The platform screen-reader bridge is on hold. [Semantics](../../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md) |
| T-23 | Build a first-page thumbnail for a Tessera attachment with the optional AWT-free Java PDF engine. Use the same page API for whiteboard previews. [PDF engine plan](../pdf-engine-plan.md) |

[Project verification](../verification.md#downstream-desktop-verification)

[Original Lantern report](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/gaps/goldberry-gaps-1.md)
and [original Tessera report](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/gaps/goldberry-gaps-2.md)
record both applications' earlier pins and the original request IDs.
