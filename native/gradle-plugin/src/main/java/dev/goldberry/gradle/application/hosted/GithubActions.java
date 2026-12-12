package dev.goldberry.gradle.application.hosted;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpResponse.BodySubscriber;
import java.net.http.HttpResponse.BodySubscribers;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import groovy.json.JsonException;
import groovy.json.JsonOutput;
import groovy.json.JsonSlurper;

/// The GitHub endpoints used to build and retrieve executables for a single dispatch.
final class GithubActions {
    private static final URI GITHUB_API = URI.create("https://api.github.com");
    private static final Duration API_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofMinutes(5);
    private static final int PAGE_SIZE = 100;

    record Run(long id, URI url) {}

    record Artifact(long id, String name, boolean expired) {}

    private final HttpClient client;
    private final URI api;
    private final String repository;
    private final String workflow;
    private final String ref;
    private final String token;

    GithubActions(String repository, String workflow, String ref, String token) {
        this(GITHUB_API, repository, workflow, ref, token);
    }

    GithubActions(URI api, String repository, String workflow, String ref, String token) {
        if (!repository.matches("[a-zA-Z0-9][a-zA-Z0-9-]*/(?!\\.{1,2}$)[a-zA-Z0-9._-]+")) {
            throw new IllegalArgumentException("goldberry.githubRepository must be an owner/repository name.");
        }
        if (!workflow.matches("[^/\\\\\\p{Cntrl}]+\\.ya?ml")) {
            throw new IllegalArgumentException("goldberry.githubWorkflow must be a workflow YAML filename.");
        }
        if (token == null || !token.matches("[A-Za-z0-9._~+/-]+=*")) {
            throw new IllegalArgumentException("goldberry.githubToken must contain a valid GitHub bearer token.");
        }
        this.api = api;
        this.repository = repository;
        this.workflow = URLEncoder.encode(workflow, StandardCharsets.UTF_8).replace("+", "%20");
        this.ref = ref;
        this.token = token;
        client = HttpClient.newBuilder().connectTimeout(API_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    void verifyRevision(String sha) throws IOException, InterruptedException {
        requireSha(sha);
        var response = client.send(request("/commits/" + sha, API_TIMEOUT).GET().build(), BodyHandlers.ofString());
        if (response.statusCode() == 404 || response.statusCode() == 422) {
            throw new IOException("GitHub cannot find revision " + sha + " in " + repository
                    + ". Push it and check that the token can read repository contents.");
        }
        var commit = json(response);
        if (!sha.equals(commit.get("sha"))) {
            throw new IOException("GitHub did not resolve revision " + sha + " in " + repository + ".");
        }
    }

    Run dispatch(String sha, List<String> targets) throws IOException, InterruptedException {
        requireSha(sha);
        var inputs = Map.of("sha", sha, "targets", JsonOutput.toJson(targets));
        var payload = JsonOutput.toJson(Map.of("ref", ref, "inputs", inputs));
        var request = request("/actions/workflows/" + workflow + "/dispatches", API_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
        var run = json(client.send(request, BodyHandlers.ofString()));
        return new Run(id(run, "workflow_run_id"), uri(string(run, "html_url"), "workflow run URL"));
    }

    String await(Run run, Duration timeout, Duration pollInterval, Consumer<String> progress)
            throws IOException, InterruptedException {
        var deadline = System.nanoTime() + timeout.toNanos();
        var requestPath = "/actions/runs/" + run.id();
        var previous = "no response";
        long remaining;
        while ((remaining = deadline - System.nanoTime()) > 0) {
            var requestTimeout = Duration.ofNanos(Math.min(remaining, API_TIMEOUT.toNanos()));
            Map<?, ?> data;
            try {
                data = json(client.send(request(requestPath, requestTimeout).GET().build(), BodyHandlers.ofString()));
            } catch (HttpTimeoutException timedOut) {
                throw new IOException("Timed out reading GitHub workflow run " + run.id() + ". Last status: "
                        + previous + ". Check runner availability and the workflow log at " + run.url(), timedOut);
            }
            var status = string(data, "status");
            if (!status.equals(previous)) {
                previous = status;
                progress.accept(status);
            }
            if (status.equals("completed")) {
                return string(data, "conclusion");
            }
            TimeUnit.NANOSECONDS.sleep(Math.min(deadline - System.nanoTime(), pollInterval.toNanos()));
        }
        throw new IOException("Timed out waiting for GitHub workflow run " + run.id() + ". Last status: "
                + previous + ". Check runner availability and the workflow log at " + run.url());
    }

    List<Artifact> artifacts(Run run) throws IOException, InterruptedException {
        var artifacts = new ArrayList<Artifact>();
        for (var page = 1; ; page++) {
            var path = "/actions/runs/" + run.id() + "/artifacts?per_page=" + PAGE_SIZE + "&page=" + page;
            var response = json(client.send(request(path, API_TIMEOUT).GET().build(), BodyHandlers.ofString()));
            if (!(response.get("artifacts") instanceof List<?> entries)) {
                throw new IOException("GitHub did not return artifacts for workflow run " + run.id() + ".");
            }
            for (var entry : entries) {
                var artifact = object(entry);
                if (!(artifact.get("expired") instanceof Boolean expired)) {
                    throw new IOException("GitHub did not return the artifact expiration state.");
                }
                artifacts.add(new Artifact(id(artifact, "id"), string(artifact, "name"), expired));
            }
            if (entries.isEmpty() || artifacts.size() >= number(response, "total_count")) {
                return List.copyOf(artifacts);
            }
        }
    }

    void download(Artifact artifact, Path destination) throws IOException, InterruptedException {
        download(artifact, destination, HostedArtifacts.MAX_DOWNLOAD_BYTES);
    }

    void download(Artifact artifact, Path destination, long limit) throws IOException, InterruptedException {
        if (artifact.expired()) {
            throw new IOException("GitHub artifact " + artifact.name() + " has expired.");
        }
        var request = request("/actions/artifacts/" + artifact.id() + "/zip", API_TIMEOUT).GET().build();
        var response = client.send(request, BodyHandlers.discarding());
        requireStatus(response, 302);
        var location = response.headers().firstValue("Location")
                .orElseThrow(() -> new IOException("GitHub did not return an artifact download location."));
        var download = uri(location, "artifact download URL");
        if (download.getHost() == null || download.getUserInfo() != null
                || !api.getScheme().equalsIgnoreCase(download.getScheme())) {
            throw new IOException("GitHub returned an invalid artifact download location.");
        }
        // The signed download URL carries its own credentials.
        var fileRequest = HttpRequest.newBuilder(download).timeout(DOWNLOAD_TIMEOUT).GET().build();
        var pending = client.sendAsync(fileRequest, info -> {
            if (info.statusCode() != 200) {
                return BodySubscribers.replacing(null);
            }
            if (info.headers().firstValueAsLong("Content-Length").orElse(0) > limit) {
                throw new UncheckedIOException(new DownloadLimitExceeded());
            }
            return new LimitedDownload(destination, limit);
        });
        int status;
        try {
            status = pending.get(DOWNLOAD_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS).statusCode();
        } catch (TimeoutException timedOut) {
            pending.cancel(true);
            throw new IOException("Timed out downloading GitHub artifact " + artifact.name() + ".");
        } catch (InterruptedException interrupted) {
            pending.cancel(true);
            throw interrupted;
        } catch (ExecutionException failure) {
            throw downloadFailure(artifact, failure, limit);
        }
        if (status != 200) {
            throw new IOException("GitHub artifact " + artifact.name() + " download returned HTTP " + status + ".");
        }
    }

    private static IOException downloadFailure(Artifact artifact, ExecutionException failure, long limit) {
        for (var cause = failure.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof DownloadLimitExceeded) {
                return new IOException("GitHub artifact " + artifact.name()
                        + " exceeds the " + limit + " byte download limit.");
            }
            if (cause instanceof HttpTimeoutException) {
                return new IOException("Timed out downloading GitHub artifact " + artifact.name() + ".");
            }
        }
        return new IOException("Could not download GitHub artifact " + artifact.name() + ".");
    }

    private HttpRequest.Builder request(String path, Duration timeout) {
        return HttpRequest.newBuilder(api.resolve("/repos/" + repository + path)).timeout(timeout)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2026-03-10")
                .header("Authorization", "Bearer " + token);
    }

    private static void requireSha(String sha) {
        if (!sha.matches("[a-f0-9]{40}")) {
            throw new IllegalArgumentException("GitHub builds require a full commit SHA.");
        }
    }

    private static Map<?, ?> json(HttpResponse<String> response) throws IOException {
        requireStatus(response, 200);
        try {
            return object(new JsonSlurper().parseText(response.body()));
        } catch (JsonException | IllegalArgumentException malformed) {
            throw new IOException("GitHub returned an invalid JSON response for " + response.uri().getPath() + ".");
        }
    }

    private static void requireStatus(HttpResponse<?> response, int expected) throws IOException {
        if (response.statusCode() != expected) {
            throw new IOException("GitHub " + response.request().method() + " " + response.uri().getPath()
                    + " returned HTTP " + response.statusCode() + ". Check the repository, workflow and token permissions.");
        }
    }

    private static Map<?, ?> object(Object value) throws IOException {
        if (value instanceof Map<?, ?> object) {
            return object;
        }
        throw new IOException("GitHub returned an invalid JSON object.");
    }

    private static String string(Map<?, ?> data, String key) throws IOException {
        if (data.get(key) instanceof String value && !value.isBlank()) {
            return value;
        }
        throw new IOException("GitHub did not return a valid " + key + ".");
    }

    private static long id(Map<?, ?> data, String key) throws IOException {
        var value = number(data, key);
        if (value > 0) {
            return value;
        }
        throw new IOException("GitHub did not return a valid " + key + ".");
    }

    private static long number(Map<?, ?> data, String key) throws IOException {
        var value = data.get(key);
        if (value instanceof Integer || value instanceof Long) {
            return ((Number) value).longValue();
        }
        throw new IOException("GitHub did not return a valid " + key + ".");
    }

    private static URI uri(String value, String description) throws IOException {
        try {
            return URI.create(value);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("GitHub returned an invalid " + description + ".");
        }
    }

    private static final class DownloadLimitExceeded extends IOException {}

    private static final class LimitedDownload implements BodySubscriber<Path> {
        private final BodySubscriber<Path> file;
        private final long limit;
        private Flow.Subscription subscription;
        private long bytes;

        private LimitedDownload(Path destination, long limit) {
            this.limit = limit;
            file = BodySubscribers.ofFile(destination, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING);
        }

        @Override
        public CompletionStage<Path> getBody() {
            return file.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            file.onSubscribe(subscription);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            bytes += buffers.stream().mapToLong(ByteBuffer::remaining).sum();
            if (bytes > limit) {
                subscription.cancel();
                file.onError(new DownloadLimitExceeded());
                return;
            }
            file.onNext(buffers);
        }

        @Override
        public void onError(Throwable failure) {
            file.onError(failure);
        }

        @Override
        public void onComplete() {
            file.onComplete();
        }
    }
}
