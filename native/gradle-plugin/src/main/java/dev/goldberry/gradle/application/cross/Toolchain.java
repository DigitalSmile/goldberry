package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;

import groovy.json.JsonSlurper;

/// A measured CE distribution. The archive stays opaque until a compiler adapter is available.
record Toolchain(String target, String graal, String java, String source, URI archive,
                 String sha256, String abiSha256) {
    static final String DOWNLOAD = "https://github.com/graalvm/graalvm-ce-builds/releases/download/";

    String tag() {
        return archive.toString().substring(DOWNLOAD.length(), archive.toString().lastIndexOf('/'));
    }

    static Toolchain parse(String target, byte[] bytes) throws IOException {
        var data = json(bytes);
        var graal = field(data, "graal");
        var java = field(data, "java");
        var url = field(data, "url");
        var suffix = "_" + target + "_bin" + (target.startsWith("windows") ? ".zip" : ".tar.gz");
        // The first feature release reports Java 25 but its CE tag and archive use 25.0.0.
        var standard = (graal.equals(java) || graal.equals(java + ".0.0"))
                && url.equals(DOWNLOAD + "jdk-" + graal + "/graalvm-community-jdk-" + graal + suffix);
        var prefix = DOWNLOAD + "graal-" + graal + "/graalvm-community-jdk-";
        if (!target.equals(data.get("target")) || !"GraalVM Community".equals(data.get("distribution"))
                || !version(graal) || !version(java)
                || !(standard || url.matches(Pattern.quote(prefix) + "(?:[0-9]+i[0-9]+-)?" + Pattern.quote(java + suffix)))) {
            throw new IOException("Expected an upstream GraalVM CE 25+ archive for " + target);
        }
        return new Toolchain(target, graal, java, field(data, "source"), URI.create(url),
                pin(field(data, "sha256")), pin(field(data, "abiSha256")));
    }

    void match(Properties host) throws IOException {
        if (!graal.equals(host.getProperty("GRAALVM_VERSION")) || !java.equals(host.getProperty("JAVA_VERSION"))) {
            throw new IOException("Select GraalVM CE " + graal + " (Java " + java + ") with GRAALVM_HOME");
        }
        for (var component : List.of(".:git:", "compiler:", "substratevm:")) {
            if (!revision(source, component).equals(revision(host.getProperty("SOURCE"), component))) {
                throw new IOException("Host and target CE source revisions differ for " + component);
            }
        }
    }

    private static String revision(String source, String component) throws IOException {
        for (var part : source.split(" +")) {
            if (part.startsWith(component) && part.length() > component.length()) {
                return part;
            }
        }
        throw new IOException("Missing CE source revision for " + component);
    }

    static String pin(String value) throws IOException {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IOException("Expected a lowercase SHA-256 digest");
        }
        return value;
    }

    static boolean version(String value) {
        return value.matches("[0-9]{2,4}(?:\\.[0-9]+)*") && Integer.parseInt(value.split("\\.")[0]) >= 25;
    }

    static Map<?, ?> json(byte[] bytes) throws IOException {
        try {
            if (new JsonSlurper().parse(bytes) instanceof Map<?, ?> data) {
                return data;
            }
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid toolchain JSON", invalid);
        }
        throw new IOException("Expected a toolchain JSON object");
    }

    static String field(Map<?, ?> data, String name) throws IOException {
        if (data.get(name) instanceof String value && !value.isBlank()) {
            return value;
        }
        throw new IOException("Missing toolchain field " + name);
    }
}
