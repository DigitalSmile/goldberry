package dev.goldberry.gradle.application.guest.library;

import java.io.Serializable;
import java.util.List;

/// One runtime source. An empty include list selects the entire source and
/// an empty prefix keeps its layout. Selection precedes prefix removal.
public sealed interface NativeSource extends Serializable {
    /// A file or directory relative to the declaring project.
    record Local(String path) implements NativeSource {
        public Local {
            NativePaths.relative("local source", path);
        }
    }

    /// An explicit classifier artifact with paths relative to the archive root.
    record Module(String coordinate, List<String> includes, String stripPrefix) implements NativeSource {
        public Module {
            if (!coordinate.matches("(?:\\w[\\w.+-]*:){3}\\w[\\w.-]*(?:@\\w[\\w.-]*)?")) {
                throw new IllegalArgumentException("Expected native module group:name:version:classifier[@extension].");
            }
            includes = patterns(includes);
            stripPrefix = prefix(stripPrefix);
        }
    }

    /// An absolute Gradle task path. Only guest evaluation can resolve its declared output root.
    record GuestTask(String taskPath, List<String> includes, String stripPrefix) implements NativeSource {
        public GuestTask {
            if (!taskPath.startsWith(":")) {
                throw new IllegalArgumentException("Expected an absolute guest task path starting with ':'.");
            }
            for (var segment : taskPath.substring(1).split(":", -1)) {
                NativePaths.segment("guest task path", segment);
            }
            includes = patterns(includes);
            stripPrefix = prefix(stripPrefix);
        }
    }

    private static List<String> patterns(List<String> includes) {
        var copy = List.copyOf(includes);
        for (var pattern : copy) {
            NativePaths.relative("include", pattern.replace('*', '_').replace('?', '_'));
        }
        return copy;
    }

    private static String prefix(String value) {
        if (value.isEmpty()) {
            return value;
        }
        var path = value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
        NativePaths.relative("stripPrefix", path);
        return path;
    }
}
