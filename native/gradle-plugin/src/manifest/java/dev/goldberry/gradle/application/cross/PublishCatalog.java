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
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;
import java.util.Set;

import dev.goldberry.gradle.application.HostTarget;

/// Publishes measured candidates to nightly and separately promotes signed decisions to stable.
final class PublishCatalog {
    private static final byte[] EMPTY = "{}".getBytes(StandardCharsets.UTF_8);

    private PublishCatalog() {}

    public static void main(String[] args) throws IOException, InterruptedException {
        if (args.length != 1 && (args.length != 2 || !Set.of("stage", "verify", Ghcr.STABLE).contains(args[1]))) {
            throw new IOException("Expected a catalog ZIP and optional stage, verify or stable operation.");
        }
        PublicKey trusted = null;
        if (args.length == 2) {
            var key = System.getenv("GOLDBERRY_CATALOG_PUBLIC_KEY");
            if (key == null || key.isBlank()) throw new IOException("Set GOLDBERRY_CATALOG_PUBLIC_KEY for promotion.");
            trusted = SignedCatalog.publicKey(Path.of(key));
        }
        var platform = HostTarget.platform(System.getProperty("os.name"), System.getProperty("os.arch"));
        HostChecks.release(Path.of(System.getProperty("java.home")), platform);
        var zip = Path.of(args[0]);
        var registry = new Ghcr();
        try (var _ = registry.client()) {
            if (args.length == 2 && args[1].equals("verify")) {
                verify(registry, System.getenv("GOLDBERRY_CATALOG_SHA256"), zip, trusted, Clock.systemUTC());
                return;
            }
            var actor = System.getenv("GITHUB_ACTOR");
            var token = System.getenv("GITHUB_TOKEN");
            if (actor == null || actor.isBlank() || token == null || token.isBlank()) {
                throw new IOException("Publishing requires GITHUB_ACTOR and GITHUB_TOKEN with packages:write.");
            }
            var credentials = (actor + ":" + token).getBytes(StandardCharsets.UTF_8);
            var authorization = registry.token("Basic " + Base64.getEncoder().encodeToString(credentials));
            if (trusted == null) publish(registry, zip, authorization);
            else if (args[1].equals("stage")) stage(registry, zip, authorization, trusted, Clock.systemUTC());
            else promote(registry, zip, authorization, trusted, Clock.systemUTC());
        }
    }

    /// Rehearse the decision with anonymous pulls. Never replace an offline signer's previous output.
    static void verify(Ghcr registry, String pin, Path output, PublicKey trusted, Clock clock)
            throws IOException, InterruptedException {
        var pending = Files.createTempFile("goldberry-review-", ".zip");
        try {
            registry.download(Toolchain.pin(pin), pending);
            var previous = registry.pin(Ghcr.STABLE, registry.token(null));
            var next = review(registry, pending, pin, previous, trusted, clock);
            Files.createDirectories(output.toAbsolutePath().getParent());
            if (Files.notExists(output)) {
                Files.copy(pending, output);
            } else if (Files.mismatch(pending, output) != -1) {
                throw new IOException("Refusing to replace signed output. Verify in a fresh checkout.");
            }
            System.out.println("Verified signed ZIP " + pin + ", revision " + next.revision()
                    + ", expires " + next.expiresAt() + ", routes " + next.links().keySet()
                    + ", withdrawals " + next.withdrawals());
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    static void publish(Ghcr registry, Path zip, String authorization) throws IOException, InterruptedException {
        publish(registry, zip, authorization, null, Clock.systemUTC(), true);
    }

    /// Publish only the immutable digest. Stable promotion requires a separate decision.
    static void stage(Ghcr registry, Path zip, String authorization, PublicKey trusted, Clock clock)
            throws IOException, InterruptedException {
        publish(registry, zip, authorization, Objects.requireNonNull(trusted), clock, false);
    }

    static void promote(Ghcr registry, Path zip, String authorization, PublicKey trusted, Clock clock)
            throws IOException, InterruptedException {
        publish(registry, zip, authorization, Objects.requireNonNull(trusted), clock, true);
    }

    private static SignedCatalog review(Ghcr registry, Path zip, String pin, String previous, PublicKey trusted, Clock clock)
            throws IOException, InterruptedException {
        var next = SignedCatalog.read(zip, trusted, clock.instant());
        SignedCatalog prior = null;
        if (previous != null && !pin.equals(previous)) {
            var history = Files.createTempFile("goldberry-previous-", ".zip");
            try {
                registry.download(previous, history);
                prior = next.checkPrevious(history, trusted);
            } finally {
                Files.deleteIfExists(history);
            }
        }
        Qualification.require(next, prior);
        return next;
    }

    private static void publish(Ghcr registry, Path zip, String authorization, PublicKey trusted, Clock clock,
            boolean moveTag)
            throws IOException, InterruptedException {
        var destination = trusted == null ? "nightly" : Ghcr.STABLE;
        byte[] bytes;
        try (var input = Files.newInputStream(zip)) {
            bytes = input.readNBytes(Catalog.LIMIT + 1);
        }
        if (bytes.length > Catalog.LIMIT) throw new IOException("Catalog exceeds the plugin's download limit.");
        var pin = Catalog.digest(bytes);
        var pending = Files.createTempFile("goldberry-check-", ".zip");
        try {
            // Verify the exact upload even if the source ZIP is replaced while publishing.
            Files.write(pending, bytes);
            String previous = null;
            if (trusted == null) {
                Catalog.read(pending);
            } else {
                previous = registry.pin(destination, authorization);
                review(registry, pending, pin, previous, trusted, clock);
            }

            var manifest = uploadCatalog(registry, authorization, bytes, pin);
            try {
                registry.download(pin, pending);
            } catch (IOException failure) {
                throw new IOException("Anonymous pull failed. Ensure ghcr.io/" + Ghcr.REPOSITORY
                        + " is public in GitHub package settings, then rerun. The " + destination
                        + " tag was left unchanged.", failure);
            }
            var current = registry.pin(destination, authorization);
            if (trusted == null) {
                Catalog.read(pending);
            } else {
                SignedCatalog.read(pending, trusted, clock.instant());
                if (!Objects.equals(previous, current)) throw new IOException("Stable catalog changed during promotion");
            }
            if (moveTag && !pin.equals(current)) {
                put(registry, authorization, registry.endpoint("manifests/" + destination), Ghcr.MANIFEST, manifest);
            }
            System.out.println("Verified ghcr.io/" + Ghcr.REPOSITORY + ":sha256-" + pin);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static byte[] uploadCatalog(Ghcr registry, String authorization, byte[] bytes, String pin)
            throws IOException, InterruptedException {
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

        return manifest;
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
