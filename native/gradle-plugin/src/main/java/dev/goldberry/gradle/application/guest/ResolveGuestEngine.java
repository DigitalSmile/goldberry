package dev.goldberry.gradle.application.guest;

import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;

/// Installs the current host's private worker without launching a VM.
@UntrackedTask(because = "Reverify the shared Gradle user home installation even when task inputs are unchanged")
public abstract class ResolveGuestEngine extends GuestEngineTask {
    /// Reports the verified launcher only after all packaged files have been checked.
    @TaskAction
    public void resolve() {
        getLogger().lifecycle("Verified Goldberry guest engine at {}", launcher());
    }
}
