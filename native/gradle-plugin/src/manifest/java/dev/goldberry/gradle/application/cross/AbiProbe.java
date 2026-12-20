package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Exports Native Image C annotation measurements on the target runner.
final class AbiProbe {
    private static final Pattern QUERY = Pattern.compile("printf\\(\"(NativeCodeInfo:[^\"=\\r\\n]+)=");
    private static final Pattern ROW = Pattern.compile("(NativeCodeInfo:[^=]+)=([0-9A-F]{1,16}|\\$(?:UN)?SIGNED\\$)");

    private AbiProbe() {}

    /// NewCAPCache clears its destination. Give each invocation a new, private directory.
    static void measure(Path home, String target, Path work, Path outputZip) throws IOException, InterruptedException {
        home = home.toAbsolutePath();
        var release = HostChecks.release(home, target);
        var dir = Files.createTempDirectory(Files.createDirectories(work), "cap-");
        try {
            Files.writeString(dir.resolve("Probe.java"), "class Probe { public static void main(String[] args) {} }");
            Files.createDirectory(dir.resolve("queries"));
            var windows = target.equals("windows-x64");
            run(home, dir, windows ? "javac.exe" : "javac", "Probe.java");
            var image = "native-image";
            if (windows) {
                image = Files.exists(home.resolve("bin/native-image.exe")) ? "native-image.exe" : "native-image.cmd";
            }
            var log = run(home, dir, image, "--shared", "-Ob", "-J-Xmx4g", "--parallelism=4",
                    "-H:+UnlockExperimentalVMOptions", "-H:+NewCAPCache", "-H:CAPCacheDir=cache",
                    "-H:QueryCodeDir=queries", "-H:+ExitAfterCAPCache", "-H:-UnlockExperimentalVMOptions",
                    "-cp", ".", "-o", "libprobe", "Probe");
            if (!log.contains("Exiting image generation because of -H:+ExitAfterCAPCache")) {
                throw new IOException("Native Image did not confirm CAP cache generation\n" + log);
            }
            export(home, target, release.getProperty("GRAALVM_VERSION"), dir, outputZip);
        } finally {
            ArchiveFiles.removeOutput(dir);
        }
    }

