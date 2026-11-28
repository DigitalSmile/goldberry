import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import vm from "node:vm";

const site = fileURLToPath(new URL("../", import.meta.url));

test("the built site uses the latest numbered release for install commands", (t) => {
  const output = mkdtempSync(join(tmpdir(), "goldberry-site-"));
  t.after(() => rmSync(output, { recursive: true, force: true }));
  mkdirSync(join(output, "assets"));
  copyFileSync(join(site, "index.html"), join(output, "index.html"));

  execFileSync(process.execPath, [join(site, "build.mjs"), output]);
  const versionScript = readFileSync(join(output, "assets/version.js"), "utf8");
  const version = versionScript.match(/GOLDBERRY_VERSION = "([^"]+)"/)?.[1];
  const heading = readFileSync(join(site, "..", "CHANGELOG.md"), "utf8")
    .split("\n")
    .find((line) => line.startsWith("## ") && / — \d{4}-\d{2}-\d{2}$/.test(line));
  assert.equal(version, heading?.split(" ")[1]);
  assert.match(version, /^\d{4}\.\d+(?:\.\d+)?$/);

  const browser = { window: {} };
  vm.runInNewContext(readFileSync(join(site, "content.js"), "utf8"), browser);
  assert.equal(browser.window.SITE.version, version,
    "the browser-only preview should use the same install coordinates");

  const html = readFileSync(join(output, "index.html"), "utf8");
  assert.ok(html.includes(`dev.goldberry:goldberry-bom:${version}`));
  assert.ok(html.includes("releases/latest/download/goldberry-showcase-native-linux-x64.tar.gz"));
  assert.ok(html.includes("docs/components/drawing.html"));
});
