package dev.goldberry.prototype;

import java.io.File;
import java.io.IOException;
import java.lang.foreign.Linker;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.security.SecureRandom;

/// Run on the patched Linux VM. Access both sets of classes without initializing the Windows providers.
final class WindowsBuilderTest {
    public static void main(String[] args) throws ReflectiveOperationException, IOException {
        for (var name : new String[]{"java.io.WinNTFileSystem", "sun.nio.fs.WindowsFileSystemProvider",
                "sun.nio.ch.WEPollSelectorProvider", "sun.nio.ch.WindowsAsynchronousChannelProvider",
                "java.util.prefs.WindowsPreferencesFactory", "jdk.net.WindowsSocketOptions"}) {
            Class.forName(name, false, ClassLoader.getPlatformClassLoader());
        }
        if (File.separatorChar != '/' || File.pathSeparatorChar != ':' || System.getenv("PATH") == null
                || !FileSystems.getDefault().provider().getClass().getSimpleName().equals("LinuxFileSystemProvider")
                || !Linker.nativeLinker().getClass().getSimpleName().equals("SysVx64Linker")) {
            throw new AssertionError("Wrong builder platform");
        }
        var path = Files.createTempFile("host file ", ".txt");
        try {
            var contents = Long.toString(new SecureRandom().nextLong());
            Files.writeString(path, contents);
            if (!Files.readString(path).equals(contents)) throw new AssertionError("Linux file I/O failed");
        } finally {
            Files.delete(path);
        }
    }
}
