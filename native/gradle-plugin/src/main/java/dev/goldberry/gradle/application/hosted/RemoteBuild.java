package dev.goldberry.gradle.application.hosted;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.gradle.api.GradleException;

import dev.goldberry.gradle.application.progress.BuildProgress;
import dev.goldberry.gradle.application.progress.BuildProgress.Step;

final class RemoteBuild {
    private RemoteBuild() {}

    static List<String> collect(GithubActions github, List<String> targets, String sha, Path output,
            Path temporary, Duration timeout, Duration pollInterval, Consumer<String> progress,
            Map<String, HostedPackage> packages, CollectionLog logs)
            throws IOException, InterruptedException {
        var attempts = new LinkedHashMap<String, BuildProgress>();
        var shared = new ArrayList<BuildProgress>();
        try {
            for (var target : targets) {
                var attempt = logs.start(target);
                attempts.put(target, attempt);
                shared.add(attempt.child(Step.DISPATCH));
            }
            github.verifyRevision(sha);
            var run = github.dispatch(sha, targets, !packages.isEmpty());
            for (var step : shared) {
                step.success();
            }
            shared.clear();
            progress.accept("Dispatched " + targets + " for " + sha + " at " + run.url());

            var failures = new ArrayList<String>();
            var cancelled = false;
            for (var attempt : attempts.values()) {
                shared.add(attempt.child(Step.QUEUE));
            }
            try {
                var conclusion = await(github, run, timeout, pollInterval, shared, progress);
                cancelled = conclusion.equals("cancelled");
                if (!conclusion.equals("success")) {
                    failures.add("GitHub Actions reported " + conclusion + ". " + run.url());
                }
            } catch (IOException e) {
                failures.add(e.getMessage());
                close(shared);
            }
            shared.clear();

            List<GithubActions.Artifact> artifacts;
            try {
                artifacts = github.artifacts(run);
            } catch (IOException e) {
                failures.add("Could not list artifacts for " + targets + ". " + e.getMessage() + " " + run.url());
                return List.copyOf(failures);
            }
            Files.createDirectories(temporary);
            for (var target : targets) {
                try (var log = attempts.get(target)) {
                    var expected = HostedArtifacts.artifactName(target);
                    var matches = artifacts.stream().filter(artifact -> artifact.name().equals(expected)).toList();
                    if (matches.size() != 1 || matches.get(0).expired()) {
                        if (cancelled) {
                            log.cancelled();
                        }
                        failures.add("No unique current artifact for " + target + ". " + run.url());
                        continue;
                    }
                    var zip = Files.createTempFile(temporary, target + "-", ".zip");
                    try {
                        var requested = packages.get(target);
                        transfer(github, matches.get(0), zip, requested, log);
                        var artifact = HostedArtifacts.install(zip, target, sha, output.resolve(target), requested, log);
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
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        } finally {
            shared.addAll(attempts.values());
            close(shared);
        }
    }

    private static String await(GithubActions github, GithubActions.Run run, Duration timeout, Duration pollInterval,
            List<BuildProgress> queues, Consumer<String> progress) throws IOException, InterruptedException {
        var conclusion = github.await(run, timeout, pollInterval, status -> {
            var message = switch (status) {
                case "queued", "waiting", "requested", "pending" -> "Waiting for a hosted runner.";
                case "in_progress" -> "Hosted workflow running.";
                case "completed" -> "Hosted workflow finished.";
                default -> "Waiting for a workflow update.";
            };
            for (var step : queues) {
                step.checkpoint(message);
            }
            progress.accept("GitHub Actions run " + run.id() + " is " + status);
        });
        for (var step : queues) {
            if (conclusion.equals("cancelled")) {
                step.cancelled();
            } else {
                step.success();
            }
        }
        return conclusion;
    }

    private static void transfer(GithubActions github, GithubActions.Artifact artifact, Path zip, HostedPackage requested,
            BuildProgress log) throws IOException, InterruptedException {
        try (var step = log.child(Step.TRANSFER)) {
            try {
                github.download(artifact, zip, HostedArtifacts.downloadLimit(requested), step::transfer);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw interrupted;
            }
            step.downloaded(Files.size(zip));
            step.success();
        }
    }

    private static void close(Collection<BuildProgress> steps) throws IOException {
        IOException failure = null;
        for (var step : steps) {
            try {
                step.close();
            } catch (IOException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    @FunctionalInterface
    interface CollectionLog {
        BuildProgress start(String target) throws IOException;
    }
}
