package dev.goldberry.gradle.application.guest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

/// Checks the project's Wrapper declaration without fetching the distribution or logging its URL.
final class GuestWrapper {
    private static final String PROPERTIES = "gradle/wrapper/gradle-wrapper.properties";
    private static final Pattern DISTRIBUTION = Pattern.compile(
            "(?:^|/)gradle-(([0-9]{1,4})\\.([0-9]{1,4})(?:\\.[0-9]+)?)-(?:all|bin)\\.zip$");

    private GuestWrapper() {}

    static List<String> inspect(Path root, String script) {
        var findings = new ArrayList<String>();
        for (var name : List.of(script, "gradle/wrapper/gradle-wrapper.jar", PROPERTIES)) {
            if (!Files.isRegularFile(root.resolve(name))) {
                findings.add("Missing Wrapper input: " + name);
            }
        }
        var file = root.resolve(PROPERTIES);
        if (!Files.isRegularFile(file)) {
            return findings;
        }
        var properties = new Properties();
        try (var input = Files.newInputStream(file)) {
            properties.load(input);
        } catch (IOException | IllegalArgumentException failure) {
            findings.add("Cannot read " + PROPERTIES);
            return findings;
        }
        var url = properties.getProperty("distributionUrl", "").split("[?#]", 2)[0];
        var match = DISTRIBUTION.matcher(url);
        if (!match.find()) {
            findings.add("Unknown Wrapper version. Check the distribution against the Gradle 9.1.0 guest baseline.");
        } else {
            var major = Integer.parseInt(match.group(2));
            var minor = Integer.parseInt(match.group(3));
            var status = major < 9 || major == 9 && minor < 1
                    ? " is below the Gradle 9.1.0 guest baseline for JDK 25." : " declared by the project.";
            findings.add("Gradle " + match.group(1) + status);
        }
        if (!properties.getProperty("distributionSha256Sum", "").matches("[a-fA-F0-9]{64}")) {
            findings.add("Missing or malformed Wrapper distributionSha256Sum.");
        }
        return findings;
    }
}
