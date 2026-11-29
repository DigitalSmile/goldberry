import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import vm from "node:vm";

const source = readFileSync(new URL("../assets/site.js", import.meta.url), "utf8");

function element() {
  const attributes = new Map();
  const listeners = new Map();
  return {
    dataset: {},
    getAttribute: (name) => attributes.get(name),
    setAttribute: (name, value) => attributes.set(name, value),
    addEventListener: (type, callback) => listeners.set(type, callback),
    fire: (type, event) => listeners.get(type)?.(event)
  };
}

function page() {
  const theme = element();
  const systemTheme = element();
  systemTheme.matches = false;
  const root = element();
  const elements = new Map([["theme", theme]]);
  const tabs = [];
  const panels = [];
  let focus = null;

  for (let index = 0; index < 3; index++) {
    const tab = element();
    tab.setAttribute("aria-controls", "panel-" + index);
    tab.setAttribute("aria-selected", String(index === 0));
    tab.tabIndex = index ? -1 : 0;
    tab.focus = () => { focus = tab; };
    const panel = { hidden: index !== 0 };
    elements.set("panel-" + index, panel);
    tabs.push(tab);
    panels.push(panel);
  }

  const state = new Map([["gb-stars", JSON.stringify({ n: 0, at: Date.now() })]]);
  vm.runInNewContext(source, {
    window: { SITE: {}, GB_ICONS: {} },
    document: {
      body: { hasAttribute: (name) => name === "data-prerendered" },
      documentElement: root,
      getElementById: (id) => elements.get(id),
      querySelector: () => null,
      querySelectorAll: (selector) => selector === '[role="tablist"]' ? [{ querySelectorAll: () => tabs }] : []
    },
    matchMedia: () => systemTheme,
    localStorage: { getItem: (key) => state.get(key), setItem: (key, value) => state.set(key, value) }
  });

  return { theme, systemTheme, root, tabs, panels, state, focused: () => focus };
}

test("horizontal tabs wrap and respond to Home and End", () => {
  const { tabs, panels, focused } = page();
  function press(index, key) {
    let prevented = false;
    tabs[index].fire("keydown", { key, preventDefault: () => { prevented = true; } });
    return prevented;
  }
  function assertActive(active) {
    assert.equal(focused(), tabs[active]);
    assert.deepEqual(tabs.map((tab) => tab.getAttribute("aria-selected")), tabs.map((_, index) => String(index === active)));
    assert.deepEqual(tabs.map((tab) => tab.tabIndex), tabs.map((_, index) => index === active ? 0 : -1));
    assert.deepEqual(panels.map((panel) => panel.hidden), panels.map((_, index) => index !== active));
  }

  assert.equal(press(0, "ArrowLeft"), true);
  assertActive(2);
  assert.equal(press(2, "ArrowRight"), true);
  assertActive(0);
  assert.equal(press(0, "End"), true);
  assertActive(2);
  assert.equal(press(2, "Home"), true);
  assertActive(0);
  assert.equal(press(0, "ArrowDown"), false);
  assertActive(0);

  tabs[1].fire("click");
  assert.deepEqual(panels.map((panel) => panel.hidden), [true, false, true]);
});

test("the theme control follows the system until the visitor chooses a theme", () => {
  const { theme, systemTheme, root, state } = page();
  assert.equal(theme.hidden, false);
  assert.equal(theme.getAttribute("aria-pressed"), "false");

  systemTheme.matches = true;
  systemTheme.fire("change");
  assert.equal(theme.getAttribute("aria-pressed"), "true");

  theme.fire("click");
  assert.equal(root.dataset.theme, "light");
  assert.equal(theme.getAttribute("aria-pressed"), "false");
  assert.equal(state.get("gb-theme"), "light");

  systemTheme.fire("change");
  assert.equal(theme.getAttribute("aria-pressed"), "false");
});
