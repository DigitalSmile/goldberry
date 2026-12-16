package dev.goldberry.gradle.application.guest.library;

import java.io.Serializable;
import java.util.Objects;

/// One source and its primary library path relative to the root after prefix removal.
/// Supporting files share that root.
public record NativeVariant(NativeSource source, String entryFile) implements Serializable {
    public NativeVariant {
        Objects.requireNonNull(source);
        NativePaths.relative("entryFile", entryFile);
    }
}
