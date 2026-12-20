package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.UnaryOperator;

/// Checks a pinned Linux export against the target JDK and this application's generated C.
final class LinuxMeasurements {
    private LinuxMeasurements() {}

    static void verify(LinuxTarget profile, Path abi, Path queries, Path host, Path target, Path cache) throws IOException {
        var names = CapMeasurements.directives(queries, ".c");
        if (!names.containsAll(List.of(profile.directive, "BuiltinDirectives", "JNIHeaderDirectives",
                "PosixDirectives")) || names.contains("DarwinDirectives") || names.contains("WindowsDirectives")) {
            throw new IOException("Expected " + profile.id + " CAP queries, got " + names);
        }
        CapMeasurements.verify(names, abi, queries, host, target, cache, UnaryOperator.identity());
    }
}
