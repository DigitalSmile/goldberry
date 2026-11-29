# goldberry.dev landing page

Run `python3 -m http.server -d site 8000` to preview the landing page. To
include the guide and check the HTML that GitHub Pages serves, build into a
temporary directory from the repository root.

```sh
goldberry_site=$(mktemp -d)
cp -R site/. "$goldberry_site/"
MDBOOK_OUTPUT__HTML__SITE_URL=/docs/ mdbook build book -d "$goldberry_site/docs"
node site/build.mjs "$goldberry_site"
python3 -m http.server -d "$goldberry_site" 8000
```

| To change | Edit |
|---|---|
| Headings, hero and navigation | `index.html` |
| Components, FAQ, code samples and performance figures | `content.js` |
| Release notes and upgrade link | `news.js`. Put the newest published release first so its link appears above the headline |
| Install version | GitHub Pages reads the newest numbered release in `CHANGELOG.md`. Set `content.js`'s `version` to match for local previews |
| Showcase downloads | `downloads` in `content.js`. Once the files are attached to the public GitHub Release, record its version and the exact filenames. A page built for a different version links to the release list |
| Showcase gallery | Put 1200 × 900 WebP copies of the toolkit's golden images from `example/src/test/resources/golden/` in `assets/shots/`. Set each image's tab label, alt text and caption in `content.js` |
| Page title and search metadata | `seo` in `content.js` and the local preview defaults in `index.html` |
| Layout and themes | `assets/style.css`. Check a narrow viewport, both themes and keyboard navigation for the gallery and code tabs |
| Analytics and consent | `assets/consent.js`. Raise its `VERSION` when what is counted changes so returning visitors can choose again |
| Privacy policy | `privacy.html`. Update its date when the policy changes |

Group features around a task someone can do with Goldberry. Link to the guide
chapters that show how the features work together. Keep release-specific changes
in `news.js` and the full widget list in the component guide.

Run `node --test "site/test/*.test.mjs" "book/test/*.test.mjs"` before sending a
change. The [Pages workflow](../.github/workflows/pages.yml) also checks guide
links with `SiteTest` on JDK 25. The build and browser preview share the renderer
in `assets/render.js`. Published pages render content before JavaScript runs.
The build also writes search metadata, `robots.txt`, `sitemap.xml` and `llms.txt`.
