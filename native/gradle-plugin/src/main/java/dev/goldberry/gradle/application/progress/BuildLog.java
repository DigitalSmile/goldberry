package dev.goldberry.gradle.application.progress;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringJoiner;
import java.util.UUID;

import groovy.json.JsonOutput;

/// One ordered log for concurrent task and tool callbacks on a single target.
final class BuildLog {
    final String id;
    final String target;
    final Path file;
    final BuildConsole console;
    private final Path root;
    private final Map<String, Integer> counts = new LinkedHashMap<>();
    private long sequence;

    BuildLog(Path root, UUID build, String target) throws IOException {
        this(root, build, target, BuildConsole.plain());
    }

    BuildLog(Path root, UUID build, String target, BuildConsole console) throws IOException {
        if (!target.matches("[a-z0-9]+-[a-z0-9]+")) {
            throw new IllegalArgumentException("Expected a native target classifier.");
        }
        this.target = target;
        this.console = console;
        this.root = root;
        id = build.toString();
        file = Files.createDirectories(root.resolve(id).resolve(target)).resolve("build.log");
    }

    /// Identify outputs relative to the build directory without disclosing an absolute checkout path.
    String output(Path artifact) {
        var build = root.resolve("../..").normalize();
        var path = artifact.normalize();
        return root.endsWith("goldberry/logs") && path.startsWith(build)
                ? build.relativize(path).toString().replace('\\', '/') : path.getFileName().toString();
    }

    synchronized void event(Instant when, Map<String, Object> event) throws IOException {
        event.put("sequence", ++sequence);
        line(when, (String) event.get("message"));
        Files.writeString(file.resolveSibling("events.jsonl"), JsonOutput.toJson(event) + "\n",
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        var status = (String) event.get("status");
        if (event.get("parentId") == null && !status.equals("started") && !status.equals("progress")) {
            counts.merge(status, 1, Integer::sum);
        }
    }

    synchronized String summary() {
        var summary = new StringJoiner(", ");
        counts.forEach((status, count) -> summary.add(count + " " + status));
        return summary.toString();
    }

    synchronized void line(Instant when, String message) throws IOException {
        Files.writeString(file, when + " " + message + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
