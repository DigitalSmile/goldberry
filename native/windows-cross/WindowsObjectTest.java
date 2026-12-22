package dev.goldberry.prototype;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/// Exercises the Native Image COFF layout without executing target code or installing a Windows SDK.
final class WindowsObjectTest {
    public static void main(String[] args) throws IOException {
        check(object(), new WindowsObject(3, 16, 3, 1, 4, 1));
        var noUnwind = object().putChar(2, (char) 1).putShort(224, (short) 0);
        noUnwind.put(230, "main\0".getBytes(StandardCharsets.US_ASCII));
        check(noUnwind, new WindowsObject(1, 16, 3, 2, 1, 0));
        reject(ByteBuffer.allocate(19), "AMD64");
        reject(object().putChar(0, (char) 0xaa64), "AMD64");
        reject(object().putInt(12, Integer.MAX_VALUE), "symbol table");
        reject(object().putInt(36, -1), "section");
        reject(object().putInt(56, 0), ".text");
        reject(object().putInt(44, Integer.MAX_VALUE), "relocation table");
        reject(object().putInt(176, 3), "relocation");
        reject(object().putChar(180, (char) 13), "AMD64 relocation");
        reject(object().putInt(234, 400), "symbol name");
        reject(object().putShort(242, (short) 0), "main");
        reject(object().putChar(2, (char) 2), "Incomplete");
        reject(object().putInt(116, 11), ".pdata");
        reject(object().putInt(206, 1), ".pdata relocation");
        reject(object().putInt(164, 17), "code range");
        reject(object().put(158, (byte) 3), "UNWIND_INFO");
        checkExtendedCount();
        checkProviders();
    }

    private static void checkProviders() throws IOException {
        var jni = Set.of("Java_java_io_WinNTFileSystem_initIDs", "Java_java_lang_ProcessEnvironment_environmentBlock",
                "Java_sun_security_provider_NativeSeedGenerator_nativeGenerateSeed",
                "Java_sun_security_mscapi_PRNG_getContext", "Java_sun_security_mscapi_PRNG_generateSeed",
                "Java_sun_security_mscapi_PRNG_releaseContext");
        var names = new HashSet<>(jni);
        names.addAll(Set.of("WindowsFileSystemProvider_open", "Windowsx64Linker_arrangeDowncall", "WEPollPoller_poll"));
        rejectProviders(names, jni, "WSAGetLastError");
        names.add("WSAGetLastError");
        rejectProviders(names, jni, "JNI_OnLoad_sunmscapi");
        names.add("JNI_OnLoad_sunmscapi");
        names.remove("Java_sun_security_mscapi_PRNG_generateSeed");
        rejectProviders(names, jni, "PRNG_generateSeed");
        names.add("Java_sun_security_mscapi_PRNG_generateSeed");
        WindowsObject.verifyProviders(names, jni, "application.obj");
        try {
            WindowsObject.verifyProviders(names, jni, "counter.obj");
            throw new AssertionError("Accepted an unwoven Counter object");
        } catch (IOException problem) {
            if (!problem.getMessage().contains("woven Counter")) throw problem;
        }
        names.addAll(Set.of("Counter_bindings_test", "Counter$Commands_actions_test"));
        WindowsObject.verifyProviders(names, jni, "counter.obj");
        rejectProviders(names, jni, "Missing IOCP");
        names.add("Iocp_open");
        WindowsObject.verifyProviders(names, jni, "probe.obj");
        rejectProviders(names, Set.of(), "Unknown Windows JNI");
        var minimal = new HashSet<>(names);
        minimal.remove("WEPollPoller_poll");
        minimal.remove("Java_java_lang_ProcessEnvironment_environmentBlock");
        WindowsObject.verifyProviders(minimal, jni, "application.obj");
        rejectProviders(minimal, jni, "WEPollPoller");
        minimal.add("Poller_poll");
        rejectProviders(minimal, jni, "application.obj", "WEPollPoller");
        minimal.add("WEPollPoller_poll");
        rejectProviders(minimal, jni, "environmentBlock");
        minimal.add("ProcessEnvironment_getenv");
        rejectProviders(minimal, jni, "application.obj", "environmentBlock");
        for (var host : Set.of("NativePRNG$RandomIO_init", "LinuxFileSystemProvider_open", "EPollPoller_poll",
                "SysVx64Linker_arrangeDowncall", "MacOSXFileSystemProvider_open", "KQueuePoller_poll",
                "MacOsAArch64Linker_arrangeDowncall", "LinuxAArch64Linker_arrangeDowncall")) {
            names.add(host);
            rejectProviders(names, jni, "Host provider");
            names.remove(host);
        }
    }

