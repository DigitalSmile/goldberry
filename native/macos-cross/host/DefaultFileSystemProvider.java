package sun.nio.fs;

import java.nio.file.FileSystem;

/// The compiler uses the original Linux provider. The image substitutes the
/// factory, so initialization constructs just one provider for its own OS.
public final class DefaultFileSystemProvider {
    private static final UnixFileSystemProvider INSTANCE = create();

    private static UnixFileSystemProvider create() {
        return new LinuxFileSystemProvider();
    }

    public static UnixFileSystemProvider instance() {
        return INSTANCE;
    }

    public static FileSystem theFileSystem() {
        return INSTANCE.theFileSystem();
    }
}
