# Default controls in context

## Choosing a surface

Group related controls with a heading and spacing. Use a `panel` or `card`
when a region needs an edge. A stock card has 12 px padding, an 8 px gap
and a quiet border. Only `card.interactive:hover` adds the first shadow.
Attach the action separately. Dialogs have a stronger shadow and a scrim.
Native popup edges fit inside their windows. Define local colour overrides
at the popup root when necessary. A selector can see the opener, but a
custom property follows the physical parent chain.

The neutral `--gb-control-bg` family supplies the default button, badge,
switch track and segmented plate through their component tokens. A ghost
button has no resting fill. Use `--gb-accent-text` on a neutral surface,
`--gb-accent` for marks such as the selected tab underline, and
`--gb-button-primary-bg` with `--gb-button-primary-text` on a selected
date, time or current step. For a success tick on a solid fill, use the
success badge pair. For a status mark on a neutral surface use its
`-line` token. Test hover and press on each supported parent.

## Line spacing and alignment

The line height sets the distance between successive baselines. CSS splits
extra space equally above and below the text. A smaller line height brings
the lines closer together and can make glyphs overlap. The default
unitless ratio gives 15 px text a 20 px line and follows a size change. A length sets a distance that a child can inherit
even if it changes font size. User text scaling applies once to both.

Use `align-items: baseline` for text of different sizes such as a value and
its unit. The first line supplies the baseline, including any top padding
and border. Use `align-items: center` for a toolbar of independent controls.
Percentage padding on every edge uses the containing width. Paint and
pointer coordinates follow the padding resolved during layout.

For custom drawing, `Fonts.of(typography)` returns the natural font metrics.
`Fonts.forLine(typography)` includes CSS leading in the ascent and line
height. Use `Font.naturalLineHeight()` to check how much space the face
itself needs. The font book owns both results.

## Labels and fields

A stock button shows a single line and ellipsizes when constrained. It keeps
the complete action name for semantics. Supply a tooltip for an important
label that may be shortened. For an action that must always show its
entire label, allow the button to grow. To space the examples in the
button guide, give the row `.button-samples { gap: 8px }`.

<div class="gb-tabs">

```kdl
button class="multiline" "Export selected application settings"
```

```java
new Button("Export selected application settings").styled("multiline");
```

</div>

Regular and compact desktop controls start at 32 and 28 logical pixels.
List rows start at 32 and 26. Chips start at 24. Keep 32 by 32 as the
usual desktop target where space permits. Use the spacing ramp for groups
and allow component geometry such as the 6 px icon gap. Text scale and
display scale are independent. Single-line inputs, selects and the editors
inside pickers grow when the font and insets need more space. Horizontal
field labels align with the first value line even with help or errors below.

Toggle, checkbox and radio labels wrap inside a narrow column. Inline
radio groups can wrap between options. Buttons, badges and segmented
controls grow with the line and its insets. Selecting a chip keeps its
label in place. A text input measures the styled value for its caret
and selection. The input method's composition line stays below the text.

An editable field has a distinct `--gb-field-border`. A pointer click
activates the edge. Keyboard focus adds an outer ring. An invalid field
keeps its validation edge and adds the ring when focused by either route.
A read-only editor can still take focus for selection. Disabled editors
are dimmed. A selected status chip keeps its status fill and has a separate
selection stroke. Its outlined variant uses a status edge and, when present,
a matching dot at rest. Dimmed chips are disabled. In a chart legend only
the swatch fades when a series is hidden. Click the entry to change the
visible series.

## Keyboard and styling choices

The time popup accepts arrow keys. Left and Right move the inner ring
between selected values. Up and Down change the active wheel. Home and End
reach its first and last values. The ring uses the foreground of the
selected pair. A checked or mixed tree indicator retains its accent fill
as the row responds to the pointer.

Style a table body with `table#people list` and its headers with
`table#people table-header`. The column key identifies data. Give a header
its own CSS ID with `column.headerId("person-name")`. Row focus names stay
qualified by the table ID.

The action bar orders auxiliary, dismissive, destructive and affirmative
actions. An affirmative action defaults to primary emphasis and accepts
Enter. A dismissive action defaults to secondary emphasis and handles Escape
unless the dialog has a close handler. A destructive action defaults to an
outlined danger button. A neutral action defaults to quiet emphasis. Any
role can have `primary`, `secondary` or `quiet` emphasis. At most one action
can be the default. To leave Enter unassigned, turn off the affirmative
default or omit that role. A focused editor can consume Enter. Tabbing to
a button lets Enter activate it directly.

<div class="gb-tabs">

```kdl,ignore
dialog title="Delete the draft?" {
  action role="dismissive" press="app.cancel" "Cancel"
  action role="destructive" emphasis="primary" default=#false press="app.delete" "Delete"
}
```

```java
new Dialog("Delete the draft?",
        new DialogAction("Cancel", Role.DISMISSIVE, this::cancel),
        new DialogAction("Delete", Role.DESTRUCTIVE, Emphasis.PRIMARY, false, this::delete));
```

</div>

## Journey planner

Open **Demos → Journey planner** in Showcase. The Company tab filters and
sorts a table while keeping selection and a count. Settings validates a
byline beside read-only and disabled values. Journal shows the saved
byline and lets you save, discard or cancel an edit. The example keeps its
state for the current visit. Use **Show notes** to read catalogue
explanations and **Sections** to jump inside longer chapters.

<div class="gb-shot"><img class="gb-light" src="../images/journey-company-light.webp" alt="Filtered company table with a toolbar and selection count"><img class="gb-dark" src="../images/journey-company-dark.webp" alt="Filtered company table with a toolbar and selection count"><p>Company</p></div>
<div class="gb-shot"><img class="gb-light" src="../images/journey-settings-light.webp" alt="Journal settings with byline validation and access fields"><img class="gb-dark" src="../images/journey-settings-dark.webp" alt="Journal settings with byline validation and access fields"><p>Settings</p></div>
<div class="gb-shot"><img class="gb-light" src="../images/journey-journal-light.webp" alt="Journal with a save confirmation over the draft"><img class="gb-dark" src="../images/journey-journal-dark.webp" alt="Journal with a save confirmation over the draft"><p>Journal</p></div>
