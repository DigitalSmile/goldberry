package sun.nio.ch;

import java.io.FileDescriptor;
import java.io.IOException;
import jdk.internal.util.OperatingSystem;

/// Keeps Linux-only transfer and initialization calls out of the Darwin
/// image. Both JDKs use the same binary name for different JNI entry points.
final class FileDispatcherImpl extends UnixFileDispatcherImpl {
    static {
        if (OperatingSystem.isLinux()) {
            IOUtil.load();
            init0();
        }
    }

    @Override
    int force(FileDescriptor fd, boolean metadata) throws IOException {
        return OperatingSystem.isMacOS() ? force0(fd, metadata) : super.force(fd, metadata);
    }

    @Override
    boolean canTransferToFromOverlappedMap() {
        return OperatingSystem.isLinux() && super.canTransferToFromOverlappedMap();
    }

    @Override
    int maxDirectTransferSize() {
        return OperatingSystem.isMacOS() ? super.maxDirectTransferSize() : 0x7ffff000;
    }

    @Override
    long transferTo(FileDescriptor src, long offset, long size, FileDescriptor dst, boolean append) {
        return transferTo0(src, offset, size, dst, append);
    }

    @Override
    long transferFrom(FileDescriptor src, FileDescriptor dst, long offset, long size, boolean append) {
        return OperatingSystem.isMacOS() ? super.transferFrom(src, dst, offset, size, append)
                : transferFrom0(src, dst, offset, size, append);
    }

    static native int force0(FileDescriptor fd, boolean metadata) throws IOException;
    static native long transferTo0(FileDescriptor src, long offset, long size, FileDescriptor dst, boolean append);
    static native long transferFrom0(FileDescriptor src, FileDescriptor dst, long offset, long size, boolean append);
    static native void init0();
}
