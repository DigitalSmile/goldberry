package dev.goldberry.assets.prepare;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/// Writes the category tables [CatalogCompiler] builds into a directory of
/// resources — the showcase's, which is the one application that groups its
/// sheets.
///
/// ```
/// PrepareCatalogs <cache-dir> <output-dir>
/// ```
///
/// Its own `main` rather than a flag on [PrepareAssets], because the two answer
/// different questions about the same archives: [PrepareAssets] puts an asset in
/// a jar, and this reads *about* one. The Lucide archive is fetched by both and
/// cached once.
public final class PrepareCatalogs {

    /// The icon table's file name under the output directory.
    public static final String ICON_TABLE = "lucide-categories.txt";

    /// The emoji table's file name under the output directory.
    public static final String EMOJI_TABLE = "emoji-groups.txt";

    private PrepareCatalogs() {}

    /// Writes the Lucide categories and Unicode emoji groups as UTF-8 resources.
    ///
    /// @param args cache and output directories, in that order
    /// @throws IOException if verified inputs cannot be read or the tables cannot be written
    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            System.err.println("usage: PrepareCatalogs <cache-dir> <output-dir>");
            System.exit(2);
            return;
        }
        var output = Path.of(args[1]);
        Files.createDirectories(output);

        try (var cache = new AssetCache(Path.of(args[0]))) {
            write(output.resolve(ICON_TABLE), CatalogCompiler.iconTable(
                    CatalogCompiler.iconCategories(LucideArchive.read(cache.fetch(Asset.LUCIDE), ".json"))));
            write(output.resolve(EMOJI_TABLE), CatalogCompiler.emojiTable(CatalogCompiler.emojiGroups(
                    Files.readString(cache.fetch(Asset.UNICODE_EMOJI), StandardCharsets.UTF_8))));
        }
    }

    private static void write(Path target, String table) throws IOException {
        Files.writeString(target, table, StandardCharsets.UTF_8);
        System.out.println("  catalog -> " + target.getFileName() + " (" + table.lines().count() + " lines)");
    }
}
