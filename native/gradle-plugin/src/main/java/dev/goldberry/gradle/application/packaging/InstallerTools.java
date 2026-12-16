package dev.goldberry.gradle.application.packaging;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;

import org.gradle.api.Action;
import org.gradle.api.BuildCancelledException;
import org.gradle.api.GradleException;
import org.gradle.process.ExecOperations;
import org.gradle.process.ExecSpec;

import dev.goldberry.gradle.application.progress.BuildProgress;
import dev.goldberry.gradle.application.progress.ToolCancellation;

/// Runs the tools of one installer step. Only the fixed executable name and exit code enter the report.
record InstallerTools(ExecOperations processes, BuildProgress progress) {
    @FunctionalInterface
    interface Operation {
        void run(InstallerTools tools) throws IOException;
    }

    /// Close after any cleanup commands so the last event covers the whole operation.
    static void report(ExecOperations processes, BuildProgress progress, Operation operation) throws IOException {
        try (progress) {
            try {
                operation.run(new InstallerTools(processes, progress));
            } catch (BuildCancelledException cancelled) {
                progress.cancelled();
                throw cancelled;
            }
        }
    }

    void step(BuildProgress.Step step, Operation operation) throws IOException {
        if (progress == null) {
            operation.run(this);
            return;
        }
        report(processes, progress.child(step), child -> {
            operation.run(child);
            child.progress.success();
        });
    }

    /// Completes the owning report with the final package after all checks and cleanup.
    void artifact(Path file) throws IOException {
        if (progress != null) {
            progress.artifact(file);
        }
    }

    void run(String executable, Object... arguments) throws IOException {
        run(Map.of(), executable, arguments);
    }

    void run(Map<String, String> environment, String executable, Object... arguments) throws IOException {
        int code = launch(executable, exec -> {
            exec.environment(environment);
            exec.args(arguments);
        });
        check(executable, code, null);
    }

    String capture(String executable, Object... arguments) throws IOException {
        return capture(executable, null, exec -> exec.args(arguments));
    }

    String capture(String executable, String failure, Action<ExecSpec> configure) throws IOException {
        var output = new ByteArrayOutputStream();
        int code = launch(executable, exec -> {
            configure.execute(exec);
            exec.setStandardOutput(output);
        });
        check(executable, code, failure);
        return output.toString(StandardCharsets.UTF_8);
    }

    /// Separate process execution from reporting when a successful command requires cleanup.
    int launch(String executable, Action<ExecSpec> configure) throws IOException {
        try {
            return processes.exec(exec -> {
                exec.executable(executable);
                exec.setStandardOutput(OutputStream.nullOutputStream());
                exec.setErrorOutput(OutputStream.nullOutputStream());
                exec.setIgnoreExitValue(true);
                configure.execute(exec);
            }).getExitValue();
        } catch (RuntimeException failure) {
            var tool = Path.of(executable).getFileName().toString();
            if (ToolCancellation.requested(failure)) {
                throw new BuildCancelledException(tool + " cancelled.");
            }
            if (!(failure instanceof GradleException)) {
                throw failure;
            }
            var message = "Cannot run " + tool + ". Check the host installer tools on PATH.";
            if (progress != null) {
                progress.checkpoint(message);
            }
            throw new IOException(message);
        }
    }

    void check(String executable, int code, String failure) throws IOException {
        var tool = Path.of(executable).getFileName().toString();
        if (progress != null) {
            progress.toolExit(tool, code);
        }
        if (ToolCancellation.requested(code)) {
            throw new BuildCancelledException(tool + " cancelled.");
        }
        if (code != 0) {
            throw new IOException(failure != null ? failure : tool + " failed with exit code " + code
                    + ". Check the host toolchain and goldberry.packaging settings.");
        }
    }
}
