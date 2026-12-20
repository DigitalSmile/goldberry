package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import groovy.json.JsonSlurper;

import dev.goldberry.gradle.application.HostTarget;

/// One discovery pass supplies both the Actions matrix and the inputs expected at assembly.
final class CeReleases {
    private static final String API = "https://api.github.com/repos/graalvm/graalvm-ce-builds/releases";

    private CeReleases() {}

    static List<Map<String, Object>> discover() throws IOException, InterruptedException {
        try (var client = HttpClient.newHttpClient()) {
            return discover(page -> {
                var uri = URI.create(API + "?per_page=100&page=" + page);
                var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(45));
                if (System.getenv("GITHUB_TOKEN") != null) {
                    request.header("Authorization", "Bearer " + System.getenv("GITHUB_TOKEN"));
                }
                var response = client.send(request.build(), BodyHandlers.ofByteArray());
                if (response.statusCode() != 200) {
                    throw new IOException(uri + " returned HTTP " + response.statusCode());
                }
                return response.body();
            });
        }
    }

    @FunctionalInterface
    interface Pages {
        byte[] read(int page) throws IOException, InterruptedException;
    }

    static List<Map<String, Object>> discover(Pages pages) throws IOException, InterruptedException {
        var releases = new TreeMap<String, Map<String, Object>>();
        for (int page = 1; ; page++) {
            if (!(new JsonSlurper().parse(pages.read(page)) instanceof List<?> entries)) {
                throw new IOException("Expected a GitHub release list");
            }
            for (var entry : entries) {
                if (!(entry instanceof Map<?, ?> release) || !Boolean.FALSE.equals(release.get("draft"))
                        || !Boolean.FALSE.equals(release.get("prerelease"))) {
                    continue;
                }
                var tag = Toolchain.field(release, "tag_name");
                if (!tag.startsWith("graal-") && !tag.startsWith("jdk-")) continue;
                var version = tag.substring(tag.indexOf('-') + 1);
                if (!Toolchain.version(version)) continue;
                var assets = new TreeMap<String, Map<String, String>>();
                for (var platform : HostTarget.values()) {
                    var target = platform.classifier();
                    assets.put(target, archive(release, tag, target));
                }
                // setup-graalvm resolves jdk-* through java-version and graal-* through version.
                var standard = tag.startsWith("jdk-");
                var row = Map.<String, Object>of("tag", tag, "assets", assets,
                        "java", standard ? version : version.split("\\.")[0],
                        "version", standard ? "" : version);
                if (releases.put(tag, row) != null) throw new IOException("Duplicate CE release " + tag);
            }
            if (entries.size() < 100) break;
        }
        if (releases.isEmpty()) throw new IOException("No published GraalVM Community releases for 25+");
        return List.copyOf(releases.values());
    }

    private static Map<String, String> archive(Map<?, ?> release, String tag, String target) throws IOException {
        var suffix = "_" + target + "_bin" + (target.startsWith("windows") ? ".zip" : ".tar.gz");
        Map<String, String> selected = null;
        if (release.get("assets") instanceof List<?> assets) {
            for (var entry : assets) {
                if (!(entry instanceof Map<?, ?> asset)) continue;
                var name = Toolchain.field(asset, "name");
                if (!name.startsWith("graalvm-community-jdk-") || !name.endsWith(suffix)) continue;
                var url = Toolchain.field(asset, "browser_download_url");
                var digest = Toolchain.field(asset, "digest");
                if (selected != null || !url.equals(Toolchain.DOWNLOAD + tag + "/" + name)
                        || !digest.matches("sha256:[0-9a-f]{64}")) {
                    throw new IOException("Ambiguous or unverified CE archive for " + tag + " " + target);
                }
                selected = Map.of("url", url, "sha256", digest.substring("sha256:".length()));
            }
        }
        if (selected == null) throw new IOException("Missing CE archive for " + tag + " " + target);
        return selected;
    }
}
