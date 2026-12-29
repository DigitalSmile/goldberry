# Goldberry Design System

Companion to `ARCHITECTURE.md`, `core-widgets.md`, `content-widgets.md`. Defines the visual and interaction language every built-in widget implements and every Goldberry app inherits by default.

**Relationship to the Macaw Design System (MDS).** GDS is MDS restated at toolkit scope. Same tokens, materials, metrics, and rules; what's removed is OS-only territory (system dialogs, shell surfaces, portal IPC). On Scarlet Macaw OS, the theme layer maps `--os-*` alias tokens onto `--gb-*` one-to-one, so OS apps and standalone Goldberry apps are pixel-identical. GDS versions together with the KDL markup schema; alias tokens and component contracts are the stable tier.

---

## 1. Foundations

### 1.1 Principles

1. **Desktop input.** Size controls for a mouse and keyboard. See §1.3 for density exceptions.
2. **Opaque-first.** Every surface is designed opaque; frost is an enhancement layer that can always fall back.
3. **Token or extend.** If a screen needs a value that isn't a token or a component that isn't in the canon, the system gets extended deliberately — the screen doesn't improvise.
4. **Keyboard operation.** Give actions a keyboard path and show the current target. Check each supported composite with its actual keys.
5. **Deterministic.** Use embedded fonts, CPU rasterization and token-driven colour. Golden-image tests compare the rendered result with the tolerances of each test lane.

### 1.2 Color

Raw palette: Nord, exposed as theme-invariant `--nord0…--nord15`. Widgets never consume raw palette — only **semantic alias tokens** (the `--gb-*` custom properties in the Nord theme resources).

Rules:

