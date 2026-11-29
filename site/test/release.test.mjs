import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import vm from "node:vm";

const site = fileURLToPath(new URL("../", import.meta.url));

function buildSite(t, version = "") {
  const output = mkdtempSync(join(tmpdir(), "goldberry-site-"));
  t.after(() => rmSync(output, { recursive: true, force: true }));
  mkdirSync(join(output, "assets"));
  copyFileSync(join(site, "index.html"), join(output, "index.html"));
  execFileSync(process.execPath, [join(site, "build.mjs"), output, version]);

  return {
    html: readFileSync(join(output, "index.html"), "utf8"),
    version: readFileSync(join(output, "assets/version.js"), "utf8").match(/GOLDBERRY_VERSION = "([^"]+)"/)?.[1],
    overview: readFileSync(join(output, "llms.txt"), "utf8")
  };
}

function preview() {
  const browser = vm.createContext({ window: {} });
  for (const file of ["content.js", "news.js", "assets/icons.js", "assets/render.js"]) {
    vm.runInContext(readFileSync(join(site, file), "utf8"), browser, { filename: file });
  }
  return browser.window;
}

test("the built site and local preview use the same numbered release", (t) => {
  const page = buildSite(t);
  const heading = readFileSync(join(site, "..", "CHANGELOG.md"), "utf8")
    .split("\n")
    .find((line) => line.startsWith("## ") && / — \d{4}-\d{2}-\d{2}$/.test(line));
  assert.equal(page.version, heading?.split(" ")[1]);
  assert.match(page.version, /^\d{4}\.\d+(?:\.\d+)?$/);

  const { SITE, GoldberryRender } = preview();
  assert.equal(SITE.version, page.version);
  assert.ok(page.html.includes("<body data-prerendered>"));
  assert.ok(page.html.includes(GoldberryRender.quickDeps(SITE)));
  assert.ok(page.html.includes(GoldberryRender.downloads(SITE)));
  assert.ok(page.html.includes("dev.goldberry:goldberry-bom:" + page.version));
  assert.ok(page.html.includes("&lt;version&gt;" + page.version + "&lt;/version&gt;"));
  assert.ok(page.html.includes(GoldberryRender.announce()));
  assert.ok(page.overview.includes("dev.goldberry:goldberry-bom:" + page.version));

  const downloads = [...page.html.matchAll(/href="([^"]+\/releases\/download\/v[^"]+)"/g)].map((match) => match[1]);
  const expectedDownloads = SITE.downloads?.version === page.version ? SITE.downloads.items.length : 0;
  assert.equal(downloads.length, expectedDownloads);
  downloads.forEach((url) => assert.ok(url.includes("/download/v" + page.version + "/")));
});

test("a build for a version without registered Showcase assets links to the releases page", (t) => {
  const page = buildSite(t, "2099.1");
  assert.ok(page.html.includes("dev.goldberry:goldberry-bom:2099.1"));
  assert.match(page.html, /href="https:\/\/github\.com\/DigitalSmile\/goldberry\/releases">Browse releases/);
  assert.doesNotMatch(page.html, /\/releases\/(?:latest\/)?download\//);
});

test("the feature section and plain-text overview share the grouped cards and guide links", (t) => {
  const page = buildSite(t);
  const { SITE, GoldberryRender, GB_ICONS } = preview();
  assert.ok(page.html.includes('data-slot="features">' + GoldberryRender.features(SITE)));

  for (const feature of SITE.features) {
    assert.ok(GB_ICONS[feature.icon], "missing icon for " + feature.title);
    assert.ok(page.overview.includes(feature.title + ". " + feature.text));
    for (const [label, href] of feature.links) {
      assert.ok(page.html.includes('href="' + href + '">' + label));
      assert.ok(page.overview.includes("[" + label + "](" + SITE.seo.url + href + ")"));
    }
  }
});

test("each Showcase tab labels a rendered screen with a link to the source image", (t) => {
  const page = buildSite(t);
  const { SITE } = preview();

  SITE.shots.forEach(({ file, alt }, index) => {
    const src = "assets/shots/" + file;
    assert.ok(page.html.includes('id="shot-tab-' + index + '" aria-controls="shot-' + index + '"'));
    const panel = 'role="tabpanel" id="shot-' + index + '" aria-labelledby="shot-tab-' + index + '"';
    assert.ok(page.html.includes(panel + (index ? " hidden>" : ">")));
    assert.ok(page.html.includes('src="' + src + '" width="1200" height="900" loading="lazy" decoding="async" alt="' + alt + '"'));
    assert.ok(page.html.includes('href="' + src + '">Open full-size image'));
    assert.equal(readFileSync(join(site, src)).toString("ascii", 8, 12), "WEBP");
  });
});
