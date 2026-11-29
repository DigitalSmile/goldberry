# ADR-0757: The site pins Showcase downloads to the release

- **Status:** Accepted
- **Date:** 2026-11-29
- **Relates to:** [Release runbook](../../releasing.md)

## Context

The landing page takes its install version from the changelog. Maven artifacts
and Showcase executables can reach Maven Central and GitHub on different
schedules. A download URL that resolves GitHub's latest release can temporarily
send readers to a different version and assumes that release has the same files.

## Decision

Record the public Showcase asset names for a specific release in the site
content. Render direct download links when that version matches the page's
install version. Link to the GitHub release list while the assets are pending.
Use the same renderer for the static GitHub Pages build and the local preview.

## Alternatives considered

GitHub's latest-release alias has little maintenance cost, but the alias can
move between site builds. Fetching the asset list in the browser would make
direct download links depend on an API request. The build can publish the
known links as plain HTML.

## Consequences

Recording assets adds one step to a site refresh. Readers can use the links
with JavaScript disabled, and install commands and direct downloads refer to
the same release throughout the lifetime of a published page.
