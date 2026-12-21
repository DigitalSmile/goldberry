package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;

/// Verifies the host compiler's Windows x64 queries against a pinned Windows ABI export.
final class WindowsMeasurements {
    public static void main(String[] args) throws IOException {
        if (args.length != 5) {
            throw new IllegalArgumentException("Expected abi.zip queries host-jdk windows-jdk new-cache");
        }
        verify(Path.of(args[0]), Path.of(args[1]), Path.of(args[2]), Path.of(args[3]), Path.of(args[4]));
    }

    static void verify(Path abi, Path queries, Path host, Path target, Path cache) throws IOException {
        var names = CapMeasurements.directives(queries, ".c");
        var present = Set.copyOf(names);
        if (!present.containsAll(Set.of("AMD64LibCHelperDirectives", "BuiltinDirectives", "JNIHeaderDirectives",
                "WindowsDirectives")) || present.contains("PosixDirectives") || present.contains("DarwinDirectives")) {
            throw new IOException("Expected windows-x64 CAP queries, got " + names);
        }
        CapMeasurements.verify(names, abi, queries, host, target, cache, WindowsMeasurements::windowsSource);
    }

    // The Windows exporter preserves CRLF and backslashes below the normalized JDK prefix.
    static String windowsSource(String source) {
        var prefix = "#include \"$JAVA_HOME/";
        var lines = source.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].startsWith(prefix)) {
                lines[i] = prefix + lines[i].substring(prefix.length()).replace('/', '\\');
            }
        }
        return String.join("\r\n", lines);
    }
}
