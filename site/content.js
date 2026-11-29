// The Pages build uses the newest numbered release in CHANGELOG.md.
// Keep version in sync for local previews that run without the build.
window.SITE = {
  version: "2026.3",

  seo: {
    url: "https://goldberry.dev/",
    title: "Goldberry | Java desktop UI toolkit",
    description: "Goldberry is an open-source desktop UI toolkit for Java 25 and later. Build with Java or KDL, style with CSS, and run on Linux, macOS and Windows.",
    keywords: [
      "Java desktop UI", "Java GUI toolkit", "KDL", "CSS", "GraalVM native image", "FFM API"
    ],
    faq: [
      { q: "Do I need GraalVM?", a: "A JDK 25 or later can run a Goldberry app. Use GraalVM if you want to ship a native executable that runs without a JDK." },
      { q: "Which desktop systems can I target?", a: "The toolkit ships native libraries for Linux x64 and ARM64, macOS on Apple silicon, and Windows x64. On Linux it supports Wayland and X11." },
      { q: "Does Goldberry need a GPU?", a: "Goldberry can paint and present on the CPU. With goldberry-gpu, windows can present through the GPU and apps can draw into a canvas3d layer." },
      { q: "Can I test an app without opening a window?", a: "Yes. An Offscreen session in JUnit can find a widget by ID or by role and name, drive input, advance a virtual clock and compare the rendered image with a reference." },
      { q: "What accessibility support does it have?", a: "Widgets support keyboard navigation, focus indicators and a semantics tree. A bridge to platform screen readers is still on hold." }
    ]
  },

  links: {
    docs: "docs/",
    github: "https://github.com/DigitalSmile/goldberry",
    license: "https://github.com/DigitalSmile/goldberry/blob/master/LICENSE"
  },

  // The WebP files come from example/src/test/resources/golden.
  shots: [
    { file: "rich-input.webp", title: "Rich input", alt: "Rich input cards with styled text, links and mentions", text: "Formatted text, links and mentions in editable and read-only fields." },
    { file: "forms-light.webp", title: "Forms", alt: "Form controls in the light theme", text: "Validation, text fields and pickers in the light theme." },
    { file: "basic.webp", title: "Buttons", alt: "Button variants and sizes in the dark theme", text: "Button variants, sizes and states." },
    { file: "charts.webp", title: "Charts", alt: "A daily line and bar chart and a chart with two series", text: "Line and bar charts with crosshairs and legends." },
    { file: "collections.webp", title: "Collections", alt: "The collections screen with lists and trees", text: "Virtualized lists, sortable tables and trees." },
    { file: "markdown.webp", title: "Markdown", alt: "Markdown source next to the rendered document", text: "A Markdown editor with a live preview." },
    { file: "overlays.webp", title: "Overlays", alt: "Overlay examples in the Showcase window", text: "Tooltips, popovers, dialogs and other overlays." }
  ],

  features: [
    {
      icon: "file-code-2", title: "Live KDL and CSS",
      text: "Bind KDL screens to fields and actions on Java models. Edit markup and CSS while the window stays open. Use flexbox and container queries for layout.",
      links: [["Hot reload", "docs/guide/markup.html#hot-reload"], ["CSS", "docs/guide/styling.html"]]
    },
    {
      icon: "flask-conical", title: "UI tests without a display",
      text: "Use Offscreen in JUnit to click a control by role and name, step an animation with a virtual clock, and compare the rendered frame with a reference screenshot.",
      links: [["Testing guide", "docs/guide/testing.html"]]
    },
    {
      icon: "package", title: "JVM and native builds",
      text: "Run the app on Java 25 or ship it as a GraalVM executable for each target. The weaver binds the same Java models at build time for the native image.",
      links: [["Native image", "docs/native.html"], ["Model binding", "docs/ahead-of-time-binding.html"]]
    },
    {
      icon: "layers", title: "CPU painting and GPU layers",
      text: "Blend2D paints widgets on the CPU. Add a canvas3d layer to draw a scene on the GPU and place ordinary controls over it.",
      links: [["GPU canvas", "docs/components/gpu.html#canvas3d"]]
    },
    {
      icon: "type", title: "Editors and documents",
      text: "Render Markdown and HTML as Goldberry widgets. Add rich text fields with mentions and optional Hunspell spelling, and use SVG views that take their colour from CSS.",
      links: [["Rich input", "docs/components/forms.html#rich-input"], ["Documents", "docs/components/content.html"], ["SVG", "docs/components/drawing.html#svg-view"]]
    },
    {
      icon: "play", title: "Media playback and capture",
      text: "Play audio and video, preview a camera feed, and display a live waveform or spectrum. Use synthetic camera and microphone sources in tests.",
      links: [["Playback", "docs/components/media.html"], ["Camera", "docs/components/camera.html"], ["Microphone", "docs/components/microphone.html"]]
    }
  ],

  quickstart: {
    dependencies: [
      { label: "Gradle", lang: "groovy", code:
`repositories {
    mavenCentral()
}

dependencies {
    implementation platform('dev.goldberry:goldberry-bom:{{version}}')
    implementation 'dev.goldberry:goldberry'
    runtimeOnly 'dev.goldberry:goldberry-natives::linux-x64'
    runtimeOnly 'dev.goldberry:goldberry-natives::linux-aarch64'
    runtimeOnly 'dev.goldberry:goldberry-natives::macos-aarch64'
    runtimeOnly 'dev.goldberry:goldberry-natives::windows-x64'
}` },
      { label: "Maven", lang: "xml", code:
`<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>dev.goldberry</groupId>
      <artifactId>goldberry-bom</artifactId>
      <version>{{version}}</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
<dependencies>
  <dependency>
    <groupId>dev.goldberry</groupId>
    <artifactId>goldberry</artifactId>
  </dependency>
  <dependency>
    <groupId>dev.goldberry</groupId>
    <artifactId>goldberry-natives</artifactId>
    <classifier>linux-x64</classifier>
    <scope>runtime</scope>
  </dependency>
</dependencies>` }
    ],
    java: {
      lang: "java", code:
`import dev.goldberry.Goldberry;
import dev.goldberry.Window;

public class Hello {
    static void main() {
        var window = Window.open("Hello, Goldberry", 480, 320);
        window.onPaint(frame -> frame.fill(0xFF2E3440));
        Goldberry.run();
    }
}`
    }
  },

  cssSamples: [
    { label: "screen.kdl", lang: "kdl", code:
`row {
    spacer
    button press="dismiss" "Cancel"
    button class="danger" press="delete" "Delete"
}` },
    { label: "controls.css", lang: "css", code:
`row {
    gap: 8px;
}

button.danger {
    background: var(--gb-button-danger-bg);
    color: var(--gb-button-danger-text);
}

button:focus-visible {
    outline: 2px solid var(--gb-accent);
}` }
  ],

  swatches: [
    "#2E3440", "#3B4252", "#434C5E", "#4C566A", "#D8DEE9", "#E5E9F0", "#ECEFF4", "#8FBCBB",
    "#88C0D0", "#81A1C1", "#5E81AC", "#BF616A", "#D08770", "#EBCB8B", "#A3BE8C", "#B48EAD"
  ],

  compare: {
    columns: ["JVM", "GraalVM native image"],
    rows: [
      ["What you ship", "Application and dependency jars, including native classifier jars", "One executable per target platform"],
      ["What users need", "JDK 25 or later and the target platform’s system libraries", "The target platform’s system libraries"],
      ["Binding Java models", "At run time using annotations", "Ahead of time with the Goldberry weaver"],
      ["Build tools", "Gradle or Maven on a JDK 25 or later", "GraalVM for JDK 25 and a native toolchain"]
    ]
  },

  // Keep these figures scoped to the runs in the performance guide.
  perf: {
    start: [
      { value: "519", unit: "ms", label: "Native image", note: "Median across seven launches" },
      { value: "1,340", unit: "ms", label: "JVM with a JDK 25 AOT cache", note: "Median across five launches" },
      { value: "1,980", unit: "ms", label: "Cold JVM", note: "Median across five launches" }
    ],
    run: [
      { value: "3.13", unit: "ms", label: "Median frame time", note: "960 × 640 window with wrapped text" },
      { value: "2.3", unit: "ms", label: "Full 4K raster", note: "3840 × 2160 across four paint workers" },
      { value: "117", unit: "µs", label: "Repaint one change", note: "One small box updated at 960 × 640" }
    ]
  },

  // List only filenames attached to this published tag.
  downloads: {
    version: "2026.3",
    items: [
      { os: "Linux", arch: "x64", file: "goldberry-showcase-native-linux-x64.tar.gz" },
      { os: "macOS", arch: "Apple silicon", file: "goldberry-showcase-native-macos-aarch64.tar.gz" },
      { os: "Windows", arch: "x64", file: "goldberry-showcase-native-windows-x64.exe" }
    ]
  },

  footer: [
    { title: "Documentation", links: [
      ["Getting started", "docs/getting-started/requirements.html"],
      ["Components", "docs/components/index.html"],
      ["Native image", "docs/native.html"],
      ["Performance", "docs/performance/index.html"]
    ] },
    { title: "Project", links: [
      ["Source on GitHub", "https://github.com/DigitalSmile/goldberry"],
      ["Issues", "https://github.com/DigitalSmile/goldberry/issues"],
      ["Release notes", "#news"],
      ["Decision log", "https://github.com/DigitalSmile/goldberry/tree/master/book/src/adr"]
    ] },
    { title: "Site", links: [
      ["Privacy", "privacy.html"],
      ["Cookie settings", "privacy.html#cookies"],
      ["Plain-text overview", "llms.txt"]
    ] }
  ]
};
