package dev.goldberry.gradle.application.guest;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.zip.GZIPInputStream;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.archive.TarHeader;

/// The retained, digest-checked USTAR is also the authority for each cached file.
record GuestEngineArchive(GuestEngine engine) {
    private static final int OWNER_EXECUTE = 0b001_000_000;
    static final String SNAPSHOT = ".engine.tar.gz";

    String check(Path root, boolean extract) throws IOException {
        var snapshot = root.resolve(SNAPSHOT);
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(snapshot, LinkOption.NOFOLLOW_LINKS)
                || Files.size(snapshot) > GuestEngine.MAX_ARCHIVE
                || !ArchiveFiles.sha256(snapshot).equals(engine.sha256())) {
            throw new IOException("Guest engine SHA-256 mismatch. Check the archive against the trusted pin.");
        }
        var files = new HashSet<Path>();
        if (!extract) {
            try (var paths = Files.walk(root)) {
                for (var file : paths.filter(path -> !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)).toList()) {
                    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                        throw new IOException("Unexpected link or special file in cached guest engine.");
                    }
                    files.add(file);
                }
            }
            files.remove(snapshot);
        }
        var seen = new HashSet<Path>();
        long remaining = 2L << 30;
        try (var source = new BufferedInputStream(new GZIPInputStream(Files.newInputStream(snapshot), 65536))) {
            for (TarHeader entry; (entry = TarHeader.read(source)) != null;) {
                var name = entry.name();
                if (entry.directory() && name.endsWith("/")) {
                    name = name.substring(0, name.length() - 1);
                }
                for (var segment : name.split("/", -1)) {
                    ArchiveFiles.checkSegment(segment);
                }
                var path = root.resolve(name);
                if (name.equals(SNAPSHOT) || !seen.add(path) || seen.size() > 16384 || entry.size() > remaining) {
                    throw new IOException("Duplicate, reserved or oversized guest engine entry.");
                }
                remaining -= entry.size();
                if (extract) {
                    Files.createDirectories(entry.directory() ? path : path.getParent());
                    if (!entry.directory()) {
                        if (ArchiveFiles.copyAtMost(source, path, entry.size()) != entry.size()) {
                            throw new IOException("Truncated guest engine file.");
                        }
                        var mode = executable(entry) ? "rwx------" : "rw-------";
                        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(mode));
                    }
                } else if (entry.directory() ? !Files.isDirectory(path)
                        : !files.remove(path) || !matches(path, entry, source)) {
                    throw new IOException("Cached guest engine differs from its verified archive at " + name + ".");
                }
                entry.skipPadding(source);
            }
        }
        if (!files.isEmpty()) {
            throw new IOException("Unexpected files in cached guest engine.");
        }
        return verifyLayout(root);
    }

    private static boolean executable(TarHeader entry) {
        return (entry.mode() & OWNER_EXECUTE) != 0;
    }

    private static boolean matches(Path file, TarHeader entry, InputStream expected) throws IOException {
        if (Files.size(file) != entry.size() || Files.isExecutable(file) != executable(entry)) {
            return false;
        }
        var actual = new byte[16384];
        var comparison = new byte[actual.length];
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            for (int count; (count = input.read(actual)) != -1;) {
                if (expected.readNBytes(comparison, 0, count) != count
                        || !Arrays.equals(actual, 0, count, comparison, 0, count)) {
                    return false;
                }
            }
        }
        return true;
    }

    private String verifyLayout(Path root) throws IOException {
        boolean mac = engine.host().equals("macos-arm64");
        var base = mac ? "GoldberryProbe.app/Contents/" : "GoldberryProbe/";
        var launcher = base + (mac ? "MacOS/" : "bin/") + "GoldberryProbe";
        var libraries = base + (mac ? "app/" : "lib/app/");
        var manifest = root.resolve("engine.properties");
        if (!Files.isRegularFile(manifest) || Files.size(manifest) > 65536) {
            throw new IOException("Missing or invalid engine.properties.");
        }
        var properties = new Properties();
        try (var input = Files.newInputStream(manifest)) {
            properties.load(input);
        }
        if (!engine.version().equals(properties.getProperty("version"))
                || !engine.abi().equals(properties.getProperty("abi"))
                || !engine.host().equals(properties.getProperty("host"))
                || !launcher.equals(properties.getProperty("launcher"))) {
            throw new IOException("Guest engine version, ABI, host or launcher mismatch.");
        }
        var required = new HashSet<>(Set.of(launcher, base + (mac
                ? "runtime/Contents/Home/lib/modules" : "lib/runtime/lib/modules")));
        for (var tool : List.of("qemu-img", "qemu-system-x86_64", "qemu-system-aarch64")) {
            required.add(libraries + "lib" + tool + (mac ? ".dylib" : ".so"));
        }
        for (var name : required) {
            var path = root.resolve(name);
            if (!Files.isRegularFile(path) || Files.size(path) == 0) {
                throw new IOException("Missing guest engine file " + name + ".");
            }
        }
        if (!Files.isExecutable(root.resolve(launcher))) {
            throw new IOException("Guest engine launcher is not executable.");
        }
        return launcher;
    }
}
