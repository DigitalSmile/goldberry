package dev.goldberry.prototype.windows.probe;

import java.lang.foreign.Linker;
import java.nio.channels.AsynchronousServerSocketChannel;

/// Runs the probe operations on the build machine independently of the Windows checks.
final class WindowsProbeTest {
    public static void main(String[] args) throws Throwable {
        WindowsProbe.files();
        try (var server = AsynchronousServerSocketChannel.open()) {
            WindowsProbe.sockets(server);
        }
        WindowsProbe.sort(Linker.nativeLinker());
    }
}
