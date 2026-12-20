package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/// The public GHCR catalog and its single ZIP layer. Only CI supplies credentials.
record Ghcr(URI origin, HttpClient client) {
    static final String REPOSITORY = "digitalsmile/goldberry-toolchains";
    static final URI CATALOG = URI.create("oci://ghcr.io/" + REPOSITORY);
    static final String MANIFEST = "application/vnd.oci.image.manifest.v1+json";
    static final String ARTIFACT = "application/vnd.goldberry.toolchains.v1+zip";
    private static final int MAX_JSON = 64 * 1024;
    private static final Duration TIMEOUT = Duration.ofSeconds(45);

    Ghcr() {
        this(URI.create("https://ghcr.io"), HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
    }

    Ghcr {
        if (client.followRedirects() != HttpClient.Redirect.NEVER) {
            throw new IllegalArgumentException("Registry credentials must stay on the registry origin");
        }
    }

    URI endpoint(String path) {
        return origin.resolve("/v2/" + REPOSITORY + "/" + path);
    }

    String token(String authorization) throws IOException, InterruptedException {
        var scope = authorization == null ? "pull" : "pull,push";
        var uri = origin.resolve("/token?service=ghcr.io&scope=repository:" + REPOSITORY + ":" + scope);
        var response = get(uri, authorization, "application/json", MAX_JSON);
        var body = response.require("token");
        String token;
        try {
            token = Toolchain.field(Toolchain.json(body), "token");
        } catch (IOException invalid) {
            // Parser diagnostics can quote the token response.
            throw new IOException("Invalid GHCR token response");
        }
        if (!token.matches("[A-Za-z0-9._~+/=-]+")) {
            throw new IOException("Invalid GHCR bearer token");
        }
        return "Bearer " + token;
    }

    String pin(String tag, String authorization) throws IOException, InterruptedException {
        var layer = layer(tag, authorization);
        return layer == null ? null : layer.pin();
    }

    private record Layer(String pin, int size) {}

    private Layer layer(String tag, String authorization) throws IOException, InterruptedException {
        var response = get(endpoint("manifests/" + tag), authorization, MANIFEST, MAX_JSON);
        if (response.status() == 404) {
            return null;
        }
        var data = Toolchain.json(response.require("manifest"));
        if (!Integer.valueOf(2).equals(data.get("schemaVersion")) || !MANIFEST.equals(data.get("mediaType"))
                || !ARTIFACT.equals(data.get("artifactType"))
                || !(data.get("layers") instanceof List<?> layers) || layers.size() != 1
                || !(layers.get(0) instanceof Map<?, ?> layer) || !"application/zip".equals(layer.get("mediaType"))
                || !(layer.get("annotations") instanceof Map<?, ?> annotations)
                || !Catalog.NAME.equals(annotations.get("org.opencontainers.image.title"))
                || !(layer.get("size") instanceof Integer size) || size < 1 || size > Catalog.LIMIT
                || !(layer.get("digest") instanceof String digest) || !digest.startsWith("sha256:")) {
            throw new IOException("Expected one bounded " + Catalog.NAME + " layer in the GHCR manifest");
        }
        return new Layer(Toolchain.pin(digest.substring("sha256:".length())), size);
    }

    /// Pull by the trusted ZIP hash, even if the nightly tag has moved since the build was pinned.
    void download(String pin, Path pending) throws IOException, InterruptedException {
        var tag = "sha256-" + Toolchain.pin(pin);
        var bearer = token(null);
        var layer = layer(tag, bearer);
        if (layer == null || !pin.equals(layer.pin())) {
            throw new IOException("Missing or mismatched public GHCR catalog " + REPOSITORY + ":" + tag);
        }
        var uri = endpoint("blobs/sha256:" + pin);
        var response = get(uri, bearer, "application/octet-stream", layer.size());
        if (response.status() == 307 || response.status() == 302) {
            // A signed storage URL authenticates itself. Never forward the registry token.
            response = get(response.redirect(), null, "application/octet-stream", layer.size());
        }
        var bytes = response.require("blob");
        if (bytes.length != layer.size() || !pin.equals(Catalog.digest(bytes))) {
            throw new IOException("GHCR catalog size or SHA-256 mismatch");
        }
        Catalog.read(Files.write(pending, bytes));
    }

    private record Response(int status, String location, byte[] bytes) {
        URI redirect() throws IOException {
            try {
                var uri = URI.create(location);
                if ("https".equals(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null) {
                    return uri;
                }
            } catch (IllegalArgumentException invalid) {
                // Never include a signed storage URL in the error.
            }
            throw new IOException("Invalid GHCR blob redirect");
        }

        byte[] require(String operation) throws IOException {
            if (status != 200) {
                throw new IOException("GHCR " + operation + " returned HTTP " + status);
            }
            return bytes;
        }
    }

    private Response get(URI url, String authorization, String accept, int limit) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(url).timeout(TIMEOUT).header("Accept", accept);
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        try (var input = response.body()) {
            var bytes = response.statusCode() == 200 ? input.readNBytes(limit + 1) : null;
            if (bytes != null && bytes.length > limit) {
                throw new IOException("Oversized GHCR response");
            }
            return new Response(response.statusCode(), response.headers().firstValue("Location").orElse(""), bytes);
        }
    }
}
