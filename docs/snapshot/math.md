# Mathematical formulas

Add `dev.goldberry:goldberry-math` for `math-view` and baseline-relative formula
layout. The module uses Goldberry's existing renderer and fonts. With
`goldberry-html` present, it also draws formulas in Markdown previews.

## `math-view`

Pass TeX as the argument. KDL raw strings keep the backslashes in TeX source.
The formula inherits its font size and colour. Set `text-align: center` in CSS
when a display should be centred in its available width.

<div class="gb-tabs">

```kdl
math-view name="Two by two matrix" #"\begin{bmatrix} 1 & 2 \\ 3 & 4 \end{bmatrix}"#
```

```java
import dev.goldberry.math.view.MathView;
import dev.goldberry.widget.attr.Attributes;

var matrix = new MathView("\\begin{bmatrix} 1 & 2 \\\\ 3 & 4 \\end{bmatrix}")
    .withAttributes(Attributes.NONE.name("Two by two matrix"));
```

</div>

Use `bind=` to follow an application-owned TeX property. The view reports a
text role and uses the source as its semantic name unless the application
supplies `name=`. It creates no keyboard tab stop.

## Math in Markdown

Opt in per Markdown view. Use `$…$` between words and put `$$…$$` in its own
paragraph for a centred display. The fractions, roots and scripts use the
same baseline as neighbouring words and contribute to the line height. A
formula wraps as one unit. Copying a selection preserves its TeX delimiters.

<div class="gb-tabs">

```kdl
markdown-view math=#true #"Take $\frac{1}{2}$ of the sample."#
```

```java
import dev.goldberry.markdown.MarkdownExtension;
import dev.goldberry.markdown.MarkdownSyntax;
import dev.goldberry.markdown.view.MarkdownView;

var syntax = MarkdownSyntax.gitHub().with(MarkdownExtension.MATH);
var preview = MarkdownView.of("Take $\\frac{1}{2}$ of the sample.", syntax);
```

</div>

With the formula renderer absent, the preview shows the delimited source in
monospace. HTML export emits escaped source so it can also be read as text.
The `math-view` widget and the Markdown preview show unsupported formulas as
literal TeX.

## Supported TeX

| Syntax | Result |
|---|---|
| `\frac{a}{b}` | Stacked numerator and denominator |
| `\sqrt{x}` | Square root |
| `x_i^2`, `x^{a+b}` | Subscripts and superscripts |
| `\begin{matrix} a & b \\ c & d \end{matrix}` | Rectangular matrix |
| `pmatrix`, `bmatrix` | Matrix with parentheses or square brackets |
| `\alpha`, `\pi`, `\times`, `\leq`, `\sum` | Named Greek letters and common operators |
| `\,`, `\:`, `\;`, `\ ` | Explicit spaces |

Braces group an expression. In matrix environments `&` separates columns
and `\\` separates rows. Formulas use literal printable Unicode, with TeX
escapes for syntax characters. Source whitespace outside explicit spaces is
ignored. The implementation uses toolkit font metrics and supports the
listed subset. Source is limited to 4,096 UTF-16 code units and 64 active
nesting levels. Longer fallback previews end with an ellipsis.

## Drawing a formula

`Formula.of(tex)` keeps the source and an optional diagnostic. Call
`Formula.layout(size, shaper)` with a shaper that takes a string and a font
size in logical pixels. The resulting width, ascent and descent let custom
paint code reserve its space and pass the shared baseline to `paint`. Keep
its fonts open until painting is finished.

## Component catalogue addition

| Node | Guide |
|---|---|
| [`math-view`](#math-view) | Mathematical formulas |
