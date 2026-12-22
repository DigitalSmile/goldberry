package dev.goldberry.gradle.application.cross;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import java.util.function.UnaryOperator;

/// Checks a pinned Linux export against the target JDK and this application's generated C.
final class LinuxMeasurements {
    private LinuxMeasurements() {}

    static void verify(LinuxTarget profile, Path abi, Path queries, Path host, Path target, Path cache) throws IOException {
        var names = CapMeasurements.directives(queries, ".c");
        var present = Set.copyOf(names);
        if (!present.containsAll(Set.of(profile.directive, "BuiltinDirectives", "JNIHeaderDirectives",
                "PosixDirectives")) || present.contains("DarwinDirectives") || present.contains("WindowsDirectives")) {
            throw new IOException("Expected " + profile.id + " CAP queries, got " + names);
        }
        CapMeasurements.verify(names, abi, queries, host, target, cache,
                File.separatorChar == '\\' ? LinuxMeasurements::linuxSource : UnaryOperator.identity());
    }

    // CE's CSourceCodeWriter uses Paths.get even for <sys/file.h>. Translate only
    // header separators and line endings, preserving C escapes and unrelated quoted paths.
    static String linuxSource(String source) {
        var lines = source.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            var line = lines[i];
            if ((line.startsWith("#include \"$JAVA_HOME/") && line.endsWith("\""))
                    || (line.startsWith("#include <") && line.endsWith(">"))) {
                lines[i] = line.replace('\\', '/');
            }
        }
        return String.join("\n", lines);
    }
}
