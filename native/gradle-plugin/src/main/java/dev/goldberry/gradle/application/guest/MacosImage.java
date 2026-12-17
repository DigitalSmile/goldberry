package dev.goldberry.gradle.application.guest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;

/// Checks local VM file metadata without reading the disks or exposing their location in a guest plan.
final class MacosImage {
    static final String PROPERTY = "goldberry.macos.image";
    private static final List<String> FILES = List.of("disk.img", "aux.img.trimmed", "config.cpio",
            "machine-identifier.bin");

    private MacosImage() {}

    static List<String> missing(Path workspace, String directory) {
        if (directory.isBlank()) {
            return FILES;
        }
        try {
            var image = workspace.resolve(directory);
            return FILES.stream().filter(name -> !present(image.resolve(name))).toList();
        } catch (InvalidPathException invalid) {
            return FILES;
        }
    }

    private static boolean present(Path file) {
        try {
            var attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return attributes.isRegularFile() && attributes.size() > 0;
        } catch (IOException unavailable) {
            return false;
        }
    }
}
