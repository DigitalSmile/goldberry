package dev.goldberry.gradle.application.progress;

import java.io.IOException;

import org.gradle.api.Task;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Internal;

/// A task that reports work to the current invocation's native build log.
public interface ReportingTask extends Task {
    @Internal
    Property<NativeBuildReport> getBuildReport();

    /// Starts a step for the selected target.
    default BuildProgress start(String target, BuildProgress.Step step) throws IOException {
        return getBuildReport().get().start(target, getPath(), getLogger(), step);
    }
}
