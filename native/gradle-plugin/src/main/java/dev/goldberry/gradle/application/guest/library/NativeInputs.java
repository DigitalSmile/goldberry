package dev.goldberry.gradle.application.guest.library;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.ZipFile;

import org.apache.tools.ant.types.selectors.SelectorUtils;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Normalizes one platform's sources to portable paths before publishing the runtime directory.
record NativeInputs(Path project, Path output, Path workspace, Path temporary) {
    private static final long MAX_ARCHIVE_BYTES = 512L << 20;

    Map<String, Path> collect(NativeSource source, Path resolved) throws IOException {
        if (source instanceof NativeSource.Local local) {
            return files(project.resolve(local.path()), project);
        }
        if (resolved == null) {
            throw new IOException("Unresolved native source: " + source);
        }
        if (source instanceof NativeSource.GuestTask guest) {
            return select(files(resolved, workspace), guest.includes(), guest.stripPrefix());
        }
        var module = (NativeSource.Module) source;
        var name = resolved.getFileName().toString();
        NativePaths.segment("module artifact", name);
        var contents = name.endsWith(".zip") || name.endsWith(".jar")
                ? unpack(resolved) : Map.of(name, resolved);
        return select(contents, module.includes(), module.stripPrefix());
    }

    private static Map<String, Path> select(Map<String, Path> contents, List<String> includes, String prefix)
            throws IOException {
        if (includes.isEmpty() && prefix.isEmpty()) {
            return contents;
        }
        var selected = new TreeMap<String, Path>();
        for (var file : contents.entrySet()) {
            var name = file.getKey();
            var path = name.replace('/', File.separatorChar);
            if (!includes.isEmpty() && includes.stream().noneMatch(pattern -> SelectorUtils.matchPath(
                    pattern.replace('/', File.separatorChar), path))) {
                continue;
            }
            if (!prefix.isEmpty()) {
                if (!name.startsWith(prefix + "/")) {
                    throw new IOException("Cannot strip prefix '" + prefix + "' from native input: " + name);
                }
                name = name.substring(prefix.length() + 1);
            }
            selected.put(name, file.getValue());
        }
        return selected;
    }

    private Map<String, Path> files(Path source, Path boundary) throws IOException {
        var root = source.toRealPath();
        if (!root.startsWith(boundary.toRealPath()) || root.startsWith(output) || output.startsWith(root)) {
            throw new IOException("Native source outside its root or overlapping the staging directory: " + source);
        }
        if (Files.isRegularFile(root)) {
            var name = source.getFileName().toString();
            NativePaths.segment("runtime path", name);
            return Map.of(name, root);
        }
        var files = new TreeMap<String, Path>();
        try (var walk = Files.walk(root)) {
            for (var file : walk.filter(path -> !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)).toList()) {
                var relative = root.relativize(file).toString().replace(File.separatorChar, '/');
                NativePaths.relative("runtime path", relative);
                var resolved = file.toRealPath();
                if (!resolved.startsWith(root) || !Files.isRegularFile(resolved)
                        || (Files.isSymbolicLink(file) && Files.readSymbolicLink(file).isAbsolute())) {
                    throw new IOException("Unsafe native library file: " + file);
                }
                // Materialize local aliases by name so the output never links back to the source tree.
                files.put(relative, resolved);
            }
        }
        return files;
    }

    private Map<String, Path> unpack(Path archive) throws IOException {
        if (Files.size(archive) > MAX_ARCHIVE_BYTES) {
            throw new IOException("Native library archive exceeds the size limit.");
        }
        var files = new TreeMap<String, Path>();
        var names = new HashSet<String>();
        var directory = Files.createTempDirectory(temporary, "artifact-");
        long remaining = MAX_ARCHIVE_BYTES;
        try (var zip = new ZipFile(archive.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                var name = entry.getName();
                if (name.length() > 4096 || names.size() >= 16384) {
                    throw new IOException("Invalid or oversized native archive.");
                }
                if (entry.isDirectory()) {
                    name = name.substring(0, name.length() - 1);
                }
                NativePaths.relative("archive path", name);
                if (!names.add(name)) {
                    throw new IOException("Duplicate native archive entry: " + name);
                }
                if (entry.isDirectory()) {
                    continue;
                }
                long size = entry.getSize();
                if (size < 0 || size > remaining) {
                    throw new IOException("Invalid or oversized native archive entry: " + name);
                }
                // Write only bytes to a fresh regular file. Never install links or permissions from an archive.
                var file = directory.resolve(Integer.toString(files.size()));
                try (var in = new CheckedInputStream(zip.getInputStream(entry), new CRC32())) {
                    if (ArchiveFiles.copyAtMost(in, file, size) != size || in.read() != -1
                            || in.getChecksum().getValue() != entry.getCrc()) {
                        throw new IOException("Damaged native archive entry: " + name);
                    }
                }
                remaining -= size;
                files.put(name, file);
            }
        }
        return files;
    }
}
