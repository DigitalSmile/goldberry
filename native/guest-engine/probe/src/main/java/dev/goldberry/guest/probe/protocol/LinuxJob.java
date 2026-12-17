package dev.goldberry.guest.probe.protocol;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/// The fixed Wrapper entry points and the exact files each may return.
public enum LinuxJob {
    JVM(":app:guestCheck", "app.jar", "goldberry-core.jar"),
    NATIVE(":app:guestNativeCheck", "counter", "libcounter.so", "libsupport.so");

    private final String task;
    private final List<String> artifacts;

    LinuxJob(String task, String... artifacts) {
        this.task = task;
        this.artifacts = List.of(artifacts);
    }

    public String task() {
        return task;
    }

    public static LinuxJob forTask(String task) throws IOException {
        for (var job : values()) {
            if (job.task.equals(task)) {
                return job;
            }
        }
        throw new IOException("Unsupported guest task");
    }

    void verifyResult(Path directory) throws IOException {
        for (String name : artifacts) {
            var file = directory.resolve(name);
            if (!Files.isRegularFile(file) || Files.size(file) == 0) {
                throw new IOException("Missing or empty application artifact " + name);
            }
        }
        if (this == NATIVE && !Files.isExecutable(directory.resolve("counter"))) {
            throw new IOException("Native counter is not executable");
        }
        var report = directory.resolve("report.txt");
        var expected = "linux-probe linux-x64 " + task + " passed\n";
        try (var files = Files.list(directory)) {
            if (files.count() != artifacts.size() + 1L || !Files.isRegularFile(report)
                    || Files.size(report) != expected.length() || !Files.readString(report).equals(expected)) {
                throw new IOException("Unexpected Linux application contents or smoke report");
            }
        }
    }
}
