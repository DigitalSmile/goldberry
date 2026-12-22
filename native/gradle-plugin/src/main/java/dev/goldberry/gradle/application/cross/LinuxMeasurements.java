package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;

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
        CapMeasurements.verify(names, abi, queries, host, target, cache, LinuxMeasurements::linuxSource);
    }

    // A Windows driver emits CRLF and native paths. Preserve C escapes and every other include.
    static String linuxSource(String source) {
        var lines = source.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].startsWith("#include \"$JAVA_HOME/")) lines[i] = lines[i].replace('\\', '/');
        }
        return String.join("\n", lines);
    }
}
