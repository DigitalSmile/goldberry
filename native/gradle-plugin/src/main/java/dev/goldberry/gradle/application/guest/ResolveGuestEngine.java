package dev.goldberry.gradle.application.guest;

import java.io.IOException;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;

/// Installs the current host's private worker without launching a VM.
@UntrackedTask(because = "Reverify the shared Gradle user home installation even when task inputs are unchanged")
public abstract class ResolveGuestEngine extends DefaultTask {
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

    /// Reports the verified launcher only after all packaged files have been checked.
    @TaskAction
    public void resolve() {
        var archive = getArchive().isPresent() ? getArchive().get().getAsFile().toPath() : null;
        try {
            var engine = GuestEngine.select(getHostClassifier().get(), archive, getSha256().getOrNull());
            var launcher = engine.install(getCache().get().getAsFile().toPath(), archive, getOffline().get());
            getLogger().lifecycle("Verified Goldberry guest engine {} for {} at {}", engine.version(), engine.host(), launcher);
        } catch (IOException failure) {
            throw new GradleException("Cannot resolve the Goldberry guest engine. " + failure.getMessage(), failure);
        }
    }
}
