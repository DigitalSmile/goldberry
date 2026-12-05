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
entry in `site/content.js`. Check the published filenames before updating
that entry.

To run the site checks on JDK 25 from the repository root:

```sh
node --test "site/test/*.test.mjs" "book/test/*.test.mjs"
./gradlew -p tooling/build-logic test --tests 'dev.goldberry.build.site.*'
```

`SiteTest` checks links and release metadata against the sources. The workflow
also checks the paths in `site/content.js` and `site/news.js` against the
assembled artifact.

## Domain configuration

Use **GitHub Actions** as the Pages source. The repository's custom domain
is `goldberry.dev`, also named by `site/CNAME`. To restore a deployment,
verify the domain with the GitHub account, point its DNS to GitHub Pages,
and enable **Enforce HTTPS** after the certificate is ready.

After deploying, check the landing page, `/docs/`, `/sitemap.xml`,
`/robots.txt` and `/llms.txt`. Consent and privacy changes belong in
`site/assets/consent.js` and `site/privacy.html`. The Node tests cover the
consent script and the book's screenshot viewer.

[Hosting decision](../book/src/adr/0509-goldberry-dev-is-the-landing-page-and-the-book-is-its-docs.md)
