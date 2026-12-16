package dev.goldberry.gradle.application.progress;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.inject.Inject;

import groovy.json.JsonException;
import groovy.json.JsonSlurper;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.gradle.api.tasks.options.Option;

/// Replays an earlier native build's ordered events by target without invoking its tools.
@UntrackedTask(because = "Reads a requested log on demand")
public abstract class ReplayBuild extends DefaultTask {
    @Inject
    protected abstract ObjectFactory getObjects();

    @Internal
    @Option(option = "build-id", description = "Build ID printed by a previous Goldberry build.")
    public abstract Property<String> getBuildId();

    @Internal
    public abstract DirectoryProperty getLogsRoot();

    @TaskAction
    public void replay() throws IOException {
        replay(getLogsRoot().get().getAsFile().toPath(), getBuildId().getOrElse(""), getLogger()::lifecycle,
                () -> getObjects().newInstance(BuildConsole.class));
    }

    static void replay(Path root, String id, Consumer<String> output) throws IOException {
        replay(root, id, output, BuildConsole::plain);
    }

    static void replay(Path root, String id, Consumer<String> output, Supplier<BuildConsole> consoles) throws IOException {
        try {
            if (!UUID.fromString(id).toString().equals(id)) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException malformed) {
            throw new IOException("Supply --build-id=<UUID> from the Goldberry build log.");
        }
        var directory = root.resolve(id);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("No Goldberry build log for " + id + ".");
        }
        try (var targets = Files.list(directory)) {
            for (var target : targets.sorted().toList()) {
                var name = target.getFileName().toString();
                var file = target.resolve("events.jsonl");
                if (!name.matches("[a-z0-9]+-[a-z0-9]+") || !Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)
                        || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Expected a native target's events.jsonl in build " + id + ".");
                }
                var parser = new JsonSlurper();
                var console = consoles.get();
                long sequence = 0;
                try (var lines = Files.newBufferedReader(file)) {
                    for (var line = lines.readLine(); line != null; line = lines.readLine()) {
                        sequence++;
                        if (!(parser.parseText(line) instanceof Map<?, ?> event)
                                || !Integer.valueOf(1).equals(event.get("schemaVersion"))
                                || !id.equals(event.get("buildId")) || !name.equals(event.get("target"))
                                || !Long.toString(sequence).equals(String.valueOf(event.get("sequence")))
                                || !(event.get("message") instanceof String)) {
                            throw new IOException("Invalid event for " + name + " at line " + sequence + ".");
                        }
                        console.event(name, event, output);
                    }
                } catch (JsonException | IllegalArgumentException malformed) {
                    throw new IOException("Invalid JSON for " + name + " at line " + sequence + ".");
                }
                console.artifacts(name, output);
            }
        }
    }
}
