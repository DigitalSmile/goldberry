package dev.goldberry.gradle.application.guest;

import java.util.LinkedHashSet;
import java.util.List;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.options.Option;
import org.gradle.work.DisableCachingByDefault;

import dev.goldberry.gradle.application.guest.model.GuestTarget;

/// Selects target dependencies while Gradle constructs the task graph.
@DisableCachingByDefault(because = "Lifecycle task with no outputs")
public abstract class GuestMatrix extends DefaultTask {
    @Internal
    public abstract ListProperty<GuestTarget> getEnabledTargets();

    @Internal
    public abstract Property<String> getTargetFilter();

    /// Restricts the aggregate task to a subset of the application's guest matrix.
    @Option(option = "targets", description = "Comma-separated guest target IDs, e.g. linux-x64,windows-x64.")
    public void selectTargets(String targets) {
        getTargetFilter().set(targets);
    }

    static List<GuestTarget> select(List<GuestTarget> enabled, String filter) {
        var selected = new LinkedHashSet<GuestTarget>();
        for (var id : filter.split(",", -1)) {
            var target = GuestTarget.parse(id.strip());
            if (!enabled.contains(target)) {
                throw new GradleException("Guest target " + target.id() + " is not enabled. "
                        + "Register it in goldberry { targets { ... } }.");
            }
            selected.add(target);
        }
        return List.copyOf(selected);
    }
}
