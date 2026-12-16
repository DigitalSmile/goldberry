package dev.goldberry.gradle.application.guest.model;

import java.io.Serializable;
import java.util.Objects;

/// Requested guest toolchain, before image resolution and qualification.
/// A lock must still identify the exact platform archive and its checksum.
public record GuestProfile(GuestTarget target, String graalvmVersion) implements Serializable {
    /// First candidate for guest qualification with the application's Wrapper.
    public static final String DEFAULT_GRAALVM = "25.4.4.1.1";

    public GuestProfile {
        Objects.requireNonNull(target);
        if (!graalvmVersion.matches("25(?:\\.[0-9]+){2,}(?:\\+[0-9]+(?:\\.[0-9]+)*)?")) {
            throw new IllegalArgumentException("Select an exact GraalVM 25 release for " + target.id()
                    + " with goldberry.toolchain.graalvmVersion (for example " + DEFAULT_GRAALVM + ").");
        }
    }
}
