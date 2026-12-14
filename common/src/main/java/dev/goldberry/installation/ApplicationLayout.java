package dev.goldberry.installation;

import java.nio.file.Path;

/// Paths relative to a running executable. A macOS bundle separates loadable code from data.
///
/// Read more: [Native image](https://goldberry.dev/docs/native.html).
public record ApplicationLayout(Path root, boolean bundle) {
    /// Locates the installation without searching the working directory or probing optional files.
    public static ApplicationLayout of(Path executable) {
        var parent = executable.getParent();
        if (!executable.isAbsolute() || parent == null) {
            throw new IllegalArgumentException("Expected an absolute executable path");
        }
        var contents = parent.getParent();
        if (contents != null
                && parent.getNameCount() >= 3
                && parent.endsWith("Contents/MacOS")
                && parent.getName(parent.getNameCount() - 3).toString().endsWith(".app")) {
            return new ApplicationLayout(contents, true);
        }
        return new ApplicationLayout(parent, false);
    }

    /// Base directory for external application assets.
    public Path resources() {
        return data().resolve("resources");
    }

    /// Directory of shared libraries for one Goldberry module.
    public Path libraries(String module) {
        return bundle ? root.resolve("Frameworks") : libraryData(module);
    }

    /// Directory of the selected archive's ABI layout metadata.
    public Path libraryData(String module) {
        return data().resolve("goldberry-libs").resolve(module);
    }

    private Path data() {
        return bundle ? root.resolve("Resources") : root;
    }
}
