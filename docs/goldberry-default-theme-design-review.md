# Goldberry default theme: deeper design and implementation review

**Updated:** 15 December 2026\
**Scope:** Default Nord dark and light themes, stock widgets, component states, typography and density, Showcase composition, and visual acceptance checks\
**Executed/source baseline:** [a823be98c4e33a923db04ed56c55e77e7c494f88][revision]\
**Current master checked:** [8286043f0d2b9855d4676ccbc47d5a1abbafcf87][current-revision]. The six intervening commits do not change the reviewed theme, widget, renderer, typography or relevant Showcase files. The native experiments use matching baseline binaries, not a claimed rebuild of the latest commit.

## Implementation

The review below records the original baseline. The 29 December implementation
keeps Nord and the bundled typefaces. [ADR-0866](snapshot/adr/0866-stock-controls-preserve-independent-state-cues.md)
records the decisions, [the guide](snapshot/guide/default-theme.md) shows
the new workflows, and [verification](verification.md#default-theme-acceptance)
records the checks and their limits.

The [text alignment follow-up](verification.md#text-alignment) covers
line spacing, the first baseline, narrow and enlarged controls, composition
and selection in editors, and percentage padding. [ADR-0867](snapshot/adr/0867-layout-and-paint-share-the-text-line.md)
records the shared metrics and native callback contract.

| Stage | Findings | Evidence |
|---|---|---|
| 1. Correctness | F2–4, F7, F10–13 | Constrained labels and overrun regressions, explicit header IDs, checked and selected state tests |
| 2. Component contracts | F1, F5–6, F14–16 | [Design system](design-system.md), field ink comparisons, routed dialog and chart tests |
| 3. Hierarchy | F8–9 | [Journey planner](snapshot/guide/default-theme.md#journey-planner), visible cards without resting shadows, optional notes and section navigation |
| 4. Acceptance | F10 and the combined cases | [Surface and workflow renders](verification.md#default-theme-acceptance) |

## Executive assessment

**Yes, some of the unpolished appearance comes from widget implementation defects. The larger cause is that Goldberry does not yet consistently preserve its design rules when components, parent surfaces, interaction states and user settings combine.** Nord is a useful foundation; replacing the palette or fonts would leave the most consequential defects in place.

The deeper research adds actual native rendering and actual CSS resolution to the first review. It establishes problems at several levels:

| Level | Concrete evidence | Implication |
| --- | --- | --- |
| Widget text layout | A constrained button paints a multiline label outside its fixed height; CSS nowrap/ellipsis does not reach that label | A widget code change is needed, followed by an explicit one-line/multiline contract |
| Combined state styling | A tree checkbox loses its checked fill on hover; semantic chips lose selection or combine the wrong ink and fill | A palette-only adjustment cannot repair the cascade |
| Theme role mapping | Dark neutral controls share the raised-card fill; light small accent text and several status marks use unsuitable pairs | Separate role usage and parent-surface compatibility |
| Geometry | Compact 150% inputs clip a small part of accented glyphs; horizontal labels do not follow the value baseline | Treat density and text scale as one geometry contract |
| Interaction meaning | Time-wheel focus merges into selected fill; dialog roles couple visual emphasis and Enter behavior | Make active target and action meaning explicit |
| Screen composition | Repeated elevated cards, descriptions and navigation layers compete with the working UI | Add calmer application patterns alongside the exhaustive catalogue |
| Verification | Visibly overflowing buttons return an empty overrun list; isolated color-pair tests miss actual combinations | Test the rendered component in context, including intended failure cases |

The default theme should communicate a clear order: content, available actions, current state, and supporting information. In the current Showcase, static containers and explanatory copy often carry more visual weight than the controls inside them. Some controls then lose their silhouette or state distinction exactly where they are demonstrated. This combination is a plausible explanation for the overall feeling of low polish; it is a design judgment grounded in the inspected screens, not a measured user-preference result.

I recommend retaining Inter, JetBrains Mono, the Nord hue family, the regular/compact modes, and the existing theme infrastructure. Concentrate first on the verified widget/state defects, then on surface roles, then on screen composition. The evidence does not establish that Yoga, the font shaper or Blend2D must be replaced.

## What became clearer after the first review

| Earlier assessment | Deeper result |
| --- | --- |
| Long button labels were a source-derived risk | Reproduced with the native renderer in both themes; CSS-only nowrap/ellipsis did not correct it |
| Compact 150% text had line-box pressure | Reproduced top-accent clipping for a specific accented string, with a taller reference control; ordinary unaccented text is not claimed to fail universally |
| Horizontal label alignment was fragile | Native geometry and font metrics quantify the baseline drift |
| Pointer focus was inferred from source | Native pointer/keyboard experiments confirm the distinction in outer field treatment |
| Color findings were source calculations | Added a 156-row actual StyleResolver probe using real widgets and controlled state combinations |
| Tests had inferred coverage gaps | A visible button overflow returned no overrun diagnostic; tree/chip state defects were reproduced outside the existing selected test pairs |
| General recommendation to strengthen the design system | Compared with primary Nord, Fluent/Windows, Apple HIG and GNOME/Libadwaita documentation; derived concrete color, state, geometry and action contracts |

## Evidence and limits

This report separates **native observations**, **resolved-style observations**, **source calculations**, **visual judgments**, and **proposals**. They are different kinds of evidence and should not be treated as interchangeable.

- The native probes run Goldberry's actual Linux x64 offscreen renderer with its bundled fonts and matching CI artifacts. They cover dark/light × regular/compact × 100%/150% text at 1× display scale, pointer and keyboard-mode focus, identical controls on actual canvas/panel/card surfaces, routed tree/chip hover, and a routed chart-legend click. These are targeted diagnostic specimens with controlled placement and constraints, not unmodified screenshots of the complete Showcase.
- The state probe uses Goldberry's actual StyleResolver and actual widget classes. It mirrors widget-owned states and explicitly sets input pseudo-states. This verifies the resulting cascade, not every pointer-routing or keyboard transition. Disabled-hover results therefore describe a latent style rule, not an independently observed interactive hover.
- The first-pass calculator retains 134 selected color/surface/state comparisons. The new 156 resolved nodes are not 156 bugs. Neither count is an exhaustive widget audit or a compliance score.
- Genuine checked-in screenshots cover both themes' Forms, Buttons, Collections, Navigation, Panels and Overlays, with additional menus, fields, chips, trees, pickers, steps and dialogs. They are toolkit renders rather than mockups.
- Primary-source research covers Nord, Microsoft Fluent/Windows, Apple HIG and GNOME/Libadwaita. These provide comparative principles, not a requirement to imitate an operating system.

The book images use bundled fonts and 2× raster scale; a 2400-pixel image can represent a 1200-logical-pixel window. The new native experiments use 1×. No new cross-platform run, fractional-DPI study, GPU comparison, full animation audit, assistive-technology audit or usability study was performed. [Screenshot production][screen-pictures] · [Widget picture camera][picture-camera]

For contrast, the reference is 4.5:1 for normal text and 3:1 for visual information necessary to identify controls and states. Decorative separators and every button silhouette do not automatically require 3:1. Disabled components have exceptions, but enabled controls must not be classified as disabled merely because their design uses reduced opacity. These measurements support a design review, not a complete WCAG conformance claim. [Text contrast][wcag-text] · [Non-text contrast][wcag-nontext]

## Priorities

P1 means correct before accepting a polished default. P2 means address in the following visual-quality pass. Priority reflects user-visible impact and reproducibility, not the number of affected lines.

| ID | Priority | Finding | Main owner | Strongest evidence |
| --- | --- | --- | --- | --- |
| F1 | P1 | Dark neutral controls merge with raised cards | Theme/component mapping | Source and genuine screens |
| F2 | P1 | Accent and semantic foreground roles are mixed | Component styles | Calculations and genuine screens |
| F3 | P1 | Table identity leaks into unrelated CSS | Widget identity and Showcase styles | Source and genuine screens |
| F4 | P1 | Some hover/pressed treatments reduce readability | State recipes | Source/compositing calculations |
| F5 | P2 | Field definition and editing focus are too subtle | Form contract | Native focus probe and screens |
| F6 | P1 for scaling | Compact/enlarged text and horizontal baselines conflict | Component geometry | Native rendering and measured metrics |
| F7 | P1 | Button labels paint outside their fixed controls | Button text layout | Native rendering and CSS counter-test |
| F8 | P2 | Static cards dominate the visual hierarchy | Card style and composition | Design judgment with CSS evidence |
| F9 | P2 | Showcase navigation and prose compete with the examples | Showcase composition | Genuine screens and styles |
| F10 | P1 for acceptance | Current checks miss reproducible composed failures | Visual verification | Runtime and test-source evidence |
| F11 | P1 | Tree hover overrides the checked indicator's fill | Shared-part state styling | Actual resolved styles |
| F12 | P1 | Chip variants, selection and disabled appearance conflict | Chip state contract | Actual resolved styles |
| F13 | P1 for keyboard clarity | Active time wheel lacks a distinct cue over selection | Focus/selection recipe | Resolved styles and navigation source |
| F14 | P2 | Dialog meaning, prominence and default action are coupled | Dialog API and examples | Source and genuine image |
| F15 | P2 | Design rules contain unresolved exceptions and inaccurate promises | Design specification | Documentation and implementation comparison |
| F16 | P2 | Enabled chart legend controls are styled at disabled opacity | Chart interaction styling | Native click capture and compositing calculation |

## F1. Dark neutral controls lose their shape on raised cards

### What is visible

On the dark Buttons screen, Default and Ghost look almost the same. The Square button does not visibly express a square shape, the circular icon-only button reads as a bare plus sign, and the neutral badge containing 9 reads as an uncontained digit. Similar neutral actions lose their container in Navigation and Overlays. Their light-theme equivalents retain more visible shapes. [Dark Buttons][img-buttons-dark] · [Light Buttons][img-buttons-light] · [Dark Navigation][img-navigation-dark]

### Why it happens

In the dark theme:

| Role | Resolved color |
| --- | --- |
| Raised card surface | #434c5e |
| Default button background | #434c5e |
| Neutral badge background | #434c5e |
| Unchecked toggle track | #434c5e |

Their fill-to-card contrast is exactly **1.00:1**. The ordinary button and switch track have no border to preserve their silhouette. These are valid token references used in an invalid combination of roles. [Dark theme][theme-dark] · [Button rules][button-rules] · [Toggle rules][toggle-rules]

The switch's thumb remains visible, so it would be inaccurate to call the whole switch invisible. What disappears is the rail that explains its shape and travel. Likewise, a button label can remain legible while its intended filled-button treatment disappears.

Light mode has a related, less severe weakness: the neutral fill #e5e9f0 has only 1.06:1 contrast against the #eceff4 canvas and 1.22:1 against white. These values are not automatic accessibility failures for a labeled button; they describe weak visual differentiation.

### Recommendation

Define neutral interactive surfaces independently from container surfaces. Establish a visible edge or other deliberate silhouette where the filled variant requires one. Keep the ghost variant deliberately unfilled, so default and ghost remain distinct choices.

Evaluate the same neutral button, badge, switch, and segmented control on canvas, panel, and raised card. A component that looks correct on a plain window is not yet correct inside another stock component.

### Native context experiment

The deeper pass places the same controls on the canvas, a real Panel and a real Card, keeping their default styling. The dark neutral button is visibly filled on canvas and panel, but its fill vanishes on the card; its ghost sibling has a similar text-only silhouette there. This confirms the source collision with a controlled native render. The light companion and hovered dark card button are included in the evidence package.

![Actual default Goldberry controls on dark canvas, panel and raised card](sandbox:/workspace/scratch/bf7b7b00ad51/deliverables/goldberry-theme-surfaces-dark.png)

*Native diagnostic specimen, 1× display scale and 100% text size. The control styles are unchanged; the parent surface differs.*

## F2. Several components use the wrong color role

Goldberry already distinguishes semantic fill, line, and text colors, and it already darkens the light primary-button fill for legibility. The defect is that some widget rules bypass these distinctions.

### Small text uses a mark/fill accent

The outlined primary button and selected tab use --gb-accent as their text color. On the light canvas this gives #5c7ea8 on #eceff4; on a white card it gives the same blue on white. Both fall below the normal-text reference. Dark mode also misses the reference when this accent text is placed on a raised card. [Outlined primary rules][outlined-rules] · [Tab rules][tab-rules]

| Component/context | Foreground | Background | Calculated contrast | Reference |
| --- | --- | --- | ---: | ---: |
| Light selected tab / outlined primary on canvas | #5c7ea8 | #eceff4 | 3.64:1 | 4.5:1 text |
| Light outlined primary on white card | #5c7ea8 | #ffffff | 4.20:1 | 4.5:1 text |
| Dark accent text on raised card | #88c0d0 | #434c5e | 4.31:1 | 4.5:1 text |
| Light selected day, time value, or current step number | #eceff4 | #5c7ea8 | 3.64:1 | 4.5:1 text |
| Light completed-step tick | #eceff4 | #a3be8c | 1.77:1 | 3:1 essential mark |

Ratios are rounded for display; classification uses unrounded calculations. The component source and theme definitions are the authority for these pairs. [Theme definitions][theme-light] · [Time cells][time-rules] · [Calendar days][calendar-rules] · [Step markers][step-rules]

In the light Tabs screenshot, the selected label is visually weaker than the inactive dark label. The underline still communicates selection, so the accurate finding is weak selected-label contrast and hierarchy, rather than an entirely invisible selected state. [Light Tabs][img-tabs-light]

### A primary-button foreground is reused for unrelated fills

Selected calendar days, selected time cells, and the current step combine --gb-accent with --gb-button-primary-text. In light mode, the primary-button text color was designed for the darker --gb-accent-fill. The correct existing primary-button pair, #eceff4 on #456387, measures about 5.38:1.

The completed step uses that same pale foreground on pastel success green. This is visually obvious in the light Steps picture. The existing successful badge demonstrates a better pairing: dark #2e3440 on #a3be8c measures about 6.13:1. [Light Steps][img-steps-light] · [Dark Steps][img-steps-dark] · [Light theme component pairs][theme-light]

### Recommendation

Complete the role contracts:

- Accent ink for small text on neutral surfaces.
- Accent line/mark for indicators that need a non-text contrast level.
- Accent fill plus its paired foreground for text-bearing selected controls.
- Independent on-success, on-warning, and on-danger foregrounds for solid semantic fills.

These are conceptual roles; some can reuse existing tested values. Avoid adding a large token hierarchy before correcting the current consumers. A semantic color named success-text is not necessarily the foreground to put on a solid success fill; the naming and documentation must make that distinction explicit.

Use the existing valid selected fill/foreground pair where appropriate, then verify all states and backgrounds. Simply changing outlined buttons to today's link-ink token is insufficient, because the link states have their own compositing problems.

## F3. The table reveals a widget/style isolation problem

### Oversized Leagues header

The Collections table has a conspicuously large, truncated Leagues heading beside normally sized Name, Kindred, and Realm headings. This is visible in both themes. [Light Collections][img-collections-light] · [Dark Collections][img-collections-dark]

The exact chain is:

1. CompanyCard creates a column with the data key leagues.
2. TableHeader.id() returns the column key, exposing it as CSS ID #leagues.
3. The Showcase has a global #leagues selector intended for a counter on the Buttons screen.
4. That rule applies title typography to the table header.

The Showcase's default reading size supplies a 24 px title while ordinary table text is 15 px. The framework's underlying title token is 22 px; these are distinct scales and should not be conflated. [Column definition][company-column] · [Table header identity][table-header-id] · [Counter rule][counter-rule] · [Showcase reading sizes][reading-size]

### A second rounded frame appears inside the table

The same screenshot shows an additional rounded boundary starting below the header. The table body looks like a second framed panel inserted inside the outer table.

Table.children() copies the outer table's ID to its internal ListView to scope row focus names. Both nodes therefore receive #company. The old global #company style in showcase.css applies background, border, radius, and padding to both. chapter-collections.css contains the better-scoped table#company rule, but that does not stop the older rule matching the inner list. [Table body identity][table-body-id] · [Global frame rule][company-frame] · [Scoped chapter rule][collection-rules]

### Recommendation

Apply an immediate Showcase fix by scoping the counter style to its intended text/component, and removing or narrowing obsolete global framing rules.

For the reusable toolkit, separate:

- Data identity used to find a column or row.
- Focus/navigation identity used to route keyboard actions.
- Public CSS identity deliberately exposed for application styling.

Internal parts should have a stable, intentional styling contract without silently inheriting unrelated global IDs. An architectural change to public ID behavior may affect application selectors or tests, so treat that as a compatibility decision. The immediate scoped CSS fixes can be made independently.

## F4. Hover and pressed states can reduce clarity

A passing resting pair is not sufficient when translucent feedback is composited over several surfaces.

### Link buttons

The dark link text token passes on an untouched card, but the white hover and pressed washes lighten the background under it:

| Link-button context | Rest | Hover | Pressed |
| --- | ---: | ---: | ---: |
| Dark raised card | 5.19:1 | 4.16:1 | 3.33:1 |
| Light canvas | 5.38:1 | 4.60:1 | 3.90:1 |

The exact 134-row CSV contains each source-derived combination. The light pressed link on white is also slightly below the reference at 4.48:1. [Link-button rules][link-rules] · [Dark overlay and link tokens][theme-dark] · [Light overlay and link tokens][theme-light]

For outlined primary labels, the same feedback makes the already weak resting pair worse:

| Context | Rest | Hover | Pressed |
| --- | ---: | ---: | ---: |
| Dark card | 4.31:1 | 3.46:1 | 2.77:1 |
| Light card | 4.20:1 | 3.58:1 | 3.03:1 |

### Checked switches

The checked dark switch uses a pale thumb on a blue track. Hover changes the track from #5e81ac to #81a1c1 without changing the thumb. Thumb/track contrast drops from 3.50:1 to 2.34:1. [Toggle rules][toggle-rules] · [Dark tokens][theme-dark]

### Recommendation

Design feedback as a pair of colors or as a surface treatment with an explicit contrast constraint. A blanket rule that hover changes only the background cannot be accepted independently of its foreground.

Test combined states such as checked + hover, selected + hover, invalid + focus, and pressed colored text. Preserve immediate feedback and current motion conventions; new animation is not needed to solve these issues.

## F5. Form controls need clearer resting and editing states

### Resting boundaries

Input and select surfaces use a black-alpha sunken fill, and their border uses the generic --gb-border divider color. In light mode, a field on the window canvas resolves to approximately #dbdee3, close to both its parent #eceff4 and its border #d8dee9.

| Relationship, light field on canvas | Calculated contrast |
| --- | ---: |
| Field fill / parent | 1.17:1 |
| Field border / parent | 1.17:1 |
| Border / field interior | 1.004:1 |

On a white card, the border/parent value is about 1.35:1. On a dark raised card, it is about 1.17:1. The Forms screenshots show the resulting quiet, recessed boxes. Enabled light fields also have a gray treatment that can read as inactive. That last interpretation is a design judgment, not a measured failure. [Input rules][input-rules] · [Select rules][select-rules] · [Light Forms][img-forms-light] · [Dark Forms][img-forms-dark]

This is a contrast risk where the boundary is needed to identify an empty field. It is not a reason to make every card border or decorative divider reach 3:1.

### Persistent editing focus

The shared focus outline applies to :focus-visible. PointerRouter marks that state only for keyboard-origin focus. Ordinary text-input, text-area, and rich-input do not have a separate outer :focus treatment.

Consequently, after a mouse click and pointer movement away from the field, the persistent cue is its caret or selection. This can be difficult to track in a dense form, particularly during the caret's off phase. This is source-confirmed state behavior; it was not observed in a new interaction session. [Focus style][focus-rule] · [Focus routing][focus-router]

### Native focus experiment

The deeper probe clicks the input through the real pointer router, moves the pointer away and advances virtual time. It retains `:focus` without `:focus-visible`; the sampled outer perimeter is unchanged from rest in both themes. A keyboard-mode focus operation through the production router sets both states and produces the visible ring. Caret and selection can still communicate editing inside the field, so this is evidence for a more deliberate editing cue, not a claim that keyboard focus is broken or an automatic accessibility failure. It is not a complete platform Tab-navigation test.

### Recommendation

Separate a quiet structural divider from an essential field border. Make resting enabled, read-only, disabled, hover, focus, and invalid states intentional members of one form-control family.

Use a restrained active edge for editor :focus regardless of modality, with the outer keyboard ring retained for :focus-visible. Define invalid + focus explicitly so a validation edge does not erase the editing cue.

Keep alpha-based fills if they remain useful, but validate their composited result on every supported parent surface. The defect is not transparency itself; it is accepting a token without its backdrop.

## F6. Density and text scale expose real geometry defects

### Horizontal form labels drift away from the input baseline

Horizontal field labels use a fixed 7 px top inset. The value inside the input is centered. The label uses caption typography while the value uses body typography, so comparing their top edges alone would be misleading. The native probe instead combines the actual placed text geometry with the font ascent used at the current text scale. [Horizontal field rules][horizontal-fields]

| Density | Text scale | Label baseline minus value baseline |
| --- | ---: | ---: |
| Regular | 100% | −0.94 px |
| Compact | 100% | +1.06 px |
| Regular | 150% | +2.09 px |
| Compact | 150% | +4.09 px |

Positive means the label baseline is lower. These are logical-pixel measurements for the probe's bundled fonts, not a claim that every label looks misaligned at every size. The almost-one-pixel regular difference is small; the growing difference demonstrates that the fixed inset does not adapt with control height and text metrics. Both themes produce the same geometry.

Use a shared first-line baseline contract for a horizontal field and its input, select or picker. A density-specific inset can address the immediate difference, but it will not by itself handle text scaling. Keep validation/help content below the value rather than centering the label against the entire message stack.

### Compact 150% input clips accented ink

The native probe compares the same text, `Agjp ÅÉgjpqy`, in a default-height input and an otherwise equivalent 48 px-tall reference. At 150% text scale, compact density keeps the input at 28 px. Its top clipping edge removes a small part of the accents: 10 strongly covered ink pixels across two raster rows in each theme, at offsets −1 and 0 from the border-box top. This is not two complete rows of text disappearing. The regular 32 px control at 150% does not show that loss in this specimen.

This is a small but real clipping defect, and a more precise conclusion than the first review's line-box-pressure hypothesis. It does not establish that every character, every script or every enlarged input clips. The taller reference is a diagnostic control, not a proposal to make all fields 48 px high. The analysis script and raw captures are included in the evidence package.

The design requirement should be that the supported density/text-scale combination preserves actual glyph ink and adequate vertical breathing room. Derive a minimum control height from the resolved typography and padding, allowing it to grow beyond the density's base height. A preference for compact spacing should not silently defeat a preference for larger text. Test accents, descenders and supported fallback scripts as relevant to the shipped fonts. [Type scaling][type-scaling] · [Compact metrics][density]

## F7. Button labels overflow, and ordinary CSS does not repair them

**This is now a reproduced implementation defect.** The specimen gives a normal button a width of 160 px and the label “Export selected application settings.” At 100% text size and regular density, its 32 px button remains one row high while the label paints four lines outside it, over the following field. In compact mode at 150%, even “Apply settings” wraps outside a 140 px-wide, 28 px-high button.

A second button uses the same content and dimensions with `white-space: nowrap; text-overflow: ellipsis`. It still overflows. The native placed-box inspection confirms why: the anonymous label retains `TextFlow.NORMAL` and clipping overflow semantics, irrespective of the outer button's text-flow declarations.

The source is direct. `Button.render()` creates a child text box using `TextFlow.NORMAL` and copies only the hyphenation option; the computed style is applied to the outer box. Goldberry already has `ComputedStyle.textFlow()` for this exact anonymous-label case. [Button renderer][button-renderer] · [Computed text-flow API][computed-text-flow]

The native measurements provide another useful detail. In the regular 100% specimen, the label is placed at x=23, y=−12 inside the 160×32 button, with a 114×56 allocated box. Laying out the paragraph at that final width spans approximately 72.60 px. This observed mismatch between allocated height and final paragraph layout deserves a targeted regression alongside the text-flow fix. It is not sufficient evidence of a toolkit-wide shaping or Yoga defect.

![Actual constrained Goldberry buttons whose labels escape their bounds](sandbox:/workspace/scratch/bf7b7b00ad51/deliverables/goldberry-button-overflow-dark.png)

*Native dark-theme specimen at regular density, 100% text size and 1× display scale. Button widths are 140/160/160 logical pixels. The right button has the ineffective nowrap/ellipsis CSS counter-test.*

### Required behavior

- A standard action button should have an explicit one-line policy and appropriate intrinsic width. If the surrounding layout constrains it, the chosen truncation policy must actually reach the label, with the full action name preserved in semantics and a discoverable full label where appropriate.
- A multiline action should be an intentional variant whose height grows with its content.
- The widget should propagate the relevant computed text-flow properties or expose a consistently styled label part. The normal control stylesheet can then state the intended default.
- Preserve the existing use of button/link labels inside flowing document content; the source explicitly mentions this reuse. Test that path when changing how flow is selected.

A global font reduction or a wider default button would hide some examples without correcting the contract. The observed failure can recur with localization, narrow side panels and user text scaling. [Button metrics][button-rules] · [Select label's explicit policy][select-label]

## F8. Static cards carry too much emphasis

The default card combines a raised fill, strong border, radius, and elevation-1 shadow. Showcase then uses it around nearly every example. The Panels screen nests more surfaces inside those wrappers. [Card styling][card-rules] · [Showcase card composition][showcase-cards] · [Dark Panels][img-panels-dark] · [Light Panels][img-panels-light]

In dark mode, a large area becomes medium slate rather than the darker canvas. Repeated outlines and shadows create a stack of equally prominent plates. In light mode, the same composition becomes a grid of white boxes with outlines and shadows.

My design judgment is that this overstates ordinary grouping. It also reduces the available difference between a static section and a genuinely floating menu or dialog.

### Recommendation

Establish three explicit container treatments:

| Treatment | Appropriate use | Appearance |
| --- | --- | --- |
| Plain section | Related content in the page flow | Heading and spacing; often no boundary |
| Contained section | A distinct workspace region or compact group | Quiet surface/border; usually no shadow |
| Floating surface | Menu, popover, dialog, dragged object | Deliberate elevation and stronger separation |

The card component can remain expressive. The Showcase should choose the lighter treatments for routine examples. Test a flatter specimen before changing all shared card defaults, because a theme-level card change affects real applications too.

For dark mode, reserve the lightest neutral surfaces for deliberate interactive or floating roles. For light mode, let whitespace, a clear control edge, and restrained section boundaries carry more of the structure.

## F9. The Showcase has too many competing layers

The full screen contains a toolbar, a sidebar, breadcrumb/history controls, Previous/Next navigation, an On this page strip, a title and introduction, then repeated card titles, summaries, and Docs links before the controls themselves.

The top bar is 56 px, page head 48 px, and jump strip 40 px: **144 logical pixels before the content's own title and introduction**. The horizontal jump strip can extend beyond the visible width. These are deliberate shell choices, not clipping defects inferred from a static screenshot. [Shell CSS][shell-css]

Long card descriptions use the body size. In dark mode, primary #eceff4 and muted #d8dee9 differ by only about 1.17:1 relative to each other. Both are readable on a card, but the secondary role does little to lower the prominence of many paragraphs. [Dark text tokens][theme-dark] · [Card title and summary styles][showcase-cards]

### Recommendation

Keep the readable 15 px body size. Improve hierarchy through content order, spacing, weight, and a measured secondary color rather than shrinking everything.

- Put the demonstrated control or small working scenario ahead of long implementation explanations.
- Reduce repeated navigation for small chapters; make the jump list optional or collapsible when it earns its space.
- Use one concise summary and put longer implementation notes/source behind an explicit disclosure or secondary pane.
- Make section headings clearly distinguishable from button labels and explanatory copy.
- Use accent-colored Docs links sparingly; repeated links should not compete with primary example actions.
- Add task-shaped compositions: a settings form, a data table with toolbar, and a dialog. A wall of isolated widgets does not show whether the system feels coherent during real work.

The isolated Button documentation picture also has touching button silhouettes while the full Buttons screen has gaps. Correct that sample row independently; it is not evidence that every Button needs different padding. [Button picture][img-button-light]

## F10. Verification misses some of the failures it is expected to catch

Goldberry already has useful contrast tests, real-font snapshots, state tests and overflow diagnostics. The deeper pass shows specific gaps in what they establish.

### The native button overflow returns an empty diagnostic

Every captured session in the initial layout/focus probe reported `session.overruns()` as an empty list, including the visibly overflowing buttons. Inspection of the placed boxes identifies a cause: `Overrun.between()` unconditionally ignores a child whose left or top is negative. Its comment assumes a flowed child cannot acquire a negative offset. The oversized centered label is a counterexample: y=−12 at regular 100%, with larger negative offsets at 150%.

This is not a categorical failure to visit anonymous children: `OverflowWatch` does visit them. The negative-offset exemption suppresses this case. Its separate two-pixel tolerance and intentional-clipping exclusions also mean a clean result is not proof that glyph ink is fully visible. [Overrun filter][overrun-filter] · [Overflow walker][overflow-watch]

Keep deliberate protrusions, such as slider thumbs, exempt through a semantic or structural rule. Detect an oversized flowed label in both directions, and check the final paragraph/ink extent where the component promises untruncated text. Do not remove every exemption indiscriminately: intended decoration and scroll clipping still need to work.

### Hand-picked token pairs miss the actual cascade

The first review identified pairs outside the current contrast lists. The deeper probe now resolves the real styles and reproduces tree checked-hover and semantic-chip combinations with the native renderer. Each token can be individually sensible while the selected combination is wrong.

Examples are the parent tree hover selector overriding a checked indicator's background, and a selected chip's hover background combining with its status variant's foreground. These require tests of the resolved consumer, not merely tests that two token values look reasonable together. [Contrast tests][contrast-test] · [Backdrop tests][backdrop-test]

The contrast test's introductory rationale assumes that a non-text failure is always a theme-color issue. The tree reproduction disproves that generalization: suitable checked-hover tokens already exist, but the host selector chooses the unchecked fill. Verification should allow a component-cascade repair rather than encouraging a global color adjustment for every failure.

### Gallery typography coverage has a specific limit

`GalleryGoldenTest` deliberately uses a single-font path for ordinary gallery baselines and ignores family, size and weight there. That path cannot validate the full typographic appearance of the Showcase. Font-aware book screenshots and widget goldens already exist; `GalleryTextScaleTest` also uses real typography. The latter does not sweep the complete light/dark × regular/compact matrix. These are complementary tests with different scopes, not a reason to dismiss the entire suite. [Gallery golden configuration][gallery-golden] · [Screen pictures][screen-pictures] · [Text-scale audit][text-scale-test]

### Better acceptance gates

Keep a small deliberate set of component specimens and real application screens using production fonts. Verify high-risk combinations through the actual resolver/router and final render. Add a failing reproduction for each confirmed defect before approving the visual update. Preserve useful fast tests, but name their limits accurately. A matching golden proves agreement with a baseline; someone still needs to decide whether that baseline is clear and coherent.

## F11. Hovering a checked tree row weakens its check mark

The tree uses the same `check-indicator` part as other checkable controls, but its parent hover selector overrides the checked part's background and border. The checked foreground remains unchanged. A stronger parent selector therefore combines an unchecked-looking fill with the checked mark's ink. The native pointer-router probe reproduces the effect when hovering an actual checked tree row. The actual StyleResolver also confirms the analogous indeterminate-state combination. [Tree hover rule][tree-hover] · [Check-indicator states][check-states]

| Theme | Resting mark / fill | Rest contrast | Hovered mark / fill | Hover contrast |
| --- | --- | ---: | --- | ---: |
| Light | `#eceff4` / `#5c7ea8` | 3.64:1 | `#eceff4` / `#d8dee9` | **1.17:1** |
| Dark | `#2e3440` / `#88c0d0` | 6.24:1 | `#2e3440` / `#4c566a` | **1.69:1** |

Here the tick is necessary to communicate checked state, so the non-text contrast reference is directly relevant. This is more than a preference for a stronger hover background. The checked mark becomes much harder to perceive precisely while the user interacts with the row.

The standalone checkbox already has combined checked/hover rules. The repair is to make the shared indicator's complete state recipe reusable, including when the hover owner is a composite row. Adding another one-off tree override can solve the immediate issue, but the broader contract should ensure that parent feedback never accidentally removes a child's state. This is a component composition defect, not an insufficiently colorful palette.

## F12. Chips have conflicting variant, selection and disabled rules

A chip can be neutral, outlined or semantic; selected or unselected; enabled or disabled; hovered or pressed. These options are publicly expressible, but the resulting combinations are not coherent. The actual resolver and targeted native pointer captures reveal several distinct failures. [Chip rules][chip-rules] · [Chip implementation][chip-implementation]

### A semantic chip can hide its selection at rest

The later `chip.danger`, `chip.warning`, `chip.success` and `chip.info` rules overwrite the selected background/foreground at rest. For an otherwise identical filled semantic chip, selected and unselected states therefore resolve to the same colors, border and opacity. The native specimen places an unselected and selected Danger chip together, and does the same for Success; at rest they have no visible selection difference.

This is a semantic ambiguity. A red or green background says what the chip means, but does not reliably say whether it is selected.

### Hover can mix a new background with the old semantic foreground

The more specific checked-hover/active rules change the fill to accent feedback while the semantic variant retains its foreground. This creates different failures in the two themes:

| Combination | Resolved ink / fill | Contrast |
| --- | --- | ---: |
| Dark selected Danger, hover | `#eceff4` / `#97cad9` | **1.55:1** |
| Dark selected Danger, active | `#eceff4` / `#74b3c6` | **2.02:1** |
| Light selected Success/Warning/Info, hover | `#2e3440` / `#54749c` | **2.59:1** |
| Light selected Success/Warning/Info, active | `#2e3440` / `#4a678b` | **2.14:1** |
| Light ordinary selected chip, hover | `#eceff4` / `#54749c` | **4.18:1** |

The hover cases for Danger and Success are also visible in routed native captures. Active-state arithmetic is based on the actual resolved style with the input pseudo-state set explicitly. The outlined semantic combinations introduce further source-order/specificity interactions; those are recorded in the state CSV rather than counted as unrelated bugs.

### A disabled chip still looks enabled

At rest, a disabled neutral chip resolves to the same fill, text, opacity 1.0 and pointer cursor value as its enabled counterpart. The widget's disabled behavior and focusability do change. There is no `chip:disabled` appearance rule corresponding to the general design-system promise.

The native routing probe confirms that the router suppresses hover for the disabled chip. This report therefore does **not** claim a disabled chip actually responds to hover or activates. The defect is the misleading resting appearance and the missing disabled style contract; forced-hover resolver output is a latent style result only.

### Recommended chip model

Choose an explicit relationship between status and selection. For a status filter, keep the status in a dot/icon or another stable cue, and use a separate selected indicator or selected surface. For a filled semantic chip, define a complete set of matching foreground/background pairs for its states. A check mark or suitable border can communicate selection without replacing the status meaning. Disabled styling should preserve the selected/status information needed to understand the current value while clearly communicating unavailability.

Do not keep appending increasingly specific selectors until isolated screenshots pass. First state what each combination should mean, then make every property resolve to that recipe. The existing color tokens can supply many of the required pairs.

## F13. The time picker loses the active-column cue

In a multi-column time picker, each wheel has a selected center value. Only the active wheel's center also receives the `roving` class. The keyboard logic changes the active column independently of its selected value. A visible distinction between selection and the active keyboard column is therefore meaningful. [Time wheel state][time-columns-state] · [Time wheel navigation][time-columns-box]

`time-cell.roving` draws a 2 px outline with a −2 px offset, placing it inside the cell. On a selected cell, the resolved colors are:

| Theme | Inner outline | Selected fill | Contrast |
| --- | --- | --- | ---: |
| Dark | `#88c0d0` | `#88c0d0` | **1.00:1** |
| Light | `#5e81ac` | `#5c7ea8` | **1.04:1** |

The selected fill can identify the chosen value, but it cannot distinguish which of several selected values receives the next arrow-key input. This is a lost active-column cue established by resolved styles and the navigation implementation; a full native keyboard traversal of this picker was not performed. [Time-cell styles][time-roving]

Provide a focus-on-selection treatment that is deliberately visible against the selected fill, or place the indicator outside it against an appropriate adjacent surface. Preserve the independently meaningful selected and roving states. The exact treatment can be a ring, edge or other appropriate component cue; requiring the same ring on every menu, list and field would be unnecessary.

## F14. Dialog action meaning, emphasis and default behavior are coupled

The genuine dialog example presents **Don't save / Keep editing / Discard**, with Discard styled as the primary blue action. The two apparent discard choices make the example harder to understand even before its styling is considered. The documentation reproduces those labels. [Dialog example][dialog-example] · [Dialog image][img-dialog-light]

The API provides `AFFIRMATIVE`, `DISMISSIVE` and `NEUTRAL` roles. `DialogState` automatically adds `primary` to an affirmative action and makes it the target of unconsumed Enter; neutral actions receive `ghost`. The role therefore determines semantic interpretation, visual emphasis and default-key behavior together. [Dialog roles][dialog-action] · [Dialog state][dialog-state] · [Dialog key handling][dialog-panel]

Safe customizations are possible: caller classes are retained, a danger class can be supplied, and a neutral action need not receive Enter. The criticism is the default contract and example, not an inability to build a safe dialog.

Expose these decisions independently:

| Decision | Examples |
| --- | --- |
| Meaning | Ordinary action, destructive action, cancel |
| Emphasis | Primary, secondary, quiet |
| Keyboard default | Explicit action or none |

For a save-before-close workflow, use unambiguous **Save / Discard / Cancel** choices. For a deliberately initiated discard, **Cancel / Discard** may be sufficient. The default choice should follow that workflow. GNOME discourages destructive Return defaults; WinUI makes the default optional and separate; Apple allows a deliberate deletion confirmation in specific contexts. These differences support an expressive API rather than one universal destructive-action rule. [GNOME dialogs][gnome-dialogs] · [WinUI dialogs][winui-dialogs] · [Apple alerts][apple-alerts]

## F15. The written design rules are stronger than the verified guarantees

Several implementation comments already explain exceptions to the system's published rules. The deeper pass suggests that the documentation should become a precise contract rather than a collection of broad claims followed by local repairs. [Design system][design-system]

1. **Large text:** the document allows a 3:1 floor at “≥20px.” WCAG's large-text definition distinguishes 18 pt regular and 14 pt bold, commonly 24 px and about 18.67 px at the CSS reference conversion. An arbitrary 20 px cutoff is inaccurate. The existing contrast test actually uses an unconditional 4.5:1 text floor, so this wording is not evidence that the test currently applies the wrong lower threshold. [Text contrast][wcag-text]
2. **Targets and density:** the document promises targets of at least 32×32 while compact controls are 28 high, list rows 26, and chips 24. The checkbox CSS explicitly acknowledges that the compact hit target gives way. State the desktop density exceptions deliberately. These sizes are not automatically an accessibility failure; the internal specification is inconsistent. [Compact checkbox rationale][compact-hit-contract]
3. **Spacing:** “no off-ramp values” excludes 6, while icon-label gaps and documented component geometry use 6. Give component geometry and optical adjustments explicit exceptions instead of treating every dimension as a spacing-grid multiple.
4. **Non-text contrast:** “every non-text pair meets 3:1” is overbroad. Required state marks and identifying cues need that reference; decorative surface steps and separators have another purpose. Conversely, an enabled chart legend used to re-enable a hidden series is not a disabled control merely because it is dimmed. [Non-text contrast][wcag-nontext]
5. **State and scaling coverage:** the claims that every control renders all states and every component survives 150% are not established by the current checks. The chip-disabled and compact-input reproductions show specific counterexamples. Make the documented guarantee match a named, meaningful acceptance matrix.

The source inventory is useful context: both theme files already resolve to more than sixteen color values—54 distinct RGBA values in dark and 60 in light, counting alpha variants. The problem is not that Goldberry refuses to extend Nord. It already has many careful derived roles. The gap is consistent consumer usage and validation. The lexical inventory indexes 580 CSS rules and 695 token-consumer occurrences, not 580 widgets or 695 defects. Its scope and parsing limitations are recorded with the data.

### A narrower conditional finding

Light outlined status dots use raw warning/success/info hues, which can be below 3:1 on white. Whether this is a required-state failure depends on whether the adjacent label already communicates the status. Where the dot must carry meaning, use the existing indicator/line role rather than the decorative/raw hue. The audit records these as conditional cues, not automatic failures of every colored dot. [Chip dot rules][chip-dot-rules]

## F16. An enabled chart legend is dimmed like a disabled control

The native chart probe clicks a real legend entry to isolate a series. Other series disappear from the plot, and their legend entries receive opacity 0.45 while remaining enabled click targets. The chart supplies 13 px caption text and the muted text color. The default rule then fades the entire entry, including its label. [Legend styles][legend-styles] · [Legend behavior][legend-entry]

| Parent surface | Dark effective label contrast | Light effective label contrast |
| --- | ---: | ---: |
| Canvas | 3.17:1 | 2.02:1 |
| Panel | 2.83:1 | 2.10:1 |
| Raised card | 2.61:1 | 2.10:1 |

The actual cached text, group opacity and caption size are recorded after the routed click; the table computes the resulting composite against each stated standard surface. Native captures corroborate the canvas case. The hidden entry is still a way to change the displayed series, so an inactive-control exception does not describe this state. It should remain readable and discoverable.

Keep enabled legend labels at a readable secondary-ink contrast and indicate hidden series with an appropriate swatch or state marker. The current full-opacity muted text already has adequate contrast on the reviewed card surfaces. Dimming the swatch separately can preserve a visual visibility cue without fading the words people need to operate the chart. A full keyboard/accessibility audit of the chart was not performed, and this finding does not claim that every chart interaction is inaccessible.

## The design system Goldberry needs next

### Preserve Nord while defining how roles combine

Nord is a sixteen-color foundation whose own guidance permits modified uses and additional shading. It supplies a coherent hue family; it does not specify every desktop control, state combination, container context or typography relationship. Goldberry already extends it with derived colors. The useful next step is stronger role mapping and component recipes. [Nord guidance][nord-guidance]

The comparison with established desktop systems supports a concrete direction:

| Reference | Useful principle | Application to Goldberry |
| --- | --- | --- |
| Fluent tokens | Raw values and semantic aliases have different jobs | Keep existing aliases, but make their intended consumer roles explicit |
| Libadwaita colors | A fill has a paired foreground; colored text on a neutral surface has another role | Stop using a fill/mark accent as small text and stop borrowing unrelated on-fill foregrounds |
| Windows layering | Surfaces and elevation communicate a relationship; excessive shadows create noise | Quiet static groups and deliberate overlay separation |
| Apple focus | Focus appearance depends on the component; it must identify the current target | Distinguish the active time wheel from its selected value without requiring rings everywhere |
| Fluent layout/type | Proximity and baseline alignment create hierarchy | Align form rows and remove redundant framing before shrinking text |
| GNOME typography | Use a small set of purposeful styles and restrained emphasis | Keep Inter; clarify supporting text, control labels and headings |

These are architectural lessons, not a proposal for Fluent, macOS or Adwaita skins. The consulted Libadwaita main documentation identifies itself as 1.11.alpha; its paired-role model is the relevant precedent, not its precise experimental values. [Fluent tokens][fluent-tokens] · [Libadwaita roles][adwaita-colors] · [Windows layering][windows-layering] · [Apple focus][apple-focus] · [Fluent layout][fluent-layout] · [GNOME typography][gnome-type]

### 1. Define complete color recipes

For accent and each status, distinguish these conceptual roles:

| Role | Where it belongs | Example failure it prevents |
| --- | --- | --- |
| Solid fill + foreground on that fill | Selected chip, primary action, selected day, status marker | Pale tick on pale success green |
| Standalone text | Link, colored label, outlined action | Light accent text below its readability floor |
| Indicator/line | Small icon, essential border or status mark | A decorative pastel used as the only status cue |
| Subtle fill + foreground | Tinted message or quieter selection | A foreground chosen for a completely different fill |
| Focus on neutral / focus on selected | Keyboard/editing target in its actual context | Same-color ring inside a selected time cell |

These are proposed semantic roles, not names of existing Goldberry APIs. Reuse the existing `*-text`, `*-line`, badge foreground and primary pairs wherever appropriate. Add missing aliases without abruptly changing public token meanings. A component-specific alias can expose customization while still mapping to a system role.

Two source-checked examples show that useful fixes already exist in the current palette:

- Light selected filled text can use the existing primary pair: `#eceff4` on `#456387`, approximately **5.38:1**. Raw `--gb-accent` with the same ink gives about **3.64:1**.
- A success fill `#a3be8c` can carry `#2e3440`, approximately **6.13:1**, as the existing badge does. Reusing pale primary text gives about **1.77:1**.

These examples are not complete replacement state ramps. Their hover and active companions must be checked separately; the ordinary selected light chip currently fails precisely because it moves from a suitable resting fill to an unsuitable hover fill.

### 2. Define surfaces by purpose and test actual children

Use a small set of surface purposes: window/chrome, working content, contained section, raised/transient surface, and modal overlay. Treat “raised” as a relationship, not permission to reuse the same color for every raised-looking thing.

For each supported parent, specify how a neutral button, input, switch, chip and selected row remain identifiable. A quiet border, suitable fill step or contextual role can preserve a silhouette. Do not make every static border 3:1 or add a heavy outline to every button; W3C's requirement depends on which information is necessary to identify the control or state. The problem demonstrated by the dark card is the loss of the intended filled-versus-ghost distinction.

The native surface specimen is a useful permanent acceptance view because it holds widget, text and theme constant while changing only the actual parent. It proves that context matters. Keep it small enough that a reviewer can inspect canvas, panel and card together.

There is an implementation boundary to respect when introducing contextual aliases: popup descendant selectors can see their opener through the selector-parent link, while custom properties inherit through the physical parent chain. A locally overridden surface token does not automatically become a popup-root token. Carry the required theme context explicitly or define the popup's recipe at its own root; do not assume ordinary ancestry inheritance crosses a native popup. This is a source-derived architecture constraint, not a newly reproduced default-theme failure. [Popup model][popup-model] · [Custom-property inheritance][custom-inheritance]

### 3. Write the state contract before the selectors

A single linear precedence list is insufficient: selection should control one cue, status another, and focus should often add a cue without erasing either. Define the expected properties for meaningful combinations:

| Combination | Required result |
| --- | --- |
| Checked + hover/pressed | Checked mark and matching fill remain visible; feedback is additive or uses a paired checked-state recipe |
| Status + selected | Both status and selection remain understandable |
| Selected + keyboard target | Current value and next input target remain distinguishable when they can differ |
| Invalid + focus | Error meaning remains; editing/keyboard position is also clear |
| Selected + disabled | Value remains understandable, availability changes, input feedback is suppressed |
| Hidden series + enabled legend | Series visibility changes, but the control to restore/change it stays readable and operable |

Shared parts should implement complete reusable recipes rather than relying on every parent to remember which selectors require a repair. Components should not combine unrelated foreground and background families through accidental specificity. Where two public variants have no sensible combination, document and validate that restriction rather than rendering an ambiguous state silently.

### 4. Treat density as a complete geometry profile

Regular and compact should define related metrics: base/minimum height, text line/ink accommodation, horizontal inset, icon footprint, label gap, baseline, corner treatment and focus clearance. Text scaling must participate in this calculation.

The decision rule is conceptual: a component's minimum height must accommodate its resolved text/ink extent and necessary insets, even when that exceeds the density's base height. Do not paste this as an unverified CSS formula into the current engine; implement it through the appropriate metric/layout path and validate the actual renderer.

Keep 32/28 as baseline sizes if they fit the intended desktop workflow. The experiments show that 28 cannot remain an absolute promise for every enlarged string. Keep the 15/20 body scale unless a real layout requires another semantic rank. Inspect long English and Cyrillic labels, accent/descender strings, and relevant fallback scripts; the present runtime proof covers only its documented strings.

Icons also deserve optical checks at 1× and fractional display scales, but no current evidence proves a general icon-rasterization defect. Goldberry deliberately scales Lucide's path and stroke from its 24-unit grid. A 16-unit icon therefore has a thinner effective stroke; that alone is not a bug or a reason to replace the set. [Icon implementation][icon-implementation] · [Lucide stroke model][lucide-stroke]

### 5. Add three application reference patterns

The catalogue is useful for discovering every widget, but it is a poor sole definition of a polished application. Keep the catalogue and add three canonical compositions, all using stock components and normal KDL/CSS:

1. **Settings form:** section headings, aligned label/value rows, helper and validation messages, disabled and read-only values, and one clear save action. This exposes density, focus and hierarchy together.
2. **Data workspace:** a toolbar, a tree/filter region, table with selection and sorting, status information, and an optional detail panel. This exposes component boundaries, CSS identity, row states and competing navigation.
3. **Editor/detail workflow:** primary content, secondary metadata, tabs or sections, progress/status, and a save/discard flow. This tests action emphasis and modal semantics in a meaningful task.

A good default should make these screens coherent without per-screen palette repair. Use typography and spacing to group content. Reserve heavy surfaces for meaningful containment and stronger elevation for actual overlap. Collapse long documentation prose and code until requested. Keep the user-facing flow about the task rather than renderer or implementation details.

## Direction for dark and light

| Area | Dark theme | Light theme |
| --- | --- | --- |
| Base surfaces | Preserve cool dark neutrals; use medium slate selectively | Preserve pale cool neutrals and readable dark ink |
| Neutral controls | Restore definition on raised cards; avoid fill collisions | Make enabled fields/actions legible without making every grouping frame strong |
| Accent | Preserve cyan identity; use an appropriate on-cyan foreground | Use darker standalone text and text-bearing fill roles |
| Semantic variants | Prevent pale Danger ink following a hover change to cyan | Prevent dark Success/Warning/Info ink following a hover change to medium blue |
| Selection/focus | Add a cue visible on selected cyan | Separate selected fill and active-target indication |
| Secondary information | Reduce prominence while keeping essential live labels readable | Avoid treating enabled secondary actions as disabled opacity |
| Elevation | Quiet static groups; deliberate popup/modal separation | Softer static framing; stronger separation only where overlap needs it |
| Geometry | Same behavioral contract for density and text scale | Same behavioral contract for density and text scale |

These are proposed directions. A final revised palette and appearance should be accepted against the real component and application specimens, not selected from isolated swatches.

## Recommended implementation order

### Stage 1: correctness with narrow regressions

Fix Button's label flow and final-width measurement case; revise the negative-offset overrun exemption; repair tree checked/hover and chip variant/state combinations; add disabled-chip appearance; repair the selected time-wheel cue. Correct the two table identity/CSS collisions and the known accent/status pairs. These are specific implementation defects with concrete reproductions.

**Exit condition:** the reproduced cases behave correctly in both themes, and no fix depends on an unrelated screen ID or a custom color override in each demo.

### Stage 2: component contracts

Define shared color recipes, surface compatibility, and state composition. Resolve compact/enlarged text and horizontal baselines. Add a deliberate pointer-editing cue for fields if that is the chosen design. Keep live chart-legend controls readable. Separate dialog role/emphasis/default while preserving compatibility for existing callers.

**Exit condition:** buttons, fields, chips, trees, tabs, pickers, tables and dialogs have documented behavior for their supported contexts and combinations.

### Stage 3: visual hierarchy

Rework the Showcase wrappers and one production-like reference screen. Reduce repetitive card elevation, repeated descriptive paragraphs and redundant navigation. Make primary actions and actual content visually dominant. Keep the fonts and readable body sizes while making their semantic roles more disciplined.

**Exit condition:** the same component family looks coherent in a calm settings page and a dense data workspace, with overlays distinguishable from ordinary groups.

### Stage 4: visual acceptance

Approve actual font-aware renders, including the cases that failed here. Keep fast specialized tests, but distinguish layout diagnostics, token math, actual cascade checks, and human visual approval. Add further platform/DPI coverage only where a remaining risk or supported product target requires it.

## A bounded acceptance matrix

Avoid an unmanageable Cartesian product of every control and state. Cover the factors that produced failures, with a few representative workflows:

| Dimension | Required coverage | Purpose |
| --- | --- | --- |
| Themes | Dark and light | Validate different foreground/fill strategies |
| Parent surfaces | Canvas, panel, card, and popup where applicable | Catch disappearing controls and composited contrast |
| Text/density | Regular/compact at 100% and 150%; a 125% spot check | Catch baseline drift and text accommodation |
| Labels | Short, constrained long, icon+label, accented and relevant localized text | Exercise real intrinsic sizes and ink bounds |
| States | Rest, hover, pressed, checked/selected, focused, disabled; targeted intersections | Catch specificity and role conflicts |
| Input path | Actual pointer/key path for reproduced interaction bugs | Prevent forced-state-only confidence |
| Typography | Bundled production font book | Preserve real font size, weight and family behavior |
| Display scale | 1× and 2×; representative fractional scale in the follow-up platform lane | Check borders, small icons and clipping without confusing DPI with text scale |
| Workflow | Settings, data workspace, editor/detail | Validate composition rather than only isolated controls |

### Acceptance assertions

- A constrained normal button does not paint its label outside its promised box. Its text-flow properties reach the actual label, and its accessible action name remains complete.
- The diagnostic reports the reproduced oversized centered label; deliberate decorative protrusions remain intentional exceptions.
- Compact enlarged inputs preserve the tested accent/descender ink, and label/value baselines follow the chosen contract.
- Required text and state marks meet their applicable contrast references on the actual final background, including interaction feedback.
- Checked tree indicators remain checked-looking on hover; selected status chips show both meanings; disabled chips look unavailable.
- The active time wheel can be located independently of the selected values.
- Ordinary controls keep their intended appearance on all supported parent surfaces.
- Chart legend entries that remain actionable remain readable; a hidden series is not visually conflated with a disabled command.
- Table keys and focus identity do not pick up unrelated application styles.
- A dialog has clear distinct actions and an intentional keyboard default.
- Approved screenshots show a clear visual hierarchy; pixel stability alone is not treated as design quality.

## Reproduction and evidence package

The accompanying archive contains the full revised report plus:

- The original 134-case source contrast calculator and CSV/JSON results.
- A lexical CSS consumer inventory and resolved color inventory, with the parser's scope stated.
- The 156-row actual StyleResolver probe and calculated ratios for the new state findings.
- Native Java layout, surface, tree/chip and chart specimens; renderer outputs; layout/font metrics; pointer-routing logs; and the pixel comparison script.
- Native artifact provenance and SHA-256 hashes, with commands for reproducing the probes using JDK 25 and the matching Goldberry artifacts.
- Primary-source reference notes and URLs, and the current-master comparison manifest.

Downloaded JDKs, native libraries and compiled dependency JARs are not included; their provenance is recorded. The probe sources and outputs are sufficient to inspect the evidence without a new build. Runtime reproduction requires the dependencies named in the runtime README or an equivalent local build at the pinned revision.

The first-pass calculator uses relative sRGB luminance, composing alpha backgrounds in encoded sRGB before calculating the ratio. It is not a CSS cascade engine. The new resolver probe supplies the missing cascade evidence, while native captures confirm selected real interactions. Pixel comparisons inspect rendered ink rather than using antialiased edge pixels as the source color for WCAG ratios.

No production Goldberry source was changed during this review.

## Sources

All repository links below are pinned to the reviewed commit. Line anchors identify relevant evidence; the files may contain additional context.

[revision]: https://github.com/DigitalSmile/goldberry/commit/a823be98c4e33a923db04ed56c55e77e7c494f88
[theme-dark]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/resources/dev/goldberry/css/nord-dark.css
[theme-light]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/resources/dev/goldberry/css/nord-light.css
[button-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L502-L555
[outlined-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L635-L657
[link-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L601-L614
[toggle-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L958-L1012
[tab-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L3659-L3699
[time-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L2778-L2785
[calendar-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L3036-L3043
[step-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L5659-L5705
[input-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L2361-L2383
[select-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L2125-L2145
[focus-rule]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L394-L425
[focus-router]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/input/PointerRouter.java#L1247-L1259
[horizontal-fields]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L2236-L2258
[type-scaling]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/css/Typography.java#L193-L220
[density]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/density-compact.css
[button-renderer]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/java/dev/goldberry/widgets/controls/button/Button.java#L210-L227
[select-label]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L2171-L2176
[company-column]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/example/src/main/java/dev/goldberry/example/ui/collections/CompanyCard.java#L97-L107
[table-header-id]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/java/dev/goldberry/widgets/panel/table/TableHead.java#L112-L124
[counter-rule]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/example/src/main/resources/dev/goldberry/example/chapter-controls.css#L17-L23
[table-body-id]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/java/dev/goldberry/widgets/panel/table/Table.java#L227-L242
[company-frame]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/example/src/main/resources/dev/goldberry/example/showcase.css#L655-L665
[collection-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/example/src/main/resources/dev/goldberry/example/chapter-collections.css#L17-L24
[reading-size]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/example/src/main/java/dev/goldberry/example/ui/shell/ReadingSize.java#L29-L38
[card-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L4490-L4535
[showcase-cards]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/example/src/main/resources/dev/goldberry/example/showcase.css#L39-L175
[shell-css]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/example/src/main/resources/dev/goldberry/example/chapter-shell.css
[screen-pictures]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/example/src/test/java/dev/goldberry/example/book/pictures/ScreenPicturesTest.java
[picture-camera]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/example/src/test/java/dev/goldberry/example/book/pictures/PictureCamera.java
[gallery-golden]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/example/src/test/java/dev/goldberry/example/GalleryGoldenTest.java#L113-L155
[text-scale-test]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/example/src/test/java/dev/goldberry/example/GalleryTextScaleTest.java
[contrast-test]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/test/java/dev/goldberry/widgets/theme/ContrastTest.java
[backdrop-test]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/test/java/dev/goldberry/widgets/theme/BackdropContrastTest.java
[img-buttons-dark]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/screen-buttons-dark.webp
[img-buttons-light]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/screen-buttons-light.webp
[img-forms-dark]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/screen-forms-dark.webp
[img-forms-light]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/screen-forms-light.webp
[img-collections-dark]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/screen-collections-dark.webp
[img-collections-light]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/screen-collections-light.webp
[img-navigation-dark]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/screen-navigation-dark.webp
[img-panels-dark]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/screen-panels-dark.webp
[img-panels-light]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/screen-panels-light.webp
[img-steps-light]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/steps-light.webp
[img-steps-dark]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/steps-dark.webp
[img-tabs-light]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/tabs-light.webp
[img-button-light]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/button-light.webp
[wcag-text]: https://www.w3.org/WAI/WCAG22/Understanding/contrast-minimum.html
[wcag-nontext]: https://www.w3.org/WAI/WCAG22/Understanding/non-text-contrast
[computed-text-flow]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/css/ComputedStyle.java#L3000-L3021
[overrun-filter]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/paint/overflow/Overrun.java#L40-L76
[overflow-watch]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/paint/tree/OverflowWatch.java#L64-L92
[tree-hover]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L4175-L4183
[check-states]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L758-L807
[chip-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L1599-L1719
[chip-implementation]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/java/dev/goldberry/widgets/controls/chip/Chip.java
[time-columns-state]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/java/dev/goldberry/widgets/form/timepicker/columns/TimeColumnsState.java#L65-L96
[time-columns-box]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/java/dev/goldberry/widgets/form/timepicker/columns/TimeColumnsBox.java#L73-L103
[time-roving]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L2778-L2792
[dialog-example]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/components/overlays.md#L60-L85
[img-dialog-light]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/book/src/images/dialog-light.webp
[dialog-action]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/java/dev/goldberry/widgets/overlay/dialog/DialogAction.java#L59-L75
[dialog-state]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/java/dev/goldberry/widgets/overlay/dialog/DialogState.java#L175-L223
[dialog-panel]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/java/dev/goldberry/widgets/overlay/dialog/DialogPanel.java#L120-L138
[design-system]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/docs/design-system.md
[compact-hit-contract]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L700-L710
[legend-styles]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L5313-L5430
[legend-entry]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/java/dev/goldberry/widgets/data/linechart/ChartLegendEntry.java#L29-L88
[chip-dot-rules]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/widgets/src/main/resources/dev/goldberry/widgets/controls.css#L1720-L1779
[icon-implementation]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/icon/Icon.java
[popup-model]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/Popup.java#L47-L62
[custom-inheritance]: https://github.com/DigitalSmile/goldberry/blob/a823be98c4e33a923db04ed56c55e77e7c494f88/core/src/main/java/dev/goldberry/css/cascade/StyleResolver.java#L986-L1016
[current-revision]: https://github.com/DigitalSmile/goldberry/commit/8286043f0d2b9855d4676ccbc47d5a1abbafcf87
[nord-guidance]: https://www.nordtheme.com/docs/colors-and-palettes/
[fluent-tokens]: https://fluent2.microsoft.design/design-tokens
[adwaita-colors]: https://gnome.pages.gitlab.gnome.org/libadwaita/doc/main/css-variables.html
[windows-layering]: https://learn.microsoft.com/en-us/windows/apps/design/signature-experiences/layering
[apple-focus]: https://developer.apple.com/design/human-interface-guidelines/focus-and-selection
[fluent-layout]: https://fluent2.microsoft.design/layout
[gnome-type]: https://developer.gnome.org/hig/guidelines/typography.html
[lucide-stroke]: https://lucide.dev/guide/lucide/basics/stroke-width
[gnome-dialogs]: https://developer.gnome.org/hig/patterns/feedback/dialogs.html
[winui-dialogs]: https://learn.microsoft.com/en-us/windows/apps/develop/ui/controls/dialogs-and-flyouts/dialogs
[apple-alerts]: https://developer.apple.com/design/human-interface-guidelines/alerts
