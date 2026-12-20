package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;

import dev.goldberry.gradle.application.HostTarget;

/// Publishes one candidate to GHCR. Only a successful public download can advance the nightly tag.
final class PublishCatalog {
    private static final byte[] EMPTY = "{}".getBytes(StandardCharsets.UTF_8);

    private PublishCatalog() {}

    public static void main(String[] args) throws IOException, InterruptedException {
        var platform = HostTarget.platform(System.getProperty("os.name"), System.getProperty("os.arch"));
        HostChecks.release(Path.of(System.getProperty("java.home")), platform);
        var actor = System.getenv("GITHUB_ACTOR");
        var token = System.getenv("GITHUB_TOKEN");
        if (actor == null || actor.isBlank() || token == null || token.isBlank()) {
            throw new IOException("Publishing requires GITHUB_ACTOR and GITHUB_TOKEN with packages:write.");
        }
        var registry = new Ghcr();
        try (var _ = registry.client()) {
            var credentials = (actor + ":" + token).getBytes(StandardCharsets.UTF_8);
            publish(registry, Path.of(args[0]), registry.token("Basic " + Base64.getEncoder().encodeToString(credentials)));
        }
    }

    static void publish(Ghcr registry, Path zip, String authorization) throws IOException, InterruptedException {
        if (Files.size(zip) > Catalog.LIMIT) {
            throw new IOException("Catalog exceeds the plugin's download limit.");
        }
        Catalog.read(zip);
        var bytes = Files.readAllBytes(zip);
        var pin = Catalog.digest(bytes);
        var tag = "sha256-" + pin;
        var manifest = """
                {
                  "schemaVersion": 2,
                  "mediaType": "%s",
                  "artifactType": "%s",
                  "config": {"mediaType":"application/vnd.oci.empty.v1+json","digest":"sha256:%s","size":2},
                  "layers": [{
                    "mediaType":"application/zip","digest":"sha256:%s","size":%d,
                    "annotations":{"org.opencontainers.image.title":"%s"}
                  }],
                  "annotations":{"org.opencontainers.image.source":"https://github.com/DigitalSmile/goldberry"}
                }
                """.formatted(Ghcr.MANIFEST, Ghcr.ARTIFACT, Catalog.digest(EMPTY), pin, bytes.length, Catalog.NAME)
                .getBytes(StandardCharsets.UTF_8);

        var current = registry.pin(tag, authorization);
        if (current == null) {
            upload(registry, authorization, EMPTY);
            upload(registry, authorization, bytes);
            put(registry, authorization, registry.endpoint("manifests/" + tag), Ghcr.MANIFEST, manifest);
        } else if (!pin.equals(current)) {
            throw new IOException("Refusing to overwrite conflicting GHCR tag " + tag);
        }

        var pending = Files.createTempFile("goldberry-check-", ".zip");
        try {
            registry.download(pin, pending);
            Catalog.read(pending);
        } catch (IOException failure) {
            throw new IOException("Anonymous pull failed. Ensure ghcr.io/" + Ghcr.REPOSITORY
                    + " is public in GitHub package settings, then rerun. The nightly tag was left unchanged.", failure);
        } finally {
            Files.deleteIfExists(pending);
        }
        if (!pin.equals(registry.pin("nightly", authorization))) {
            put(registry, authorization, registry.endpoint("manifests/nightly"), Ghcr.MANIFEST, manifest);
        }
        System.out.println("Verified ghcr.io/" + Ghcr.REPOSITORY + ":" + tag);
    }

    private static void upload(Ghcr registry, String authorization, byte[] bytes)
            throws IOException, InterruptedException {
        var start = registry.endpoint("blobs/uploads/");
        var request = HttpRequest.newBuilder(start).timeout(Duration.ofSeconds(30))
                .header("Authorization", authorization).POST(BodyPublishers.noBody()).build();
        var result = registry.client().send(request, BodyHandlers.discarding());
        requireStatus(result, 202);
        var location = result.headers().firstValue("Location")
                .orElseThrow(() -> new IOException("Missing GHCR upload location."));
        URI destination;
        try {
            var uri = start.resolve(location);
            if (!start.getScheme().equals(uri.getScheme()) || !start.getRawAuthority().equals(uri.getRawAuthority())
                    || !uri.getRawPath().startsWith(registry.endpoint("").getRawPath())
                    || uri.getPath().contains("/../") || uri.getRawFragment() != null) {
                throw new IOException("Refusing unexpected GHCR upload location.");
            }
            var separator = uri.getRawQuery() == null ? "?" : "&";
            destination = URI.create(uri + separator + "digest=sha256:" + Catalog.digest(bytes));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid GHCR upload location.");
        }
        put(registry, authorization, destination, "application/octet-stream", bytes);
    }

    private static void put(Ghcr registry, String authorization, URI uri, String type, byte[] bytes)
            throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(2)).header("Authorization", authorization)
                .header("Content-Type", type).PUT(BodyPublishers.ofByteArray(bytes)).build();
        requireStatus(registry.client().send(request, BodyHandlers.discarding()), 201);
    }

    private static void requireStatus(HttpResponse<?> response, int expected) throws IOException {
        if (response.statusCode() != expected) {
            throw new IOException("GHCR " + response.request().method() + " returned HTTP " + response.statusCode());
        }
    }
}
