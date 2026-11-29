// Shared by the Pages build and the browser-only preview.
(function (root) {
  "use strict";

  function esc(value) {
    return String(value ?? "").replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
  }

  function icon(name, size = 22) {
    const body = root.GB_ICONS?.[name];
    return body ? '<svg viewBox="0 0 24 24" width="' + size + '" height="' + size + '" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + body + "</svg>" : "";
  }

  function more(href, label) {
    return '<a class="more" href="' + esc(href) + '">' + esc(label) + ' <span aria-hidden="true">→</span></a>';
  }

  function releases() {
    return root.NEWS?.items ?? [];
  }

  function codeText(sample, version) {
    return esc(sample.code.replaceAll("{{version}}", version));
  }

  function tab(label, id, panel, selected) {
    return '<button type="button" role="tab" id="' + id + '" aria-controls="' + panel +
      '" aria-selected="' + selected + '" tabindex="' + (selected ? 0 : -1) + '">' + esc(label) + "</button>";
  }

  function codeBlock(samples, id, label, version) {
    const tabs = samples.map((sample, index) => tab(sample.label, id + "-tab-" + index, id + "-" + index, index === 0)).join("");
    const panels = samples.map((sample, index) =>
      '<pre role="tabpanel" id="' + id + "-" + index + '" aria-labelledby="' + id + "-tab-" + index +
      '" tabindex="0" data-lang="' + esc(sample.lang) + '"' + (index ? " hidden" : "") +
      "><code>" + codeText(sample, version) + "</code></pre>"
    ).join("");
    return '<div class="code"><div class="tabs" role="tablist" aria-label="' + esc(label) + '">' + tabs + "</div>" + panels + "</div>";
  }

  function measurements(items) {
    return items.map((item) =>
      '<li><strong>' + esc(item.value) + ' <small>' + esc(item.unit) + '</small></strong><div><b>' + esc(item.label) +
      '</b><p>' + esc(item.note) + "</p></div></li>"
    ).join("");
  }

  const releaseDate = new Intl.DateTimeFormat("en", { year: "numeric", month: "long", day: "numeric", timeZone: "UTC" });

  root.GoldberryRender = {
    announce() {
      const release = releases()[0];
      return release ? more(release.href || "#news", release.title) : "";
    },

    features(S) {
      return S.features.map((feature) => {
        const links = feature.links.map(([label, href]) => more(href, label)).join("");
        return '<article class="card"><div class="card-icon">' + icon(feature.icon) + "</div><h3>" + esc(feature.title) +
          "</h3><p>" + esc(feature.text) + '</p><div class="card-links">' + links + "</div></article>";
      }).join("");
    },

    shotTabs(S) {
      return S.shots.map((shot, index) => tab(shot.title, "shot-tab-" + index, "shot-" + index, index === 0)).join("");
    },

    shotStage(S) {
      return S.shots.map((shot, index) => {
        const src = "assets/shots/" + esc(shot.file);
        return '<div role="tabpanel" id="shot-' + index + '" aria-labelledby="shot-tab-' + index + '"' + (index ? " hidden" : "") +
          '><figure><img src="' + src + '" width="1200" height="900" loading="lazy" decoding="async" alt="' + esc(shot.alt) +
          '"><figcaption><span>' + esc(shot.text) + "</span>" + more(src, "Open full-size image") + "</figcaption></figure></div>";
      }).join("");
    },

    quickDeps(S, version) {
      return codeBlock(S.quickstart.dependencies, "deps", "Build files", version || S.version);
    },

    quickJvm(S, version) {
      const sample = S.quickstart.java;
      return '<div class="code"><p class="code-label" id="hello-file">Hello.java</p><pre aria-labelledby="hello-file" tabindex="0" data-lang="' +
        esc(sample.lang) + '"><code>' + codeText(sample, version || S.version) + "</code></pre></div>";
    },

    cssSamples(S, version) {
      return codeBlock(S.cssSamples, "css", "KDL and CSS examples", version || S.version);
    },

    designSystem(S) {
      return '<div class="swatches" aria-hidden="true">' +
        S.swatches.map((colour) => '<span style="background:' + esc(colour) + '" title="' + esc(colour) + '"></span>').join("") +
        "</div>";
    },

    compare(S) {
      const columns = S.compare.columns.map((column) => '<th scope="col">' + esc(column) + "</th>").join("");
      const rows = S.compare.rows.map(([label, ...cells]) =>
        '<tr><th scope="row">' + esc(label) + "</th>" + cells.map((cell) => "<td>" + esc(cell) + "</td>").join("") + "</tr>"
      ).join("");
      return '<table><thead><tr><th scope="col">Deployment</th>' + columns + "</tr></thead><tbody>" + rows + "</tbody></table>";
    },

    perfStart(S) {
      return measurements(S.perf.start);
    },

    perfRun(S) {
      return measurements(S.perf.run);
    },

    faq(S) {
      return S.seo.faq.map((item) =>
        "<details><summary>" + esc(item.q) + "</summary><p>" + esc(item.a) + "</p></details>"
      ).join("");
    },

    news() {
      return releases().map((release) => {
        const date = releaseDate.format(new Date(release.date));
        const upgrade = release.upgrade
          ? '<p class="upgrade">' + esc(release.upgradeText) + ' <a href="' + esc(release.upgrade) + '">Upgrade notes</a></p>'
          : "";
        return '<li><time datetime="' + esc(release.date) + '">' + date + '</time><div><h3><a href="' + esc(release.href) + '">' +
          esc(release.title) + "</a></h3><p>" + esc(release.text) + "</p>" + upgrade + "</div></li>";
      }).join("");
    },

    downloads(S, version) {
      const releaseVersion = version || S.version;
      const downloads = S.downloads;
      const releaseUrl = S.links.github + "/releases";
      if (!downloads?.items?.length || downloads.version !== releaseVersion) {
        return '<p>Find the platform builds on GitHub.</p>' + more(releaseUrl, "Browse releases");
      }

      const assetUrl = releaseUrl + "/download/v" + releaseVersion + "/";
      const buttons = downloads.items.map((item) =>
        '<a class="dl" href="' + esc(assetUrl + item.file) + '">' + icon("download", 20) +
        "<span><strong>" + esc(item.os) + "</strong><small>" + esc(item.arch) + "</small></span></a>"
      ).join("");
      return "<p>Version " + esc(releaseVersion) + " runs without a JDK. Extract the archive on Linux and macOS, or run the .exe on Windows.</p>" +
        '<div class="dl-row">' + buttons + "</div>";
    },

    footerColumns(S) {
      return S.footer.map((column) =>
        "<div><h2>" + esc(column.title) + "</h2><ul>" + column.links.map(([label, href]) =>
          '<li><a href="' + esc(href) + '">' + esc(label) + "</a></li>"
        ).join("") + "</ul></div>"
      ).join("");
    },

    jsonLd(S, version) {
      const seo = S.seo;
      return JSON.stringify({
        "@context": "https://schema.org",
        "@graph": [
          { "@type": "WebSite", "@id": seo.url + "#site", url: seo.url, name: "Goldberry", description: seo.description, inLanguage: "en" },
          {
            "@type": ["SoftwareApplication", "SoftwareSourceCode"], "@id": seo.url + "#software",
            name: "Goldberry", description: seo.description, url: seo.url,
            codeRepository: S.links.github, programmingLanguage: "Java",
            runtimePlatform: "Java 25+", softwareVersion: version || S.version, version: version || S.version,
            license: "https://www.apache.org/licenses/LICENSE-2.0", isAccessibleForFree: true,
            operatingSystem: "Linux, macOS, Windows", applicationCategory: "DeveloperApplication",
            offers: { "@type": "Offer", price: "0", priceCurrency: "USD" },
            keywords: seo.keywords.join(", "), image: seo.url + "assets/og-card.jpg",
            softwareHelp: { "@type": "CreativeWork", url: seo.url + S.links.docs }
          },
          {
            "@type": "FAQPage", "@id": seo.url + "#faq",
            mainEntity: seo.faq.map((item) => ({ "@type": "Question", name: item.q, acceptedAnswer: { "@type": "Answer", text: item.a } }))
          }
        ]
      });
    },

    llms(S, version) {
      const seo = S.seo;
      const releaseVersion = version || S.version;
      const lines = [
        "# Goldberry", "", "> " + seo.description, "",
        "- Current version: " + releaseVersion,
        "- Licence: Apache License 2.0",
        "- Source: " + S.links.github,
        "- Documentation: " + seo.url + S.links.docs,
        "- Installation: " + seo.url + "docs/getting-started/installing.html",
        "- Maven BOM: dev.goldberry:goldberry-bom:" + releaseVersion,
        "- Showcase downloads: " + seo.url + "#downloads",
        "- Limitations: " + seo.url + "docs/overview/limitations.html",
        "- Performance measurements: " + seo.url + "docs/performance/index.html",
        "", "## Components and tools", ""
      ];
      S.features.forEach((feature) => {
        const links = feature.links.map(([label, href]) => "[" + label + "](" + seo.url + href + ")").join(", ");
        lines.push("- " + feature.title + ". " + feature.text + " " + links);
      });
      lines.push("", "## FAQ", "");
      seo.faq.forEach((item) => lines.push("### " + item.q, "", item.a, ""));
      lines.push("## Releases", "");
      releases().forEach((release) => lines.push("- " + release.date + " | " + release.title + ". " + release.href));
      return lines.join("\n") + "\n";
    }
  };
})(typeof window !== "undefined" ? window : globalThis);
