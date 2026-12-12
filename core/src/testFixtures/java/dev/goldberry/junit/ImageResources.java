package dev.goldberry.junit;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.HexFormat;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

/// A loader that serves its own colour under the same name, or a miss for -1.
public final class ImageResources extends ClassLoader {

    private final int red;

    public ImageResources(int red) {
        this.red = red;
    }

    /// A two-pixel GIF so both the whole sheet and a crop work without a renderer.
    public byte[] gif() {
        var bytes = HexFormat.of().parseHex("474946383961020001008000000000000000002c0000000002000100000202040a003b");
        bytes[13] = (byte) red;
        return bytes;
    }

    @Override
    public @Nullable InputStream getResourceAsStream(String name) {
        if (!name.equals("logo.gif")) {
            return super.getResourceAsStream(name);
        }
        return red < 0 ? null : new ByteArrayInputStream(gif());
    }

    public <T> T asContext(Supplier<T> operation) {
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(this);
            return operation.get();
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    // Caches need loader identity even when the loaders compare equal.
    @Override
    public boolean equals(Object other) {
        return other instanceof ImageResources;
    }

    @Override
    public int hashCode() {
        return 1;
    }
}
