package dev.goldberry.prototype;

import java.io.File;
import java.io.IOException;
import java.lang.foreign.Linker;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.Security;

/// Check Windows metadata and Linux host operations without loading a Windows DLL.
final class WindowsBuilderTest {
    public static void main(String[] args) throws ReflectiveOperationException, IOException, NoSuchAlgorithmException {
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
        var provider = Security.getProvider("SunMSCAPI");
        if (provider == null || provider.getService("SecureRandom", "Windows-PRNG") == null
                || !"jdk.crypto.mscapi".equals(provider.getClass().getModule().getName())
                || !"SunMSCAPI".equals(Security.getProperty("security.provider.12"))
                || !"SunPKCS11".equals(Security.getProperty("security.provider.13"))) {
            throw new AssertionError("Missing Windows provider metadata");
        }
        var random = SecureRandom.getInstanceStrong();
        if (random.getProvider() == provider) throw new AssertionError("Selected the Windows RNG on Linux");
        Linker.Option.captureCallState("GetLastError", "WSAGetLastError", "errno");
        var path = Files.createTempFile("host file ", ".txt");
        try {
            var contents = Long.toString(random.nextLong());
            Files.writeString(path, contents);
            if (!Files.readString(path).equals(contents)) throw new AssertionError("Linux file I/O failed");
        } finally {
            Files.delete(path);
        }
    }
}