- Aurora hues (`nord11–15`) appear **only with semantic meaning** (danger/warning/success/info, chart series) or in expressive surfaces (about pages, empty-state art) — never as decoration on controls.
- Check normal text against its final background at **4.5:1**, including hover and press. The stock tests apply that floor to every rank. The large-text threshold for the 3:1 alternative is 18 pt regular or 14 pt bold, approximately 24 or 18.67 CSS px respectively. [Text contrast](https://www.w3.org/WAI/WCAG22/Understanding/contrast-minimum.html)
- Use **3:1** for marks and edges needed to identify a control or state. Decorative separators and surface changes can be subtler. A live command keeps its text contrast even when it represents hidden data. [Non-text contrast](https://www.w3.org/WAI/WCAG22/Understanding/non-text-contrast.html)
- Use `--gb-accent-text` for standalone accent labels and `--gb-accent` for marks. Use the primary button pair on accent fills that carry text. Semantic fills have matching badge ink. Use the status `-line` role for a mark on a neutral surface and `-text` for small coloured text. A tinted message keeps its own fill and ink.
- Neutral controls use the `--gb-control-bg` ramp through component aliases. Check their silhouette on the canvas, panel and raised surface. Use the separate `--gb-ink-hover` and `--gb-ink-active` washes for outlined actions and links. A popup needs its own physical inheritance chain for local overrides.
- The toolkit ships light and dark Nord themes. Applications can follow the desktop setting through the host's system-theme API. [Themes](../book/src/guide/styling.md#themes-density-and-scrollbars)

### 1.3 Spacing and sizing

- Use a 4 px base for page spacing and the ramp `2, 4, 8, 12, 16, 20, 24, 32, 40, 48, 64`. Component geometry, hairlines and optical adjustments can use other values, including the 6 px icon gap.
- Component padding defaults **8 / 12**; gap between related controls **8**; between groups **16**; window content margins **16** (compact windows) / **24** (regular).
- Aim for a 32×32 logical pixel hit area in regular desktop layouts. Compact controls use 28 px, list rows 26 px and chips start at 24 px in either density. A checkbox glyph stays 16 px inside its larger target.
- **Density:** `--gb-density` `regular` (default) | `compact` — control heights 32 / 28, list rows 32 / 26. A user preference applied app-wide; token-conformant apps adapt with zero code.

### 1.4 Typography

The UI face is **Inter** and the code face is **JetBrains Mono**.
The optional `goldberry-emoji` artifact adds **Noto Color Emoji**. An
application or service can supply fallback faces to cover additional glyphs.
All sizes are logical pixels. [Fonts and fallback](../book/src/guide/text.md#faces-fonts-and-the-book)

Inter ships as **four faces**: 400 and 600, each upright and italic. A weight is a face here rather than a variable-font axis (ADR-0066) and an italic is a face for the same reason one step on — Inter's italic is drawn, not slanted ([ADR-0323](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0323-an-italic-is-a-face-and-the-matrix-closes.md)). The tokens below name the two weights; `font-style: italic` is written where emphasis is meant, and `font-style: oblique` is refused because nothing here shears a glyph. CSS text decoration supports lines with colour and style, including wavy spelling underlines. [Text styles](../book/src/guide/styling.md#text-flow)

| Token         | Font              | Size/Line | Use |
|---------------|-------------------|-----------|-----|
| `display`     | Inter 600         | 30/36     | Large titles, empty states |
| `title`       | Inter 600         | 22/28     | Window/page titles |
| `heading`     | Inter 600         | 17/22     | Section headers |
| `body`        | Inter 400         | 15/20     | Default UI text |
| `body-strong` | Inter 600         | 15/20     | Emphasis, buttons |
| `caption`     | Inter 400         | 13/16     | Secondary metadata |
| `mono`        | JetBrains Mono 400| 15/20     | Code, terminal |

The font-book renderer sets the distance between baselines from scaled
CSS `line-height`. Share the difference from the font's natural line
height equally above and below its glyphs. Align a number and its unit
on their first baselines. Centre independent controls in a toolbar.
[Text alignment](verification.md#text-alignment)

Exercise text scale separately from display scale. Keep room for the resolved line, glyph ink and insets even when that exceeds a density's base height. Horizontal captions follow the first value baseline. Help and validation lines belong below the value. The [acceptance matrix](verification.md#default-theme-acceptance) uses bundled faces. System fonts can change the metrics.

### 1.5 Shape, elevation, materials

**Radii:** `4` (inputs, small controls) · `8` (buttons, cards) · `12` (dialogs, popovers, frost panels) · `full` (pills, badges, scrollbar thumbs).

**Elevation**
- `0` covers plain sections grouped by headings and spacing, and contained regions with quiet edges.
- `1` lifts an interactive card on hover with a `0 2px 8px` shadow.
- `2` separates dialogs with a `0 8px 32px` shadow and veil scrim.
- `3` is reserved for objects being dragged.

**Use whole shadow tokens.** Both themes provide `--gb-elevation-1`,
`--gb-elevation-2` and `--gb-elevation-3`. Use `box-shadow: var(--gb-elevation-2)`
for an overlay and level 3 for a dragged object. The two themes share the
same geometry. The dark theme needs roughly two and a half times the opacity
to keep a soft shadow visible on nord-0.
[Shadow geometry](../book/src/adr/0310-a-shadow-is-a-stack-of-rectangles.md)

The blur is drawn as a stack of nested rounded-rectangle fills rather than a real Gaussian: the rasterizer has no blur, and a one-pixel band is a gradient. The shadow is painted **under** the box rather than knocked out of it, which differs from CSS only where a background is translucent — see the ADR.

Menus, tooltips and popovers can use an edge inside their native popup window. A shadow extending beyond that window would be clipped. Static cards have no shadow. Dialogs, tours and toasts use level 2.

**Materials — three, only three:**

| Material | Dark recipe | Light recipe | Used by |
|----------|-------------|--------------|---------|
| `opaque` | solid alias surfaces | solid alias surfaces | default for all content |
| `frost`  | backdrop blur 24px + nord1 @ 78% + saturation ×1.1 | blur 24px + white @ 72% + saturation ×1.1 | optional overlay and sidebar surfaces |
| `veil`   | black @ 40% | black @ 30% | scrim behind elevation-2 overlays |

Author frost on the target box with a translucent background and
`backdrop-filter`. A box over a GPU layer uses its opaque background fallback.
Offer an opaque treatment under `prefers-reduced-transparency: reduce`.
Text on the material must meet 4.5:1 against its worst-case backdrop.
[Backdrop filters](../book/src/guide/styling.md#border-outline-and-shadow)

### 1.6 Iconography

Lucide, 24×24 grid, 2px stroke. Display sizes **16 / 20 / 24**, tinted by `color` (inherits text color). Icons beside text are optically centered on the cap height; icon-only buttons require an accessible name. App icon packs must match the grid and stroke to sit in the canon.

### 1.7 Motion

**Tokens.** Three durations, exposed as CSS variables and used by every built-in transition:

| Token | Value | Used for |
|-------|-------|----------|
| `--gb-motion-fast`    | 100ms | state feedback: hover, check, selection, value steps |
| `--gb-motion-base`    | 160ms | component transitions: popover, tooltip, tabs, toggle |
| `--gb-motion-overlay` | 240ms | overlays: dialog, toast, programmatic scroll |

**Easing keywords** (the CSS subset accepts these, not raw beziers): `ease-enter` = `cubic-bezier(0.2, 0, 0, 1)` (decelerate), `ease-exit` = `cubic-bezier(0.4, 0, 1, 1)` (accelerate), `linear` (continuous indicators only). No bounce or overshoot in system components. CSS's own keywords are read onto these curves rather than refused: `ease`, `ease-out` and `ease-in-out` run as `ease-enter`, `ease-in` as `ease-exit` (ADR-0527). A `cubic-bezier()` or `steps()` in a shorthand drops itself with a warning and the declaration runs on `ease-enter`.

**How it works** (mechanics; details in ARCHITECTURE §5):

- **Implicit = CSS transitions.** When style resolution changes a whitelisted property on a node whose style declares a `transition` for it, the value doesn't snap — a transition (start, target, duration, easing, start time) registers with the frame clock. Animated values live in a per-node **animation overlay** applied at paint time, never written back into computed style, so style recomputation and animation can't fight. Retargeting mid-flight starts from the *current animated value* — values never jump.
- **Whitelist = compositor-cheap properties only:** `opacity`, `transform` (translate/scale/rotate), `background-color`, `border-color`, `color`. **Layout properties never transition** — animating width/height would run Yoga per frame; the few sanctioned movement effects (tab indicator, toast reflow) are done with transforms.
- **Layer promotion.** A node animating `opacity`/`transform` is promoted to a repaint-boundary layer for the animation's duration: content rasterizes once, per-frame cost is compositing only — this is what makes animation cheap on a CPU renderer. Color transitions repaint their (small) layer per frame.
- **Interpolation:** colors in **OKLCH** (no gray dead zones, matches the ramp utility); lengths linear; transforms interpolated per component.
- **Entering = `@starting-style`.** An element's first styled frame starts no transition, so a window does not fade every control in as it opens, unless a `@starting-style` rule matches it. Then its declared transitions run from that style. `button[float]` enters this way ([ADR-0352](../book/src/adr/0352-an-element-enters-from-its-starting-style.md)).
- **Authored = `@keyframes`.** A named sequence run by `animation`, with CSS's delay, iteration, direction and fill, on the same frame clock and whitelist, beneath transitions. For applications: rule 4 below still keeps the toolkit's own sheets free of loops, and reduced motion drops keyframe animations entirely ([ADR-0353](../book/src/adr/0353-a-stylesheet-may-name-keyframes.md)).
- **Explicit = asking the host for frames.** There is no `AnimationController`. ADR-0081 refused a per-element controller for `spinner` and indeterminate progress — a loop that never ends has nothing to remember, and a controller would put two spinners permanently out of phase — and ADR-0178 refused one for a toast's reflow, where the interruption turned out to be three lines of arithmetic. What survived both refusals is `Departure`, which owns a timer and an ordering rather than a value or a clock, and `isAnimating()`, by which a widget asks the frame clock to keep coming. An application animating a `canvas` does the same thing.
- **Enter/exit lifecycle.** Overlays (menu, popover, tooltip, dialog, toast) run `opening → open → closing → removed`: the element stays mounted through `closing`, **input is disabled the instant closing starts** (no ghost clicks), removal fires on animation end. Interruptions reverse from current progress, never restart.
- **Frame-rate independent and testable.** Animations are functions of the frame timestamp, not frame counts; the headless backend uses a virtual clock (`clock.advance(160)`), so golden-image tests can snapshot any mid-animation frame deterministically. The frame loop is fully idle when no animation is active — no polling, no battery cost.

**Rules (testable, gallery-enforced):**

1. **Input feedback is instant.** Press states apply in 0ms (release fades out in `fast`); drags (slider, knob, fader, splitter, scroll) track the pointer 1:1 — animation never lags input.
2. **Exits are faster than enters.** Every exit uses a shorter duration and `ease-exit`.
3. **Focus is never delayed.** The focus ring appears instantly; only its disappearance may fade.
4. **Nothing loops** except explicit continuous indicators (indeterminate progress, spinner) — and, when `goldberry-vector` lands (`content-widgets.md` §7), Lottie content.
5. **Motion is meaning** — enter/exit, state confirmation, spatial continuity; never idle decoration.
6. **`prefers-reduced-motion`:** all transitions collapse to 0ms; `@keyframes` animations do not run; loops become opacity pulses; programmatic scroll jumps. An animated image holds its first frame while reduced motion is requested. [Vector animation](../book/src/components/drawing.md#vector-animations)

---

## 2. Interaction

### 2.1 States

Exercise rest, hover, press, keyboard focus and disabled states where supported. Test combinations through the actual cascade. Change the foreground with the fill if contrast requires it.

| Combination | Expected appearance |
|---|---|
| Checked or mixed and hovered | The tree and checkbox share the checked feedback pair. The switch thumb contrasts with its track. |
| Selected and semantic | A chip keeps its status fill and carries a selection edge. Disabled chips retain both cues at 45% opacity and refuse activation. |
| Selected and targeted | The selected day or time value uses paired accent ink and fill. A contrasting inset ring identifies the roving target. |
| Invalid and focused | Keep the validation edge. Add a focus ring to identify the active editor. |
| Hidden series | Dim the chart swatch. Keep the enabled legend label at full opacity. |

### 2.2 Focus

- Use one focus owner per window. Editors show an active border for pointer and keyboard focus. Read-only editors remain selectable with a clear fill. Keyboard focus adds a 2 px ring at a 2 px offset. A composite may instead outline its active member inside the cell.
- Tab order = document order unless `tab-index` overrides; composites (radio groups, menus, lists, tabs) are one Tab stop with roving arrow-key focus inside.
- Overlays wrap a `focus-scope`: trap while open, restore on close.

### 2.3 Keyboard and platform conventions

- Accelerators use the **platform primary modifier** (`Cmd` on macOS, `Ctrl` elsewhere) via one `Shortcut` abstraction; menus display the platform's notation.
- A dialog orders auxiliary, dismissive, destructive and affirmative actions. Emphasis and the Enter default can be set independently. Affirmative actions keep their primary and Enter defaults. Destructive actions default to secondary danger styling. Escape uses the dismiss handler or dismissive action. An editor or a button reached by Tab can consume Enter.
- Text editing follows platform bindings (Home/End vs `Cmd`+arrows), supplied by the backend's key translation.

### 2.4 Scrolling and scrollbars

- **Overlay auto-hiding scrollbars** by default: 4px thumb → 6px with visible track on hover, accent color while dragging, fade after 800ms idle. `full`-radius thumb.
- **"Always show scroll bars"** app/user setting swaps to a classic reserved **12px gutter** — components must survive the gutter appearing (layout, not overlay). Apply the `Scrollbars.ALWAYS` token stylesheet after the density ([ADR-0364](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0364-always-shown-scroll-bars-are-a-token-sheet.md)).
- Wheel and touchpad deltas retain fractions of a line. Track clicks page by a viewport. [Scroll input and keyboard](../book/src/layout/scroll.md#the-wheel)
- **Hard edges, no overscroll bounce.** Scroll-chaining: inner scroller consumes until its edge, then chains to the ancestor — but never chains out of a menu or popover.
- Nested same-axis scrollers are banned in the canon.

---

## 3. Component metrics

Behavior and API live in `core-widgets.md`; GDS pins the numbers. Metrics ship as **component-token defaults** (`--gb-button-height` etc.); app stylesheets may override component tokens, never structure. Heights at `regular` density (compact in parentheses).

| Component | Metrics |
|-----------|---------|
| `button` | Base height 32 (28), insets 2 by 12, icon gap 6, radius 8, `body-strong`. A constrained label ellipsizes on one line and keeps its semantic name. Use `.multiline` to wrap and grow. |
| `text-input` / `select` | Base height 32 (28), insets 2 by 8, radius 4, `body`. Use `--gb-field-border` on `--gb-surface-sunken`. Reserve room for the scaled line plus insets and border. |
| `text-area` | min-height 64; padding 8; radius 4 |
| `image` | natural size unless given one; loading and error fill `--gb-surface-2`, radius 4; error: min 40×40, padding 8, gap 4, Lucide `image-off` 20 over the alt text in `caption` and `--gb-text-muted` ([ADR-0358](../book/src/adr/0358-an-image-loads-off-the-frame-and-is-its-own-size.md)) |
| `checkbox` / `radio` | Glyph 16, minimum height 32 (28), label gap 8. Allow long labels and inline radio groups to wrap. |
| `toggle` | Track 36×20, thumb 16, travel 16. The label can wrap above the minimum height of 32 (28). |
| `slider` | track 4; thumb 16 (`full` radius); hit ≥32 cross-axis. A thumb is a disc with a **1px edge**, and it needs both: it is centred on the value, so it lies half over the accent fill and half over the bare groove, and no single colour clears §1.2's 3:1 against both — the light theme's white fill is 1.35:1 on its groove, and every fill dark enough to clear that is within a hair of the accent fill's own luminance. The fill answers the accent, the edge (`--gb-slider-thumb-border`) answers the groove, and a theme whose fill already clears its groove sets the edge to `transparent` rather than inventing a decorative one ([ADR-0429](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0429-a-light-themes-thumb-is-a-disc-with-an-edge.md)) |
| `knob` | diameters 32 / 48; arc 270° (travel starts at 7:30); dial inset 5 from the ring; pointer line 0.35→0.78 of the dial radius, 2px; value drag 200px per full range, ×0.1 with fine modifier; click on the ring positions the value, click on the dial grabs it — see ADR-0090 |
| `menu` row | height 28 (24); padding-x 12; icon column 20; accelerator right-aligned `caption` |
| `tooltip` | Use 8 px vertical and 12 px horizontal padding from the spacing scale, a 4 px radius and the `caption` rank. Show after 500 ms and allow 100 ms when moving between targets. [ADR-0263](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0263-three-numbers-in-one-row-and-nothing-watching.md) · [ADR-0380](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0380-the-tooltip-row-is-what-ships.md) |
| `dialog` | padding 24; title `title`; action bar gap 8, top margin 24; min width 320, max 80% window |
| `toast` | width 360; padding 12/16; radius 8; timeout 5s default, hover-pauses |
| `tabs` | Tab height 32 (28), horizontal inset 12, active text in `--gb-accent-text` and 2 px underline in `--gb-accent`. |
| `panel` / `card` | Contained surfaces, radius 8. Card padding 12, gap 8. Interactive cards lift on hover. |
| `masonry` | gap 12 on both axes, at both densities — the wall's gap and a column's are the same distance and `controls.css` writes one number; no padding, no fill, no edge — it is an arrangement and draws nothing. `min-column-width` **320** is the default responsive width, which is a card that holds a line of prose at `body` without hyphenating; a `masonry` that names neither `columns` nor `min-column-width` gets it. Columns are equal width: the leftover from an uneven division goes to the gaps, not to one wider column, because a wall with one odd column reads as a mistake |
| `list` row | height 32 (26); padding-x 12; selection = `--gb-selection` full-row |
| `table` | header height 36 (30); row = `list` row metrics; cell padding-x 12; gap between columns 0 — a cell's padding is the gutter; 1px `--gb-border` under the header and none between rows; sort caret 12 in the header, trailing the label |
| `progress` | track height 4; radius `full` |
| `badge` | base height 20, growing with the caption, **min-width 20**; padding-x **4**; radius `full`; `caption`; filled variants pin their own foreground per §1.2's 4.5:1 floor — see ADR-0087. The minimum *is* the height, because equal width and height inside a `full` radius is what makes a one-digit chip a circle rather than a stadium; the padding is 4 and not §1.3's component default of 8 because `8 + a caption digit + 8` is 23 in a 20-tall box, so a badge with the default padding can never be round however large its minimum ([ADR-0259](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0259-a-badge-with-one-digit-is-a-circle.md)) |
| `chip` | Minimum height 24, insets including the border 2 by 8, full radius, `body`, gap 6, dot 6, dismiss icon 12. Use paired foreground on a fill and the line role for outlined dots. Wrap the row to preserve each label. |
| `level-meter` (mic) | segment width 3, gap 1; peak-hold 1.5s |
| `link` | `body` with an underline on hover and `:focus-visible`. The external icon is 12 px with a 4 px gap. Visited links use `--gb-text-muted`. [Link guide](../book/src/components/text.md#link) |
| `segmented` | Base height 32 (28), segment padding-x 12, outer radius 8, 1 px `--gb-border` edge and divider, `body-strong`. Inset segments by the border width. Use radius 7 at the outer ends of the segments and indicator and 0 between segments. Fill the available width with equal segments so the indicator can move in percentage steps. Fade dividers next to the selection. [ADR-0217](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0217-a-segmented-control-is-joined-again.md) · [ADR-0097](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0097-a-selection-that-travels-needs-a-geometry.md) · [ADR-0099](../book/src/adr/0099-an-indicator-travels-on-a-grid.md) · [ADR-0216](../book/src/adr/0216-a-corner-is-four-numbers-and-a-lint-reads-values-too.md) |
| `button.link` | Transparent fill, `--gb-button-link-text`, horizontal inset 4, `body`, shared ink feedback washes. |
| `button.outlined` | 1 px field or semantic edge, clear fill, same size as a standard button. |
| `button.square` / `.circle` | radius 0 / `full`; a circle is `--gb-button-height` square |
| `button[float]` | offset 24 from both window edges; elevation 1; icon-only ⇒ 48 square |
| `date-picker` / `time-picker` | field = `text-input`; popup radius 12, padding 8; day cell 32 square, radius `full` |
| `time-picker` wheels | Each wheel shows five rows at list-row height and keeps the current value in the middle. Left and Right move the inset ring between wheels, Up and Down change the value. |
| `calendar` | day cell 32 (28) square; header row `caption` in `--gb-text-muted`; grid gap 0; radius `full` on the selected day, range ends only |
| `calendar-header` | Set the month row to `--gb-control-height` and centre the `body-strong` label. Previous and next buttons are 32 (28) square with radius `full`, `--gb-text-muted` ink and an `--gb-overlay-hover` wash. Keep one Tab stop on the grid. Page Up and Page Down change month. [ADR-0274](../book/src/adr/0274-a-calendar-is-told-what-day-it-is.md) |
| `color-picker` | Swatch 24, radius 4, plane 200×160 at both densities, preset swatch 20 and gap 4. Hue and alpha use slider metrics with 12 px ramps so users can read the colour range. Preserve plane size for precise dragging. [ADR-0276](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0276-a-plane-is-hsv-and-the-hex-is-the-value.md) |
| `code-input` | box 40×48 (36×44); gap 8; radius 4; `title`, centred; group gap 16 at the midpoint when `length` is even |
| `breadcrumbs` | Height 24, `body`, 16×16 `chevron-right` in `--gb-text-muted` and gap 4. A crumb is 20 tall with padding-x 4 and radius 4. Use strong weight and full ink for the current crumb with no fill or hover. Keep one row and use an overflow menu after four crumbs. [ADR-0306](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0306-the-last-crumb-is-where-you-are.md) |
| `steps` | Marker 24 or the scaled body line when taller, radius `full`, ring 2 px, connector 2 px, label `body-strong`, description `caption`, horizontal gap 12 and vertical gap 8. Centre the label on the marker. Use the primary pair for current, success and danger badge pairs for the tick and cross, and a ring alone for upcoming. Vertical connectors are 16 tall and stay centred under the marker. [ADR-0344](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0344-a-list-of-steps-writes-where-each-one-stands.md) |
| `wizard` | Place `steps` above `wizard-content` with 24 between them. The content grows and leaves 12 between children. Use the `dialog-actions` row for `wizard-actions` with gap 8 and top margin 24. [ADR-0344](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0344-a-list-of-steps-writes-where-each-one-stands.md) |
| `collapse` | header height 40 (36); padding-x 12; chevron 16; body padding 12; 1px `--gb-border` between siblings |
| `carousel` | dot 8, gap 8, active `--gb-accent`; prev/next = `button.ghost.circle`; content padding 0 |
| `statistic` | value `display`, label `caption` in `--gb-text-muted`, delta `body-strong`; gap 4; sparkline 64×24 |
| `skeleton` | radius 4 (`full` for `circle`); text line height = its token's line-height, last line 60% width; pulse 1.2s `linear` |
| `message` | padding 12/16; radius 8; icon 20 with gap 12; 1px border and a 4% tint of its `kind` colour |
| `tour` | popover radius 12, padding 16, max width 320; veil per §1.5; target cut-out inset −4 with radius 8 |
| `tree` row | `list` row metrics; indent 20 per level; chevron 16 in the indent gutter |
| `timeline` | Use a 20 px rail with a 2 px `--gb-border` axis, a 12 px round marker or a 20 px icon disc, and `caption` timestamps. Centre the marker in a cell of height `--gb-line-body`. Use a 2 px `--gb-border-strong` ring for pending. Put 16 px of bottom padding on each body so the line stays continuous. [ADR-0345](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0345-a-timeline-is-a-list-whose-line-goes-on.md) |
| `affix` | no metrics of its own; `:affixed` adds elevation 1 |

---

### 3.1 Component animation specs

Durations reference §1.7 tokens (`fast`/`base`/`overlay`); enters use `ease-enter`, exits `ease-exit` unless noted. Anything not listed does not animate.

| Component | Trigger → what animates |
|-----------|--------------------------|
| all controls | hover: `background-color` fast · press: **instant in**, fast out · disabled: `opacity` fast |
| `checkbox` / `radio` | check/dot: scale 0.6→1 + `opacity`, base · color fast |
| `toggle` | thumb `translate` base; track color base (same clock — they arrive together) |
| `slider` / `knob` / `fader` | drag: **1:1, no animation** · keyboard/programmatic value step: fast |
| focus ring | in: **instant** · out: `opacity` fast |
| `tooltip` | in (after 500ms delay): `opacity` + 2px rise, fast · out: `opacity` 80ms · move-between: instant reposition, never slides |
| `popover` / `menu` / `select` popup | in: `opacity` 0→1, `translateY` −4→0, `scale` 0.98→1 from anchor origin, base · out: `opacity` fast |
| `dialog` | in: veil `opacity` overlay + panel `opacity` & `scale` 0.96→1, overlay · out: base, reverse |
| `toast` | in: slide 16px from edge + `opacity`, overlay · out: `opacity` base · **siblings reflow via `translate`** base (explicit controller — the one sanctioned movement effect, transforms not layout) |
| `tabs` | active indicator `translate`+width between tabs, base · panel: `opacity` cross-fade fast |
| `progress` (determinate) | value change: fill base |
| `progress` (indeterminate) | sweep loop 1.2s `linear` · reduced-motion: opacity pulse 1.2s |
| `spinner` | rotation 900ms `linear` loop · reduced-motion: opacity pulse |
| `scroll` | wheel/drag: direct · `scrollIntoView` / programmatic: overlay duration |
| `list` | selection/hover: `background-color` fast · item add/remove: none in v1 (deferred with virtualization) |
| `table` | `list`'s row transitions · sort change: none — the rows are re-ordered by the application and a row that travelled would be a row the model no longer has in that place · column resize: 1:1, like `split-pane`'s drag |
| `split-pane` | drag: 1:1 · collapse/expand: instant in v1 |
| frost surfaces | fade in/out as whole layers with their component; **blur radius never animates** |
| `camera-view` / meters | live content is data, not motion — permission-state placeholders cross-fade fast |
| `link` | The underline uses the fast opacity transition. Its geometry stays in the layout. |
| `segmented` | selection indicator `translate` between segments, base · selected label `color`, base (**same clock — they arrive together**) · hover/press wash, fast. The `width` half of this row is gone and cannot come back: it is not on §1.7's whitelist, and on a grid every cell is the same size so there is nothing for a width to move ([ADR-0099](../book/src/adr/0099-an-indicator-travels-on-a-grid.md)) |
| `button[float]` | in: `opacity` + `scale` 0.9→1, base · out: reverse, fast |
| `date-picker` / `color-picker` / autocomplete popup | as `popover` |
| `calendar` | month change: content `opacity` cross-fade fast — **never a slide**, because the grid is the same shape and sliding it implies the days moved |
| `code-input` | focus moves between boxes: ring is instant per §1.7 rule 3; no travel effect |
| `steps` | Marker fill, foreground and border use the fast duration. Connector fill uses the base duration. [Steps guide](../book/src/components/navigation.md#steps) |
| `collapse` | chevron `rotate` base; body **does not animate** — height is not on the whitelist (§1.7) and the body is unmounted while closed |
| `carousel` | slide change: `translate` base, `ease-enter` · auto-advance suspended on hover, on focus within, and under reduced motion |
| `skeleton` | opacity pulse 1.2s `linear` loop — the one decoration allowed to loop (§1.7 rule 4) · reduced-motion: holds at its dimmest |
| `message` | in: `opacity` + 2px rise, base · out: `opacity` fast · siblings reflow via `translate`, like `toast` |
| `tour` | stop change: veil cut-out `translate`+size base, popover as `popover`; the target scrolls into view *before* the popover moves |
| `tree` | expand/collapse: chevron `rotate` base; rows do not animate in or out (as `list`) |
| `affix` | detach/attach: `opacity` on the elevation shadow, fast — the child itself never animates position |

## 4. Accessibility baseline

Apply the contrast floors in §1.2, preserve keyboard operation and support
layouts through 150% text scale. Honour reduced motion and provide opaque
materials for reduced transparency. Reserve the scroll gutter and use a
32 px target where the control design calls for it.
[Accessibility checks](verification.md#widget-accessibility-and-layout) ·
[Input guide](../book/src/guide/input.md),
[Semantics decision](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md)

## 5. Governance

GDS versions with the KDL markup schema. Stable tier: alias tokens, the three materials, component contracts and metrics tables. Visual details may evolve within a major version. A new widget enters the canon only with a `core-widgets.md`-format spec (behavior, states, keyboard, semantics) **and** a §3 metrics row **and** gallery coverage in both themes — before code. The rule that keeps the system alive is Principle 3: token or extend, never improvise.
