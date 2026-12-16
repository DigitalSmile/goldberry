package dev.goldberry.gradle.application.progress;

import java.util.concurrent.CancellationException;

import org.gradle.api.BuildCancelledException;

/// Recognizes cancellation reported by Gradle or by the host process.
public final class ToolCancellation {
    private ToolCancellation() {}

    /// Gradle can return the process status after SIGINT, SIGTERM or Windows Ctrl+C.
    public static boolean requested(int exit) {
        return Thread.currentThread().isInterrupted() || exit == 130 || exit == 143 || exit == 0xc000013a;
    }

    /// A Gradle execution failure can wrap an interruption and clear the thread's interrupt flag.
    public static boolean requested(Throwable failure) {
        for (var cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof BuildCancelledException || cause instanceof CancellationException
                    || cause instanceof InterruptedException) {
                return true;
            }
        }
        return Thread.currentThread().isInterrupted();
    }
}
