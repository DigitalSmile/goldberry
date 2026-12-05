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
| T-05 | Verify the packaged library in a Flatpak application. Check that granting portal access opens the granted PipeWire remote and delivers frames, and that denial reaches the application cleanly. The pinned SDL has the D-Bus portal path. [Camera guide](../../book/src/components/camera.md), [SDL PipeWire notes](../upstream/sdl-pipewire-camera-buffers.md) |
| T-20 | Finish X11 drag images, cursor feedback and incremental transfers. Handle Wayland offers that contain only custom MIME data when the target is another Goldberry window. [Drag-out follow-ups](../drag-out.md) |
| T-31 | Review the browser plan before selecting a compiler for the Phase 0 spike. [Browser target](../web-target.md#8-status-and-log) |
| T-32 | Select a private, ephemeral data store when the native web view is created on WebKitGTK, WKWebView and WebView2. Cookie deletion, cookie clearing and a user-agent override shipped in 2026.3. [Web view sign-in](../../book/src/components/content.md#signing-in-through-a-page) |
| T-17 | The platform screen-reader bridge is on hold. [Semantics](../../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md) |
| T-23 | Build a first-page thumbnail for a Tessera attachment with the optional AWT-free Java PDF engine. Use the same page API for whiteboard previews. [PDF engine plan](../pdf-engine-plan.md) |

### Desktop verification

| Request | Check |
|---------|-------|
| T-05 | Open a USB camera and headset microphone on Linux with X11 and Wayland, Windows, and macOS. Unplug and replug both while the Showcase Capture screen is open. Pick a device and mode, record a clip, and play it back. Check the macOS permission prompt and Linux's PipeWire selection. [Camera guide](../../book/src/components/camera.md) |
| T-08, T-32 | Test the JavaScript bridge, user agent on the initial request, cookie deletion and jar clearing on WKWebView and WebView2. [Web view sign-in](../../book/src/components/content.md#signing-in-through-a-page) |
| T-09, T-10 | Check keychain store, lookup and delete on macOS and Windows. Deliver a registered URL from macOS to the running app and verify its single-instance handoff. [Tessera handoff](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/gaps/answers-tessera.md) |
| T-16 | Resize a GPU video tile during a layout transition. Confirm the layer tracks the animated box. [GPU window model](../../book/src/components/gpu.md#what-the-module-does-to-a-window) |
| T-19, T-29 | Check notification activation and badge reset on Windows. Verify an unfocused global shortcut's press and release on Windows and macOS. [Global shortcuts](../../book/src/guide/input.md#global-shortcuts) |
| T-20 | Drag files and images to other apps and back into Goldberry on X11, Wayland, Windows and macOS. [Drag-out checks](../drag-out.md#desktop-checks) |
| T-25 | Verify spelling menu placement, keyboard selection and undo in native Showcase builds on Windows and macOS. [Spelling verification](../spell-checking.md#native-showcase-verification) |
| T-30 | Exercise a composited window painting in place on Metal and Direct3D 12. The upload benchmark measures the transfer path separately. [GPU follow-ups](../gpu-gaming-plan.md) |

[Original Lantern report](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/gaps/goldberry-gaps-1.md)
and [original Tessera report](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/gaps/goldberry-gaps-2.md)
record both applications' earlier pins and the original request IDs.
