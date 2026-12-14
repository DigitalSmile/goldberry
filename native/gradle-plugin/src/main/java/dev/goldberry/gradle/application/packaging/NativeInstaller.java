package dev.goldberry.gradle.application.packaging;

import java.io.IOException;
import java.nio.file.Path;

import org.gradle.process.ExecOperations;

import dev.goldberry.gradle.application.progress.BuildProgress;

/// Each host tool gets a fresh workspace for producing or inspecting one installer.
sealed interface NativeInstaller permits DebianPackage, WindowsInstaller, MacInstaller {
    default void build(Path distribution, Path output, Path work, ExecOperations processes) throws IOException {
        build(distribution, output, work, processes, null);
    }

    void build(Path distribution, Path output, Path work, ExecOperations processes, BuildProgress progress)
            throws IOException;

    void verify(Path distribution, Path output, Path work, ExecOperations processes) throws IOException;

    @FunctionalInterface
    interface Operation {
        void run() throws IOException;
    }

    static void step(BuildProgress parent, BuildProgress.Step step, Operation operation) throws IOException {
        if (parent == null) {
            operation.run();
            return;
        }
        try (var child = parent.child(step)) {
            operation.run();
            child.success();
        }
    }
}
