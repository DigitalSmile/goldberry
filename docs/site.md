# goldberry.dev deployment

GitHub Pages serves the landing page at `/` and the mdBook at `/docs/`.
Use the [site README](../site/README.md) to edit and preview the page, and the
[book runbook](book.md) to maintain the guide.

## Build and deployment

The [Pages workflow](../.github/workflows/pages.yml) runs on relevant changes
to `master`, pull requests, a weekly schedule and manual dispatch. The
workflow builds the site on a pull request. On other triggers it also deploys
through the `github-pages` environment.

The build places the static site at the artifact root and builds the guide
under `docs/` with mdBook 0.5.4. The prerenderer reads the latest numbered
release in `CHANGELOG.md` before generating the landing page and search
metadata. Download URLs follow the tag and filenames recorded in the release
entry in `site/content.js`.

[Book and site checks](verification.md#book-and-site-checks)

## Domain configuration

Use **GitHub Actions** as the Pages source. The repository's custom domain
is `goldberry.dev`, also named by `site/CNAME`. To restore a deployment,
verify the domain with the GitHub account, point its DNS to GitHub Pages,
and enable **Enforce HTTPS** after the certificate is ready.

Consent and privacy changes belong in `site/assets/consent.js` and
`site/privacy.html`.

[Hosting decision](../book/src/adr/0509-goldberry-dev-is-the-landing-page-and-the-book-is-its-docs.md)
