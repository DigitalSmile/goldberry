package dev.goldberry.gradle.application.hosted;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.gradle.api.GradleException;

import dev.goldberry.gradle.application.progress.BuildProgress;

final class RemoteBuild {
    private RemoteBuild() {}

    static List<String> collect(GithubActions github, List<String> targets, String sha, Path output,
            Path temporary, Duration timeout, Duration pollInterval, Consumer<String> progress,
            Map<String, HostedPackage> packages, CollectionLog logs)
            throws IOException, InterruptedException {
        github.verifyRevision(sha);
        var run = github.dispatch(sha, targets, !packages.isEmpty());
        progress.accept("Dispatched " + targets + " for " + sha + " at " + run.url());

        var failures = new ArrayList<String>();
        try {
            var conclusion = github.await(run, timeout, pollInterval,
                    status -> progress.accept("GitHub Actions run " + run.id() + " is " + status));
            if (!conclusion.equals("success")) {
                failures.add("GitHub Actions reported " + conclusion + ". " + run.url());
            }
        } catch (IOException e) {
            failures.add(e.getMessage());
        }

        List<GithubActions.Artifact> artifacts;
        try {
            artifacts = github.artifacts(run);
        } catch (IOException e) {
            failures.add("Could not list artifacts for " + targets + ". " + e.getMessage() + " " + run.url());
            return List.copyOf(failures);
        }
        Files.createDirectories(temporary);
        for (var target : targets) {
            try (var log = logs.start(target)) {
                var expected = HostedArtifacts.artifactName(target);
                var matches = artifacts.stream().filter(artifact -> artifact.name().equals(expected)).toList();
                if (matches.size() != 1 || matches.get(0).expired()) {
                    failures.add("No unique current artifact for " + target + ". " + run.url());
                    continue;
                }
                var zip = Files.createTempFile(temporary, target + "-", ".zip");
                try {
                    var requested = packages.get(target);
                    github.download(matches.get(0), zip, HostedArtifacts.downloadLimit(requested));
                    var artifact = HostedArtifacts.install(zip, target, sha, output.resolve(target), requested);
                    log.artifact(artifact);
                    progress.accept(target + " passed its hosted smoke test and was collected at " + artifact);
                } finally {
                    Files.deleteIfExists(zip);
                }
            } catch (IOException | IllegalArgumentException | GradleException e) {
                failures.add("Could not collect " + target + ". " + e.getMessage() + " " + run.url());
            }
        }
        return List.copyOf(failures);
    }

    @FunctionalInterface
    interface CollectionLog {
        BuildProgress start(String target) throws IOException;
    }
}
