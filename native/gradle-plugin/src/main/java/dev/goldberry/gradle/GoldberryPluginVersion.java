package dev.goldberry.gradle;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/// Identifies the Goldberry release of the loaded Gradle plugin jar.
public final class GoldberryPluginVersion {

    private GoldberryPluginVersion() {
    }

    /// Reads the packaged release used for the weaver and application dependencies.
    public static String current() {
        try (InputStream in = GoldberryPluginVersion.class.getResourceAsStream("version.txt")) {
            if (in == null) {
                throw new IllegalStateException("The Goldberry Gradle plugin jar has no version.txt");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