    private static void rejectProviders(Set<String> names, Set<String> exports, String reason) throws IOException {
        rejectProviders(names, exports, "probe.obj", reason);
    }

    private static void rejectProviders(Set<String> names, Set<String> exports, String object, String reason)
            throws IOException {
        try {
            WindowsObject.verifyProviders(names, exports, object);
            throw new AssertionError("Accepted invalid providers");
        } catch (IOException problem) {
            if (!problem.getMessage().contains(reason)) throw problem;
        }
    }

    private static ByteBuffer object() {
        // Three section headers, 32 bytes of data, four relocations, three symbols, one long name.
        var obj = ByteBuffer.allocate(275).order(ByteOrder.LITTLE_ENDIAN);
        obj.putChar(0, (char) 0x8664).putChar(2, (char) 3).putInt(8, 212).putInt(12, 3);
        obj.put(20, ".text".getBytes(StandardCharsets.US_ASCII)).putInt(36, 16).putInt(40, 140);
        obj.putInt(44, 172).putChar(52, (char) 1).putInt(56, 0x60000020);
        obj.put(60, ".xdata".getBytes(StandardCharsets.US_ASCII)).putInt(76, 4).putInt(80, 156);
        obj.put(100, ".pdata".getBytes(StandardCharsets.US_ASCII)).putInt(116, 12).putInt(120, 160);
        obj.putInt(124, 182).putChar(132, (char) 3);
        obj.put(156, (byte) 1).putInt(164, 16);
        obj.putInt(176, 2).putChar(180, (char) 4);
        for (int i = 0; i < 3; i++) {
            int at = 182 + i * 10;
            obj.putInt(at, i * 4).putInt(at + 4, i == 2 ? 0 : 1).putChar(at + 8, (char) 3);
        }
        obj.put(212, "unwind".getBytes(StandardCharsets.US_ASCII)).putShort(224, (short) 2);
        obj.putInt(234, 4).putShort(242, (short) 1).put(246, (byte) 2);
        obj.put(248, "run".getBytes(StandardCharsets.US_ASCII)).put(264, (byte) 2);
        obj.putInt(266, 9).put(270, "main".getBytes(StandardCharsets.US_ASCII));
        return obj;
    }

    private static void checkExtendedCount() throws IOException {
        int count = 65536;
        int rel = 275 + count * 4;
        var obj = ByteBuffer.allocate(rel + (count + 1) * 10).order(ByteOrder.LITTLE_ENDIAN);
        obj.put(object()).putInt(36, count * 4).putInt(40, 275).putInt(44, rel);
        obj.putChar(52, (char) 0xffff).putInt(56, 0x61000020).putInt(rel, count + 1);
        for (int i = 0; i < count; i++) {
            int at = rel + 10 * (i + 1);
            obj.putInt(at, 4 * i).putInt(at + 4, 2).putChar(at + 8, (char) 4);
        }
        check(obj, new WindowsObject(3, count * 4, 3, 1, count + 3, 1));
        reject(obj.putInt(rel, 5), "extended");
    }

    private static void check(ByteBuffer obj, WindowsObject expected) throws IOException {
        var actual = WindowsObject.inspect(obj.array());
        if (!expected.equals(actual)) throw new AssertionError(actual);
    }

    private static void reject(ByteBuffer obj, String reason) throws IOException {
        try {
            WindowsObject.inspect(obj.array());
            throw new AssertionError("Accepted invalid " + reason);
        } catch (IOException problem) {
            if (!problem.getMessage().contains(reason)) throw problem;
        }
    }
}
