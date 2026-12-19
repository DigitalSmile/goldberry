package dev.goldberry.gradle.application.guest;

import java.io.IOException;
import java.nio.file.Path;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.UntrackedTask;

/// Shared inputs for verifying the worker immediately before use.
@UntrackedTask(because = "The worker is verified on every invocation")
public abstract class GuestEngineTask extends DefaultTask {
    @Internal
    public abstract Property<String> getHostClassifier();

    @Internal
    public abstract DirectoryProperty getCache();

    @Internal
    public abstract Property<Boolean> getOffline();

    @Internal
    public abstract RegularFileProperty getArchive();

    @Internal
    public abstract Property<String> getSha256();

    final Path launcher() {
        var archive = getArchive().isPresent() ? getArchive().get().getAsFile().toPath() : null;
        try {
            var engine = GuestEngine.select(getHostClassifier().get(), archive, getSha256().getOrNull());
            return engine.install(getCache().get().getAsFile().toPath(), archive, getOffline().get());
        } catch (IOException failure) {
            throw new GradleException("Cannot resolve the Goldberry guest engine. " + failure.getMessage(), failure);
        }
    }
}
