package dev.goldberry.guest.probe.protocol;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/// One Wrapper task and the application outputs it may return.
public final class LinuxJob {
    public static final String X64 = "linux-x64";
    public static final String ARM64 = "linux-arm64";
    private static final String FIXTURE = "linux-probe";
    public static final LinuxJob JVM = new LinuxJob(":app:guestCheck", FIXTURE, X64, "app.jar", "goldberry-core.jar");
    public static final LinuxJob NATIVE = new LinuxJob(":app:guestNativeCheck", FIXTURE, X64,
            "counter", "libcounter.so", "libsupport.so", "goldberry-native-libraries.tsv");

    private final String task;
    private final String id;
    private final String target;
    private final List<String> artifacts;

    private LinuxJob(String task, String id, String target, String... artifacts) {
        this.task = task;
        this.id = id;
        this.target = target;
        this.artifacts = List.of(artifacts);
    }

    public static LinuxJob project(String task, String id) throws IOException {
        return project(task, id, X64);
    }

    public static LinuxJob project(String task, String id, String target) throws IOException {
        if (!X64.equals(target) && !ARM64.equals(target)) {
            throw new IOException("Expected linux-x64 or linux-arm64");
        }
        if (task.length() > 1024 || !task.matches("(?::[A-Za-z0-9_][A-Za-z0-9_.-]*+)++")) {
            throw new IOException("Expected an absolute Gradle task path");
        }
        try {
            if (UUID.fromString(id).toString().equals(id)) {
                return new LinuxJob(task, id, target);
            }
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid guest job UUID", invalid);
        }
        throw new IOException("Expected a canonical guest job UUID");
    }

    public boolean project() {
        return !id.equals(FIXTURE);
    }

    public String id() {
        return id;
    }

    public String task() {
        return task;
    }

    public String target() {
        return target;
    }

    public static LinuxJob forTask(String task) throws IOException {
        for (var job : List.of(JVM, NATIVE)) {
            if (job.task.equals(task)) {
                return job;
            }
        }
        throw new IOException("Unsupported guest task");
    }

    public String successReport() {
        return id + " " + target + " " + task + " passed\n";
    }

    void verifyResult(Path directory) throws IOException {
        var report = directory.resolve("report.txt");
        if (project()) {
            try (var files = Files.list(directory)) {
                if (files.count() != 3 || !matches(report, successReport())) {
                    throw new IOException("Unexpected guest build contents or smoke report");
                }
            }
            for (var name : List.of("distribution", "reports")) {
                var root = directory.resolve(name);
                try (var files = Files.find(root, 64, (_, attrs) -> attrs.isRegularFile() && attrs.size() > 0)) {
                    if (!Files.isDirectory(root) || files.findAny().isEmpty()) {
                        throw new IOException("Missing or empty guest " + name);
                    }
                }
            }
            return;
        }
        for (String name : artifacts) {
            var file = directory.resolve(name);
            if (!Files.isRegularFile(file) || Files.size(file) == 0) {
                throw new IOException("Missing or empty application artifact " + name);
            }
        }
        if (this == NATIVE) {
            if (!Files.isExecutable(directory.resolve("counter"))) {
                throw new IOException("Native counter is not executable");
            }
            var descriptor = "goldberry-native-libraries\t1\tlinux-x64\ncounter\tlibcounter.so\tlibsupport.so\n";
            if (!matches(directory.resolve("goldberry-native-libraries.tsv"), descriptor)) {
                throw new IOException("Unexpected Linux native library descriptor");
            }
        }
        try (var files = Files.list(directory)) {
            if (files.count() != artifacts.size() + 1L || !matches(report, successReport())) {
                throw new IOException("Unexpected Linux application contents or smoke report");
            }
        }
    }

    private static boolean matches(Path file, String expected) throws IOException {
        return Files.isRegularFile(file) && Files.size(file) == expected.length()
                && Files.readString(file).equals(expected);
    }
}
