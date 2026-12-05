package dev.goldberry.assets.prepare;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/// Lucide's SVGs and the metadata beside them in a pinned release archive.
final class LucideArchive {

    private static final String DIRECTORY = "icons/";
    private static final Pattern ALIASES = Pattern.compile("\"aliases\"\\s*:\\s*\\[([^\\]]*)]");
    private static final Pattern ALIAS_NAME = Pattern.compile("\"name\"\\s*:\\s*\"([a-z0-9-]+)\"");

    private LucideArchive() {}

    /// Reads the direct `icons/<name><suffix>` entries, by canonical name.
    static Map<String, byte[]> read(Path archive, String suffix) throws IOException {
        var files = new HashMap<String, byte[]>();
        try (var zip = new ZipFile(archive.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                var file = entry.getName();
                if (entry.isDirectory() || !file.startsWith(DIRECTORY) || !file.endsWith(suffix)
                        || file.lastIndexOf('/') != DIRECTORY.length() - 1) {
                    continue;
                }
                var name = file.substring(DIRECTORY.length(), file.length() - suffix.length());
                try (var in = zip.getInputStream(entry)) {
                    if (files.putIfAbsent(name, in.readAllBytes()) != null) {
                        throw new IOException("duplicate Lucide entry: " + file);
                    }
                }
            }
        }
        if (files.isEmpty()) {
            throw new IOException("the Lucide archive has no icon files ending in " + suffix);
        }
        return files;
    }

    /// Adds the declared lookup names to the path table. Canonical names own their SVGs.
    static void addAliases(Map<String, String> paths, Map<String, byte[]> metadata) throws IOException {
        if (!paths.keySet().equals(metadata.keySet())) {
            throw new IOException("the Lucide archive's SVGs and metadata name different icons");
        }
        for (var icon : metadata.entrySet()) {
            var array = ALIASES.matcher(new String(icon.getValue(), StandardCharsets.UTF_8));
            if (!array.find()) {
                continue;
            }
            var names = ALIAS_NAME.matcher(array.group(1));
            while (names.find()) {
                var alias = names.group(1);
                if (paths.putIfAbsent(alias, paths.get(icon.getKey())) != null) {
                    throw new IOException("Lucide alias " + alias + " for " + icon.getKey() + " is already in use");
                }
            }
        }
    }
}
