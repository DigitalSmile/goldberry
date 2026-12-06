# Measuring an embedded page's animation rate

A page in a `web-view` draws into its own platform window. There are no pixels
for the toolkit to count, and
[`FrameStats`](../core/src/main/java/dev/goldberry/stats/FrameStats.java)
describes Goldberry's frames rather than the engine's — so when somebody reports
that "the page animates badly", nothing in the toolkit can see it.

The Showcase measures the page through its own binding.
[Probe commands and results](verification.md#embedded-web-view-animation)

## Reading the three clocks

They nest, and each one belongs to somebody different. Read them in this order.

| clock | what it is | a low reading means |
|---|---|---|
| `timer` | `setInterval(…, 4)` — a plain GLib timer source | GLib's main context is not being drained. **Goldberry's fault**, and the only one of the three it can fix |
| `timeline` | how often `document.timeline` advances — one tick per *rendering update* | the engine is being pumped and is not compositing |
| `raf` | `requestAnimationFrame` — the scripted animation controller | the engine composites and does not run the page's callbacks |

`timeline` is sampled **from the timer**, not from a frame callback. That is the
point of it: it stays readable when frame callbacks are the broken thing. With
only `raf` to go on, a stalled compositor and a dead animation controller look
identical, and they have nothing to do with each other.

The probe names the conclusion itself, as `CONTEXT_STARVED`, `RENDERING_STALLED`,
`RAF_STARVED` or `HEALTHY`.

## CSS animations

CSS animations, CSS transitions and the Web Animations API all ride the
rendering update, which works. Only `requestAnimationFrame` does not. A page
that has to animate on this engine animates in CSS:

```css
@keyframes glide {
  from { transform: translateX(0); }
  to   { transform: translateX(400px); }
}
.thing { animation: glide 2s ease-in-out infinite alternate; }
```

Most JavaScript animation libraries drive from `requestAnimationFrame`, so on
this engine they will crawl while a hand-written CSS keyframe glides. That
difference is the symptom to look for before reaching for this probe at all.
