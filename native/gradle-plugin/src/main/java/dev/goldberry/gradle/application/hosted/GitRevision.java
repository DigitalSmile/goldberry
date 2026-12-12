package dev.goldberry.gradle.application.hosted;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.gradle.api.GradleException;
import org.gradle.process.ExecOperations;

record GitRevision(String sha, boolean dirty) {

    static GitRevision inspect(ExecOperations processes, File directory) {
        var output = new ByteArrayOutputStream();
        int result;
        try {
            result = git(processes, directory, output, "rev-parse", "--verify", "HEAD^{commit}");
        } catch (GradleException e) {
            return new GitRevision(null, false);
        }
        if (result != 0) {
            return new GitRevision(null, false);
        }
        var sha = output.toString(StandardCharsets.UTF_8).strip();
        output.reset();
        if (git(processes, directory, output, "status", "--porcelain=v1", "--untracked-files=normal",
                "--ignore-submodules=none") != 0) {
            throw new GradleException("Could not check the Git working tree at " + directory);
        }
        return new GitRevision(sha, output.size() > 0);
    }

    private static int git(ExecOperations processes, File directory, OutputStream output, String... args) {
        return processes.exec(spec -> {
            spec.executable("git");
            spec.workingDir(directory);
            spec.args(List.of(args));
            spec.environment("GIT_OPTIONAL_LOCKS", "0");
            spec.setIgnoreExitValue(true);
            spec.setStandardOutput(output);
            spec.setErrorOutput(OutputStream.nullOutputStream());
        }).getExitValue();
    }

    static GitRevision read(Path file) throws IOException {
        var lines = Files.readAllLines(file);
        var sha = lines.get(0);
        return new GitRevision(sha.isEmpty() ? null : sha, Boolean.parseBoolean(lines.get(1)));
    }

    void write(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, (sha == null ? "" : sha) + "\n" + dirty + "\n");
    }
}
