package dev.goldberry.gradle.application.guest.library;

import java.io.IOException;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Checks slash-separated declarations independently of the host filesystem.
final class NativePaths {
    private NativePaths() {}

    static void relative(String field, String path) {
        for (var part : path.split("/", -1)) {
            segment(field, part);
        }
    }

    static void segment(String field, String part) {
        try {
            ArchiveFiles.checkSegment(part);
        } catch (IOException cause) {
            throw new IllegalArgumentException("Invalid native " + field + " component '" + part + "'.", cause);
        }
    }
}
