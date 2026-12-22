package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Common checks for Native Image C annotation queries and their measured values.
final class CapMeasurements {
    static final List<String> JDK_FILES = List.of("release", "jmods/java.base.jmod", "jmods/java.prefs.jmod", "jmods/jdk.net.jmod");
    private static final Pattern QUERY = Pattern.compile("printf\\(\"(NativeCodeInfo:[^\"=\\r\\n]+)=");
    private static final Pattern ROW = Pattern.compile("(NativeCodeInfo:[^=]+)=([0-9A-F]{1,16}|\\$(?:UN)?SIGNED\\$)");

    private CapMeasurements() {}

    static List<String> directives(Path directory, String suffix) throws IOException {
        try (var files = Files.newDirectoryStream(directory, "*" + suffix)) {
            var names = new ArrayList<String>();
            for (var file : files) {
                var name = file.getFileName().toString();
                var directive = name.substring(0, name.length() - suffix.length());
                if (!directive.matches("[A-Za-z0-9_]+Directives") || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Invalid CAP file " + name);
                }
                names.add(directive);
            }
            return names.stream().sorted().toList();
        }
    }

    /// Hash the generated C with installation paths normalized and check each row in emission order.
    static String fingerprint(Path home, Path queries, String name, String data) throws IOException {
        return fingerprint(home, queries, name, data, UnaryOperator.identity());
    }

    private static String fingerprint(Path home, Path queries, String name, String data,
            UnaryOperator<String> format) throws IOException {
        var code = Files.readString(queries.resolve(name + ".c"));
        for (var prefix : List.of(home.toAbsolutePath(), home.toRealPath())) {
            code = code.replace("#include \"" + prefix + "\\", "#include \"$JAVA_HOME/")
                    .replace("#include \"" + prefix.toString().replace('\\', '/') + "/", "#include \"$JAVA_HOME/");
        }
        var query = QUERY.matcher(code);
        var values = new HashMap<String, String>();
        for (var line : data.lines().toList()) {
            var row = ROW.matcher(line);
            if (!row.matches() || !line.startsWith("NativeCodeInfo:" + name + ":")
                    || !query.find() || !row.group(1).equals(query.group(1))) {
                throw new IOException("Unexpected CAP row in " + name + ": " + line);
            }
            var previous = values.put(row.group(1), row.group(2));
            if (previous != null && !previous.equals(row.group(2))) {
                throw new IOException("Conflicting CAP value in " + name + ": " + line);
            }
        }
        if (query.find()) throw new IOException("Missing CAP measurement for " + query.group(1));
        if (values.isEmpty() && !name.equals("DarwinDirectives") && !name.equals("ContainerLibraryDirectives")) {
            throw new IOException("Empty CAP measurements for " + name);
        }
        return Catalog.digest(format.apply(code).getBytes(StandardCharsets.UTF_8));
    }

    /// Stage a fresh cache only after the target JDK, measurements and generated queries all match.
    static void verify(List<String> names, Path abi, Path queries, Path host, Path target, Path cache,
            UnaryOperator<String> format) throws IOException {
        var files = Catalog.unpack(abi);
        var inputs = new StringBuilder();
        for (var path : JDK_FILES) {
            var input = target.resolve(path);
            if (!Files.isRegularFile(input, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Missing target JDK input " + input);
            }
            inputs.append(ArchiveFiles.sha256(input)).append("  ").append(path).append('\n');
        }
        check(files, "TARGET.sha256", inputs);
        var sums = new StringBuilder();
        var fingerprints = new StringBuilder();
        for (var name : names) {
            var cap = name + ".cap";
            var bytes = files.get(cap);
            if (bytes == null) throw new IOException("Missing CAP measurement " + cap);
            sums.append(Catalog.digest(bytes)).append("  ").append(cap).append('\n');
            var code = fingerprint(host, queries, name, new String(bytes, StandardCharsets.UTF_8), format);
            fingerprints.append(code).append("  ").append(cap).append('\n');
        }
        check(files, "SHA256SUMS", sums);
        check(files, "QUERIES.sha256", fingerprints);
        if (files.size() != names.size()) throw new IOException("Unexpected CAP measurements in " + abi);

        Files.createDirectory(cache);
        for (var name : names) {
            var cap = name + ".cap";
            Files.write(cache.resolve(cap), files.get(cap), StandardOpenOption.CREATE_NEW);
        }
    }

    private static void check(Map<String, byte[]> files, String name, StringBuilder expected) throws IOException {
        var actual = files.remove(name);
        var manifest = expected.toString();
        if (Arrays.equals(actual, manifest.getBytes(StandardCharsets.UTF_8))) return;
        var message = "CAP measurement mismatch in " + name;
        if (actual != null) {
            // The byte check remains authoritative. Report only the local name of the first mismatch.
            var rows = new String(actual, StandardCharsets.UTF_8).lines().iterator();
            for (var row : manifest.lines().toList()) {
                if (!rows.hasNext() || !row.equals(rows.next())) {
                    throw new IOException(message + " for " + row.substring(row.indexOf("  ") + 2));
                }
            }
        }
        throw new IOException(message);
    }
}
