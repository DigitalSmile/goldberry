package dev.goldberry.gradle.application.packaging;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.gradle.api.GradleException;
import org.gradle.process.ExecOperations;

/// Runs installer tools without replaying signing settings or raw diagnostics into build logs.
final class InstallerTools {
    private InstallerTools() {}

    static void run(ExecOperations processes, Object... arguments) throws IOException {
        run(processes, Map.of(), arguments);
    }

    static void run(ExecOperations processes, Map<String, String> environment, Object... arguments) throws IOException {
        execute(processes, environment, OutputStream.nullOutputStream(), arguments);
    }

    static String capture(ExecOperations processes, Object... arguments) throws IOException {
        var output = new ByteArrayOutputStream();
        execute(processes, Map.of(), output, arguments);
        return output.toString(StandardCharsets.UTF_8);
    }

    private static void execute(ExecOperations processes, Map<String, String> environment, OutputStream output,
            Object[] arguments) throws IOException {
        try {
            var result = processes.exec(exec -> {
                exec.environment(environment);
                exec.commandLine(arguments);
                exec.setStandardOutput(output);
                exec.setErrorOutput(OutputStream.nullOutputStream());
                exec.setIgnoreExitValue(true);
            });
            if (result.getExitValue() != 0) {
                throw new IOException(arguments[0] + " failed with exit code " + result.getExitValue()
                        + ". Check the host toolchain and goldberry.packaging settings.");
            }
        } catch (GradleException failure) {
            throw new IOException("Cannot run " + arguments[0] + ". Check the host installer tools on PATH.");
        }
    }
}
