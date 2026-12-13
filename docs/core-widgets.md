# Core widget development

The `goldberry-widgets` module provides the built-in widget catalogue. Core
provides the widget and element contracts, the style and layout engines, and
rendering. The guide is the current reference for node names, attributes,
examples, and keyboard and pointer behavior.
[Widget catalogue](../book/src/components/index.md), [Design system](design-system.md)

The [widget expansion plan](widget-expansion-plan.md) gives the proposed
controls and their delivery order.

Published widget packages sit under `dev.goldberry.widgets`. Keep the widget
and its private parts together. Export an API package when applications
construct or configure its controls. Java code owns composition and persistent
state lives in the element or `State`. Models supply values and actions.
KDL names the widgets, values and actions, and CSS supplies appearance.
[Markup contract](../book/src/guide/markup.md), [Module exports](../widgets/src/main/java/module-info.java)

## 1. Layout and drawing

The `core` packages provide rows, columns, stacks, scrolling, masonry,
affixes, image and canvas primitives, icons and QR codes. The first child of a
`stack` stays in flow and the remaining children layer over it. `masonry` uses
measured item heights while `scroll` culls content outside the viewport.
[Layout guide](../book/src/layout/index.md), [Drawing guide](../book/src/components/drawing.md)

## 2. Text

The `text` package provides plain text, links and rich text. Rich display keeps
run-level interaction and selection in the element. Editing belongs to the
form widgets. [Text guide](../book/src/components/text.md)

## 3. Controls

The `controls` packages cover presses, choices, value controls and indicators.
A control receives its value and reports a proposed change to the caller.
Composite controls use the documented keyboard navigation and focus rules.
[Buttons](../book/src/components/buttons.md), [Choices](../book/src/components/choices.md),
[Values](../book/src/components/values.md)

## 4. Forms

The `form` packages contain fields and validation, single-line and multiline
text controls, marked text input, and code, date, time and colour entry.
Editing keeps selection and history in the editor even when the application
supplies replacement values. The user guide covers spelling and rich
clipboard formats. [Forms guide](../book/src/components/forms.md)

Spelling in `text-input`, `text-area` and `rich-input` is opt-in. Applications
supply a dictionary. The native Showcase embeds the SCOWL English dictionary.
[Setup](../book/src/components/forms.md#spell-checking) ·
[Provider decision](../book/src/adr/0733-spelling-is-checked-by-lucenes-hunspell-in-a-module-of-its-own.md)

## 5. Panels

The `panel` packages include panels, cards, group boxes, tabs, accordions,
carousels, loading placeholders and statistics. See the layout guide for the
split pane, whose child placement follows its splitter.
[Panels guide](../book/src/components/panels.md), [Split pane](../book/src/layout/split-pane.md)

## 6. Navigation

The `nav` packages provide breadcrumbs, steps and wizards. These display
progress or position while the application owns the destination or current
step. [Navigation guide](../book/src/components/navigation.md)

## 7. Overlays

The `overlay` packages provide dialogs, popovers, messages, the performance
HUD, toast queues and tours. Tooltips attach through widget attributes.
Overlay placement, focus and lifetime depend on the host and the type of
overlay called for. [Overlays guide](../book/src/components/overlays.md),
[Window overlays](../book/src/guide/windows.md#overlays-and-popups)

## 8. Menus

The `menu` package contains menus, items and menu bars. Menu actions are
independent of how the menu opens. The same item model supports context menus
and the native macOS menu bar where available. [Menu guide](../book/src/components/menus.md)

## 9. Desktop shell

The `shell` packages expose the tray and external page launching.
`core.web` contains the embedded web-view widget and delegates to the
installed engine. [Tray icon](../book/src/components/menus.md#the-tray-icon),
[Embedded web view](../book/src/components/content.md#the-web-view)

## 10. Collections

Lists, tables, trees, the calendar and timelines live under `panel`.
Lists and tables support vertical virtualization. Tables report sort and
resize requests while the application owns data order and column values.
[Collections guide](../book/src/components/collections.md),
[Calendar](../book/src/components/forms.md#date-picker), [Timeline](../book/src/components/panels.md#timeline)

## 11. Charts

The `data` packages include charts, sparklines and their shared plot
primitives. [Chart design](charts.md), [Chart guide](../book/src/components/charts.md)

## Cross-cutting checks

Document each new markup widget in the guide with its real node name and a
runnable example. Add the catalogue row, markup registration, design metrics,
semantic roles, keyboard behavior and a Showcase card.
[Widget development checks](verification.md#widget-development-checks)
