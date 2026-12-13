# ADR-0777: Engine-backed HTML is an explicit view

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** [HTML view](../../../book/src/components/content.md#html-view)

## Context

The engine rehearsal renders offline HTML into a raster paired with a
semantics tree and link regions. It retains the parsed document through
reflow and uses a separate Linux x64 classifier. The private view accepts
ordinary links and headings, projects nested landmarks and measures its
pane independently of the window.
[Paint and layout decision](0776-html-engine-layout-can-use-the-existing-paint-surface.md) ·
[Retained document probe](../../../tooling/tools/litehtml-probe/README.md#open-the-retained-document-view)

## Decision

Expose a Java-only, opt-in widget as `dev.goldberry.html.view.HtmlLayoutView`.
`HtmlLayoutView.of(String)` takes prepared offline HTML with embedded styles.
The engine discovers the matching `goldberry-html` `natives-<target>`
classifier. The application can use `isAvailable()` to choose its own
fallback, such as `HtmlView` for selectable text. Report a missing classifier
with the dependency required on the current platform. Deliver the original
link destination through `onLink` and render failures through `onFailure`,
both on the UI thread.
Use the existing `ImageSource` to resolve prepared images on the layout
worker. Pass the original parsed name and retain hits and misses for that
document. Use the same image for intrinsic measurements and paint. A new
resolver identity replaces the retained document. The application owns the
image storage, preparation and resource lookup policy.

When an `img` is unavailable, lay out the author's alt as text in the
original element. A missing CSS image layer leaves the fill and other
layers visible. Paint available non-repeating CSS images at the engine's
resolved position and size through its clip box.

The mounted widget state measures its viewport in the layout tree and owns
one virtual worker for its retained document. The worker opens, lays out and
closes that document. Coalesce pending requests. Publish the raster, semantic
order and link regions together on the UI thread for the current request.
On unmount, discard pending delivery and schedule native close on the owner.
Keep the last painted layout through resize to preserve focus, and suspend
its link actions until the current snapshot arrives. Clear the projection
when the input document changes so focus cannot move to an unrelated link.

Scope semantic identity to the retained document. Derive link and heading
keys from the parsed document so authors can omit or repeat HTML IDs and
layout changes can preserve focus. Use clipped fragments to present one
keyboard focus target per projected link. A replacement document starts with
new identity.

Resolve clicks on the layout worker against the same fitted rounded paths the
painter uses. An overflow owner's border outline governs its own hit surface.
Its content outline clips descendant hits. Apply the clips during engine hit
testing so the stacking order can find a lower target through an exposed
corner. Restore temporary visibility flags before returning. If the hit
belongs to an anchor, deliver its original destination while the clicked
snapshot is still current. An `aria-hidden` anchor stays outside the keyboard
projection and can still be hit by the pointer. The current focus fragments
describe rectangular bounds.

## Release checks

- Preserve the bounded-pane reflow, stale completion and teardown checks
  when promoting the private rehearsal to the HTML module.
- Preserve the keyboard and pointer checks for responsive layout, wrapped
  fragments, rectangular and rounded overflow, stacking and original
  destinations.
- Preserve the prepared-image checks for intrinsic sizing, clipped
  background placement, resolver replacement and missing assets.
- Verify supported classifiers with named consumers and check the diagnostic
  when the classifier is absent. Verify the supported paint and resource
  contract in the consumer artifact before publishing the engine.
  [Staged guide](../components/content.md#engine-backed-html)
