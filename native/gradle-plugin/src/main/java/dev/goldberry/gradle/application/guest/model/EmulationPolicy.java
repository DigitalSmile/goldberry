package dev.goldberry.gradle.application.guest.model;

/// Whether a guest build may use CPU emulation. The default is [#DENY].
public enum EmulationPolicy {
    DENY,
    ALLOW
}
