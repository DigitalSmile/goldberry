# Widget expansion plan

Start with three additions to `goldberry-widgets`. A number field supplies the numeric editor for a property grid. A command palette can ship independently by extracting the working Showcase implementation. Use the property grid first in a workflow inspector, where selection, validation and model updates can be tested together.

## 1. Number field

**`number-field`** lets someone type a precise value or step it with the keyboard. Use the existing text input for editing and selection. Offer minimum, maximum, decimal step and a unit label. Keep the editable text in widget state and the committed number in the application model.

Implement typing and commit first, then arrow-key stepping and bounds. On Enter, propose a valid value. Follow the form's validation path for an incomplete or out-of-range entry. Escape restores the committed value. Render the unit outside the editable text so selecting and replacing the number is predictable. [Form controls](../book/src/components/forms.md)

**Acceptance.** With a step of 0.25, type `-`, finish typing `-1.25`, and commit. The model receives one valid number. Stepping up yields `-1.00`. Test both bounds, an invalid commit and cancellation.

## 2. Command palette

**`command-palette`** lets an application expose actions and destinations through a searchable overlay. Extract the search field, fuzzy matching, result navigation and activation from Showcase. Define entries with stable IDs, labels and optional groups. Let the application supply entries, retain recent IDs and handle activation. Keep Showcase navigation in its adapter. [Showcase palette](../example/src/main/java/dev/goldberry/example/ui/search/CommandPalette.java) · [Fuzzy matcher](../example/src/main/java/dev/goldberry/example/ui/search/FuzzyMatcher.java)

**Acceptance.** Migrate Showcase search to the reusable widget and add a second example that runs application commands. Open it from the keyboard, narrow the list, move to a result, and press Enter. Verify that exactly one command runs. Escape should dismiss the palette and return focus to the invoker. A removed recent entry should disappear from the results.

## 3. Property grid

**`property-grid`** edits one selected object. Give the application descriptors for property ID, group, label, editor, current value and reset behavior. Start with text, number, choice and color editors. Reuse the existing controls and report edits with the property ID so the model can validate and apply them.

Build a two-column inspector with keyboard traversal, inline validation and per-property reset. Preserve the active editor while the same object is refreshed. Key drafts by object and property so changing selection cannot apply a pending edit to the next object.

**Acceptance.** Inspect an approval step, change its label and timeout, reject an invalid timeout and reset the original value. Switch steps with a draft open and verify that the next step shows its own values. The demo can start with a list of steps and then use the diagram view as its selection source. [Content module plan](content-modules-plan.md)

## Further additions

The split button and range slider are small, independent additions. The tree table, filter builder and dock layout each warrant a dedicated example to settle their model and keyboard behavior.

| Proposed widget | Implementation | Acceptance fixture |
|---|---|---|
| `split-button` | Compose a primary action with a separate menu trigger. Bind the current default to the model and reuse the menu's keyboard behavior. | Choose “Run native” from the menu, then repeat it with the primary button. Opening or dismissing the menu must leave the run count unchanged. |
| `range-slider` | Track two focusable handles and report a single interval. Keep the active handle identifiable where endpoints meet. | Trim a clip with the pointer, bring both endpoints together, and separate them again using only the keyboard. Check the reported endpoints after each change. |
| `tree-table` | Flatten expanded nodes into a virtualized row list with stable IDs. Reuse table columns and tree expansion. Preserve row selection when the model refreshes. | Expand a Gradle module to compare task durations. Collapse it while a child is focused and verify focus returns to the parent. |
| `filter-builder` | Let the application supply fields, operators and typed value editors. Represent AND/OR groups as an expression the application can save and restore. | Build “Status is Open AND (Priority is High OR Owner is me)”, save and reopen it, then edit one rule. Verify grouping and value types survive the round trip. |
| `dock-layout` | Represent docked tab groups and splits with stable panel IDs. Support moving panels by drag or keyboard and restoring a saved layout. Consider floating windows after single-window restore works. | Move an inspector beside an editor, restart, and restore the arrangement. Repeat after removing a panel from the application and verify the remaining panels are reachable. |

## Delivering a widget

Register its KDL name, document its Java and markup forms, and include a runnable Showcase example. Define CSS parts, focus order and semantic names alongside pointer behavior. Use offscreen interaction tests for keyboard operation, validation, model updates and focus restoration. Check light and dark rendering for the states that change appearance. [Widget development](core-widgets.md) · [Testing](testing.md)
