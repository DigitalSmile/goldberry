(function () {
  "use strict";

  const site = window.SITE;
  const version = window.GOLDBERRY_VERSION;
  if (!document.body.hasAttribute("data-prerendered")) {
    const render = window.GoldberryRender;
    document.querySelectorAll("[data-slot]").forEach((node) => {
      const slot = render[node.dataset.slot];
      if (slot) node.innerHTML = slot(site, version);
    });
    document.querySelectorAll("[data-link]").forEach((link) => {
      const href = site.links[link.dataset.link];
      if (href) link.href = href;
    });
  }

  const root = document.documentElement;
  const theme = document.getElementById("theme");
  const systemTheme = matchMedia("(prefers-color-scheme: dark)");
  function darkTheme() {
    return root.dataset.theme ? root.dataset.theme === "dark" : systemTheme.matches;
  }
  function updateThemeButton() {
    theme.setAttribute("aria-pressed", String(darkTheme()));
  }
  theme.addEventListener("click", () => {
    root.dataset.theme = darkTheme() ? "light" : "dark";
    updateThemeButton();
    try { localStorage.setItem("gb-theme", root.dataset.theme); } catch (error) {}
  });
  systemTheme.addEventListener("change", updateThemeButton);
  updateThemeButton();
  theme.hidden = false;

  const syntax = {
    java: /(?<s>"(?:[^"\\]|\\.)*")|(?<k>\b(?:import|public|class|static|void|var)\b)|(?<t>\b[A-Z][A-Za-z0-9]+\b)/g,
    groovy: /(?<s>'(?:[^'\\]|\\.)*')|(?<k>\b(?:implementation|runtimeOnly|platform|repositories|dependencies|mavenCentral)\b)/g,
    xml: /(?<k><\/?[a-zA-Z][\w-]*>)/g,
    kdl: /(?<s>"(?:[^"\\]|\\.)*")|(?<k>\b(?:row|spacer|button)\b)|(?<p>[a-z-]+(?==))/g,
    css: /(?<s>var\([^)]*\))|(?<p>[a-z-]+)(?=:\s)|(?<k>^[^\s{]+)(?=\s*\{)/gm
  };
  const esc = (text) => text.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
  document.querySelectorAll("pre[data-lang] code").forEach((code) => {
    const pattern = syntax[code.parentElement.dataset.lang];
    if (!pattern) return;
    const source = code.textContent;
    let html = "";
    let end = 0;
    for (const token of source.matchAll(pattern)) {
      const kind = Object.keys(token.groups).find((name) => token.groups[name] !== undefined);
      html += esc(source.slice(end, token.index)) + '<span class="tk-' + kind + '">' + esc(token[0]) + "</span>";
      end = token.index + token[0].length;
    }
    code.innerHTML = html + esc(source.slice(end));
  });

  document.querySelectorAll('[role="tablist"]').forEach((list) => {
    const tabs = Array.from(list.querySelectorAll('[role="tab"]'));
    const panels = tabs.map((tab) => document.getElementById(tab.getAttribute("aria-controls")));
    function select(index) {
      tabs.forEach((tab, position) => {
        const active = index === position;
        tab.setAttribute("aria-selected", String(active));
        tab.tabIndex = active ? 0 : -1;
        panels[position].hidden = !active;
      });
    }

    tabs.forEach((tab, index) => {
      tab.addEventListener("click", () => select(index));
      tab.addEventListener("keydown", (event) => {
        let next;
        switch (event.key) {
          case "ArrowRight": next = (index + 1) % tabs.length; break;
          case "ArrowLeft": next = (index + tabs.length - 1) % tabs.length; break;
          case "Home": next = 0; break;
          case "End": next = tabs.length - 1; break;
          default: return;
        }
        event.preventDefault();
        select(next);
        tabs[next].focus();
      });
    });
  });

  const icons = window.GB_ICONS;
  const githubIcon = document.querySelector('[data-icon="github"]');
  if (githubIcon && !githubIcon.firstChild) githubIcon.innerHTML = icons.github;

  function showStars(count) {
    if (!count) return;
    const label = count >= 1000
      ? (count / 1000).toFixed(count >= 10000 ? 0 : 1).replace(/\.0$/, "") + "k"
      : String(count);
    document.querySelectorAll("[data-stars]").forEach((badge) => {
      badge.innerHTML = '<svg viewBox="0 0 24 24" width="13" height="13" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + icons.star + "</svg>" + label;
      badge.hidden = false;
    });
  }
  showStars(window.GOLDBERRY_STARS);
  try {
    const cached = JSON.parse(localStorage.getItem("gb-stars") || "null");
    if (cached && Date.now() - cached.at < 36e5) {
      showStars(cached.n);
    } else {
      const repo = site.links.github.replace(/^https:\/\/github\.com\//, "").replace(/\/$/, "");
      fetch("https://api.github.com/repos/" + repo, { headers: { Accept: "application/vnd.github+json" } })
        .then((response) => response.ok ? response.json() : null)
        .then((data) => {
          if (typeof data?.stargazers_count !== "number") return;
          showStars(data.stargazers_count);
          localStorage.setItem("gb-stars", JSON.stringify({ n: data.stargazers_count, at: Date.now() }));
        })
        .catch(() => {});
    }
  } catch (error) {}
})();
