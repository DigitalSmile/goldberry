package dev.goldberry.assets.prepare;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

/// Prepares bundled fonts, icons and dictionaries for the modules that ship them.
///
/// ```
/// PrepareAssets <cache-dir> <resource-dir> [<licenses-dir>] [--only=a,b] [--root=a/b/c]
/// ```
///
/// Pass `--only=` to select assets by name. `--root=` sets the resource path
/// inside the output directory and defaults to `dev/goldberry/assets`. For a
/// licence update, pass `licenses-dir` to write the verbatim upstream texts.
///
/// Read more: [Building from source](https://goldberry.dev/docs/contributing/building.html).
public final class PrepareAssets {

    /// Where the fonts and the icon table land inside the jar.
    static final String RESOURCE_ROOT = "dev/goldberry/assets";

    private PrepareAssets() {
    }

    /// Downloads and verifies the selected assets before writing resources.
    ///
    /// @param args cache directory, resource directory, optional licence directory and flags
    /// @throws IOException if a download, checksum, extraction or write fails
    public static void main(String[] args) throws IOException {
        if (args.length < 2) {
            System.err.println("usage: PrepareAssets <cache-dir> <resource-dir> [<licenses-dir>]"
                    + " [--only=a,b] [--root=a/b/c]");
            System.exit(2);
            return;
        }
        var resources = Path.of(args[1]).resolve(root(args));
        var licences = args.length > 2 && !args[2].startsWith("--") ? Path.of(args[2]) : null;
        var wanted = selection(args);

        Files.createDirectories(resources);

        try (var cache = new AssetCache(Path.of(args[0]))) {
            for (var asset : Asset.all()) {
                if (!wanted.contains(asset.name())) {
                    continue;
                }
                var archive = cache.fetch(asset);
                extract(asset, archive, resources);
                if (licences != null) {
                    vendorLicence(cache, asset, archive, licences);
                }
            }

            if (wanted.contains(Asset.LUCIDE.name())) {
                compileIcons(cache.fetch(Asset.LUCIDE), resources);
            }
        }
    }

    /// Returns the `--root=` path or [#RESOURCE_ROOT]. Each named module puts
    /// its resources under a distinct package path for module-path launches.
    static String root(String[] args) {
        for (var argument : args) {
            if (argument.startsWith("--root=")) {
                return argument.substring("--root=".length());
            }
        }
        return RESOURCE_ROOT;
    }

    /// Returns the asset names in `--only=`, or all the pinned names when omitted.
    static Set<String> selection(String[] args) {
        for (var argument : args) {
            if (argument.startsWith("--only=")) {
                var names = Set.of(argument.substring("--only=".length()).split(","));
                var known = Asset.all().stream().map(Asset::name).collect(Collectors.toSet());
                for (var name : names) {
                    if (!known.contains(name)) {
                        throw new IllegalArgumentException(
                                "there is no asset called '" + name + "'; they are " + known);
                    }
                }
                return names;
            }
        }
        return Asset.all().stream().map(Asset::name).collect(Collectors.toSet());
    }

    /// Pulls the individual entries an asset contributes out of its archive —
    /// or, for a [Asset.Packaging#FILE] asset, puts the download itself where
    /// its one entry says.
    static void extract(Asset asset, Path archive, Path resources) throws IOException {
        if (asset.extract().isEmpty()) {
            return;
        }
        if (asset.packaging() == Asset.Packaging.FILE) {
            var destination = asset.extract().values().iterator().next();
            var target = resources.resolve(destination);
            Files.createDirectories(target.getParent());
            Files.copy(archive, target, StandardCopyOption.REPLACE_EXISTING);
            System.out.println("  " + asset.name() + " -> " + destination
                    + " (" + Files.size(target) / 1024 + " KiB)");
            return;
        }
        try (var zip = new ZipFile(archive.toFile())) {
            for (var wanted : asset.extract().entrySet()) {
                var entry = zip.getEntry(wanted.getKey());
                if (entry == null) {
                    throw new IOException(
                            asset.archiveName() + " has no entry '" + wanted.getKey()
                                    + "'. The upstream archive layout changed with the version"
                                    + " bump — the checksum passed, so this is a rename, not a"
                                    + " corrupted download.");
                }
                var target = resources.resolve(wanted.getValue());
                Files.createDirectories(target.getParent());
                try (var in = zip.getInputStream(entry)) {
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
                System.out.println("  " + asset.name() + " -> " + wanted.getValue()
                        + " (" + Files.size(target) / 1024 + " KiB)");
            }
        }
    }

    /// Compiles Lucide's SVGs and lookup aliases into the icon table.
    static void compileIcons(Path archive, Path resources) throws IOException {
        var table = new IconCompiler().compileAll(LucideArchive.read(archive, ".svg"));
        LucideArchive.addAliases(table, LucideArchive.read(archive, ".json"));
        var target = resources.resolve("icons/lucide.txt");
        Files.createDirectories(target.getParent());

        try (var writer = Files.newBufferedWriter(target, StandardCharsets.UTF_8)) {
            writer.write("# Lucide " + Asset.LUCIDE.version()
                    + ", compiled from SVG. ISC licence, MIT for the icons derived from Feather:"
                    + " licenses/lucide.txt\n");
            writer.write("# <name>\\t<path data>, in a 24x24 box,"
                    + " stroked at 2px with round caps and joins.\n");
            for (var icon : table.entrySet()) {
                writer.write(icon.getKey());
                writer.write('\t');
                writer.write(icon.getValue());
                writer.write('\n');
            }
        }
        System.out.println("  lucide -> icons/lucide.txt (" + table.size() + " lookup names, "
                + Files.size(target) / 1024 + " KiB)");
    }

    /// Writes the verbatim upstream licence text into `licenses/`.
    private static void vendorLicence(AssetCache cache, Asset asset, Path archive, Path licences) throws IOException {
        Files.createDirectories(licences);
        for (var wanted : asset.licence().entrySet()) {
            try (var zip = new ZipFile(archive.toFile())) {
                var entry = zip.getEntry(wanted.getKey());
                if (entry == null) {
                    throw new IOException(
                            asset.archiveName() + " has no licence entry '" + wanted.getKey() + "'");
                }
                try (var in = zip.getInputStream(entry)) {
                    Files.copy(in, licences.resolve(wanted.getValue()),
                            StandardCopyOption.REPLACE_EXISTING);
                }
            }
            System.out.println("  vendored licenses/" + wanted.getValue()
                    + " from " + asset.archiveName());
        }
        if (asset.licenceUrl() != null) {
            Files.writeString(
                    licences.resolve(asset.licenceAs()),
                    cache.fetchText(asset.licenceUrl()),
                    StandardCharsets.UTF_8);
            System.out.println("  vendored licenses/" + asset.licenceAs()
                    + " from " + asset.licenceUrl());
        }
    }
}
