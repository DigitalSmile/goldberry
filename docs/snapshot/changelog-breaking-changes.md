# Breaking changes

- Exhaustive Java switches over `dev.goldberry.markdown.model.Inline` must
  handle the new `Formula` subtype. Use `Formula.delimited()` to retain its
  source in plain-text output. Enable `MarkdownExtension.MATH` or set
  `math=#true` on `markdown-view` to parse Markdown formula delimiters.

- The Gradle plugin resolves the weaver from the selected plugin release.
  Remove any `weaverVersion` assignment from `goldberry { }` when upgrading.
  Use the plugin version in `plugins { }` to select the matching release.
