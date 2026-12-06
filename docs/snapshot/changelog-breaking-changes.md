# Breaking changes

- Exhaustive Java switches over `dev.goldberry.markdown.model.Inline` must
  handle the new `Formula` subtype. Use `Formula.delimited()` to retain its
  source in plain-text output. Enable `MarkdownExtension.MATH` or set
  `math=#true` on `markdown-view` to parse Markdown formula delimiters.