    private static String run(Path home, Path dir, String tool, String... args) throws IOException, InterruptedException {
        var log = dir.resolve("probe.log");
        var builder = new ProcessBuilder().directory(dir.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().put("JAVA_HOME", home.toString());
        builder.environment().put("GRAALVM_HOME", home.toString());
        if (tool.endsWith(".cmd")) {
            builder.command().addAll(List.of("cmd.exe", "/d", "/c"));
        }
        builder.command().add(home.resolve("bin").resolve(tool).toString());
        builder.command().addAll(List.of(args));
        var process = builder.start();
        try {
            if (!process.waitFor(Duration.ofMinutes(5))) {
                throw new IOException(tool + " timed out generating ABI measurements");
            }
            var output = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
            if (process.exitValue() != 0) {
                throw new IOException(tool + " exited with " + process.exitValue() + "\n" + output);
            }
            return output;
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        }
    }

    static void export(Path home, String target, String graal, Path dir, Path outputZip) throws IOException {
        var cache = dir.resolve("cache");
        var queries = dir.resolve("queries");
        var names = directives(cache, ".cap");
        var platforms = switch (target) {
            case "linux-x64", "linux-aarch64" -> List.of("PosixDirectives");
            case "macos-aarch64" -> switch (graal) {
                // These CE releases declare the Darwin measurements under PosixDirectives alone.
                case "25.0.0", "25.0.1", "25.0.2" -> List.of("PosixDirectives");
                default -> List.of("DarwinDirectives", "PosixDirectives");
            };
            case "windows-x64" -> List.of("WindowsDirectives");
            default -> throw new IOException("Unknown CAP target " + target);
        };
        var queryNames = directives(queries, ".c");
        if (!names.containsAll(platforms) || !names.containsAll(List.of("JNIHeaderDirectives", "BuiltinDirectives"))
                || !names.equals(queryNames)) {
            throw new IOException("Missing or mismatched CAP directives for " + target + " on CE " + graal
                    + ". Measurements " + names + ", queries " + queryNames);
        }
        if (target.equals("macos-aarch64")) {
            var posix = Files.readString(cache.resolve("PosixDirectives.cap"));
            if (!posix.contains(":ConstantInfo:MAP_JIT:PropertyInfo:value=")
                    || !posix.contains(":StructInfo:struct___darwin_mcontext64:")) {
                throw new IOException("Missing Darwin POSIX measurements");
            }
        }
        var sums = new StringBuilder();
        var fingerprints = new StringBuilder();
        var inputs = new StringBuilder();
        for (var path : targetFiles(target)) {
            // CE added symbol lists incrementally. The corresponding static libraries remain required.
            if (path.endsWith(".a.symbols") && Files.notExists(home.resolve(path))) {
                continue;
            }
            inputs.append(ArchiveFiles.sha256(home.resolve(path))).append("  ").append(path).append('\n');
        }
        var prefixes = List.of(home, home.toRealPath());
        var archive = dir.resolve("abi.zip");
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (var name : names) {
                var cap = cache.resolve(name + ".cap");
                var query = queries.resolve(name + ".c");
                var code = Files.readString(query);
                for (var prefix : prefixes) {
                    code = code.replace("#include \"" + prefix + "\\", "#include \"$JAVA_HOME/")
                            .replace("#include \"" + prefix.toString().replace('\\', '/') + "/", "#include \"$JAVA_HOME/");
                }
                validate(name, code, Files.readString(cap));
                sums.append(ArchiveFiles.checksum(cap));
                fingerprints.append(Catalog.digest(code.getBytes(StandardCharsets.UTF_8)))
                        .append("  ").append(name).append(".cap\n");
                add(zip, cap);
            }
            add(zip, Files.writeString(dir.resolve("SHA256SUMS"), sums));
            add(zip, Files.writeString(dir.resolve("QUERIES.sha256"), fingerprints));
            add(zip, Files.writeString(dir.resolve("TARGET.sha256"), inputs));
        }
        Files.createDirectories(outputZip.toAbsolutePath().getParent());
        Files.move(archive, outputZip, StandardCopyOption.REPLACE_EXISTING);
    }

    private static List<String> targetFiles(String target) throws IOException {
        if (!target.equals("macos-aarch64")) {
            return List.of("release", "jmods/java.base.jmod", "jmods/java.prefs.jmod", "jmods/jdk.net.jmod");
        }
        try (var files = AbiProbe.class.getResourceAsStream("/target-files.txt")) {
            if (files == null) {
                throw new IOException("Missing Darwin target-files.txt");
            }
            return new String(files.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }
    }

    private static List<String> directives(Path directory, String suffix) throws IOException {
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

    private static void validate(String name, String code, String data) throws IOException {
        var requested = new HashMap<String, Integer>();
        var query = QUERY.matcher(code);
        while (query.find()) {
            requested.merge(query.group(1), 1, Integer::sum);
        }
        var values = new HashMap<String, String>();
        for (var line : data.lines().toList()) {
            var row = ROW.matcher(line);
            if (!row.matches() || !line.startsWith("NativeCodeInfo:" + name + ":")
                    || !values.computeIfAbsent(row.group(1), _ -> row.group(2)).equals(row.group(2))) {
                throw new IOException("Invalid or conflicting CAP value in " + name + ": " + line);
            }
            requested.merge(row.group(1), -1, Integer::sum);
        }
        if (values.isEmpty() && !name.equals("DarwinDirectives") && !name.equals("ContainerLibraryDirectives")) {
            throw new IOException("Empty CAP measurements for " + name);
        }
        for (var entry : requested.entrySet()) {
            if (entry.getValue() != 0) {
                throw new IOException("CAP count mismatch for " + entry.getKey());
            }
        }
    }

    private static void add(ZipOutputStream zip, Path file) throws IOException {
        var entry = new ZipEntry(file.getFileName().toString());
        entry.setTimeLocal(LocalDateTime.of(2000, 1, 1, 0, 0));
        zip.putNextEntry(entry);
        Files.copy(file, zip);
        zip.closeEntry();
    }
}
