# Limitations

<p class="gb-lede">What Goldberry does not do, in one place, and why.</p>

The gaps below are the ones an application developer meets first.

## Accessibility

| Gap | Why |
|---|---|
| Screen readers. Nothing on any platform reads the UI aloud | Every widget carries a role and an accessible name in a semantics tree, and no bridge connects that tree to a platform accessibility API |

The rest of the baseline is in place: every control is reachable by keyboard,
the focus ring is drawn, contrast meets WCAG AA, hit targets are 32 pixels,
reduced motion is honoured and text scales to 150%.

## Platforms

| Gap | Why |
|---|---|
| Windows on ARM and macOS on Intel | Four native artifacts, not six. Both targets are a shrinking share of desktops |
| A web view on Wayland | A page is a child window placed over the widget's box. Wayland allows neither reparenting a foreign surface nor placing a window where a widget is, so there the widget opens nothing and says why |

## Text

| Gap | Why |
|---|---|
| Automatic hyphenation outside English | Only English patterns ship. Soft hyphens work in any language in [document views](../components/content.md#wrapping-and-hyphenation) |
| Native preedit in password fields | Password fields display the committed text through their mask |


## Widgets and content

| Gap | Why |
|---|---|
| PDF and terminal widgets | The toolkit has no widgets for these formats |
| Full browser features in `html-view` | The document view supports a restricted author stylesheet and delegates links and images to the application. Use [the web view](../components/content.md#the-web-view) for a real browser engine |
| SVG text and external resources | SVG supports a self-contained drawing subset. Use [SVG paths](../components/drawing.md#svg-view) for text in an SVG |
| Dragging out under a headless backend | A drag outside the window needs the desktop's drag service. See [Dragging out of the window](../guide/input.md#dragging-out-of-the-window) |


## Styling and motion

| Gap | Why |
|---|---|
| Transitions on layout properties | Transitions change paint properties. An unsupported transition declaration produces a warning |
| CSS Grid and 3D transforms | Layout uses flexbox and CSS transforms are two-dimensional |
| Cursors from a stylesheet URL | Provide static cursor pictures through `Application.cursors()` |

## Build and distribution

| Gap | Why |
|---|---|
| A Gradle plugin that picks the platform's natives jar | A BOM knows versions, not platforms, and module-metadata variants cannot match a consumer that declares no operating system. An application adds the classifier jars itself |
| A Maven plugin for the weaver | `exec-maven-plugin` runs the weaver at `process-classes`, which is the phase for it ([Ahead-of-time binding](../ahead-of-time-binding.md#maven)) |

## By design

Some absences are the design rather than a gap:

- **No hand-written platform backends and no AWT bridge.** SDL3 is the
  desktop layer.
- **No expressions in markup.** A `bind=` is a dotted path. Negation, formatting
  and conditionals stay in Java, where they are testable.
- **No `repaint()` in an application.** A value that changed asks for its own
  frame.
- **No global font or icon cache.** A `Fonts` book and an `Icons` registry are
  opened by the application and closed by it, because they hold native memory.
- **No mobile or touch profile.** Desktop only.
