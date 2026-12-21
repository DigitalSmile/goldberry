package sun.nio.fs;

import java.nio.file.FileSystem;

/// The builder uses the Mac implementation. The Linux image substitutes the factory
/// and initializes the provider at run time. Callers share the Unix return type.
public final class DefaultFileSystemProvider {
    private static final UnixFileSystemProvider INSTANCE = create();

    private static UnixFileSystemProvider create() {
        return new MacOSXFileSystemProvider();
    }

    public static UnixFileSystemProvider instance() {
        return INSTANCE;
    }

    public static FileSystem theFileSystem() {
        return INSTANCE.theFileSystem();
    }
}
