package dev.goldberry.natives.packaging;

import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.SymbolLookup;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import dev.goldberry.natives.ClassifierJar;
import dev.goldberry.temporary.TemporaryFiles;

/// Loads a trusted fixture and its named export on the destination.
/// Run with a private temporary directory and inspect it after JVM exit.
public final class ExtractionProbe {

    private ExtractionProbe() {}

    @SuppressWarnings("restricted")
    public static void main(String[] args) throws Exception {
        var source = Path.of(args[0]);
        var name = source.getFileName().toString();
        var symbol = args[1];
        Path single;
        try (var in = Files.newInputStream(source)) {
            single = ClassifierJar.extract(in, "single-", name);
        }
        TemporaryFiles.keepUntilExit(single.getParent());
        for (int i = 0; i < 2; i++) {
            try (var arena = Arena.ofConfined()) {
                SymbolLookup.libraryLookup(single, arena).findOrThrow(symbol);
            }
        }
        Path bundle;
        try (var in = Files.newInputStream(source);
                var layout = InputStream.nullInputStream()) {
            bundle = NativeDirectory.extract("bundle-", Map.of(name, in, "layout.properties", layout));
        }
        var global = bundle.resolve(name);
        SymbolLookup.libraryLookup(global, Arena.global()).findOrThrow(symbol);
        if (Files.mismatch(source, single) != -1
                || Files.mismatch(source, global) != -1
                || !Files.isRegularFile(bundle.resolve("layout.properties"))) {
            throw new AssertionError("extracted inputs changed during loading");
        }
    }
}
