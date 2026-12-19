package dev.goldberry.gradle.application.guest.library;

import java.io.IOException;
import java.lang.module.ModuleDescriptor.Version;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

/// Checks a managed Linux layout without loading guest code or consulting the host loader.
public final class LinuxRuntime {
    private static final Path WEBVIEW = Path.of("goldberry-libs/core/libgoldberry-webview.so");
    private static final Set<String> SYSTEM = Set.of("libc.so.6", "libm.so.6",
            "libdl.so.2", "libpthread.so.0", "librt.so.1", "libresolv.so.2", "libutil.so.1",
            "libgcc_s.so.1", "libstdc++.so.6", "libz.so.1");
    private static final Map<String, Version> BASELINE = Map.of("GLIBC", Version.parse("2.43"),
            "GLIBCXX", Version.parse("3.4.35"), "CXXABI", Version.parse("1.3.17"));

    private LinuxRuntime() {}

    static void checkLibraries(Path root, DeclaredNativePlan plan) throws IOException {
        var entries = new HashSet<Path>();
        for (var variant : plan.libraries().values()) {
            entries.add(Path.of(variant.entryFile()));
        }
        inspect(plan.target(), root, null, false, entries);
    }

    /// Returns the findings for a collected distribution. JVM and custom launches may use scripts.
    public static String inspect(Path root, Path launcher, boolean nativeImage) throws IOException {
        return inspect(GuestTarget.LINUX_X64, root, launcher, nativeImage);
    }

    /// Checks a returned distribution against the requested architecture and system loader.
    public static String inspect(GuestTarget target, Path root, Path launcher, boolean nativeImage) throws IOException {
        return inspect(target, root, launcher, nativeImage, new HashSet<>());
    }

    private static Set<Path> inventory(Path root) throws IOException {
        var files = new TreeSet<Path>();
        try (var tree = Files.walk(root)) {
            for (var path : tree.toList()) {
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    files.add(root.relativize(path));
                } else if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Unexpected link or special file in Linux distribution: " + path);
                }
            }
        }
        return files;
    }

    private static String inspect(GuestTarget target, Path root, Path launcher, boolean nativeImage, Set<Path> required)
            throws IOException {
        var loader = switch (target) {
            case LINUX_X64 -> "/lib64/ld-linux-x86-64.so.2";
            case LINUX_ARM64 -> "/lib/ld-linux-aarch64.so.1";
            default -> throw new IOException("Unsupported Linux target: " + target.id());
        };
        var loaderName = Path.of(loader).getFileName().toString();
        var report = new StringBuilder(target.id() + " ELF64 little-endian, Ubuntu 26.04\n"
                + "Checked numeric GLIBC, GLIBCXX and CXXABI requirements. Other versions, runtime loading "
                + "and symbol availability remain unverified.\n");
        var libraries = new HashSet<Path>();
        var files = inventory(root);
        if (launcher != null && !files.contains(launcher)) {
            throw new IOException("Missing Linux launcher: " + launcher);
        }
        for (var path : files) {
            if (path.getFileName().toString().matches(".*\\.so(?:\\.[0-9]+)*+")) {
                required.add(path);
            }
            var elf = ElfFile.read(root.resolve(path));
            if (elf == null) {
                if (path.equals(launcher)) {
                    try (var input = Files.newInputStream(root.resolve(path))) {
                        if (nativeImage || input.read() != '#' || input.read() != '!') {
                            throw new IOException("Invalid Linux launcher format: " + path);
                        }
                    }
                    report.append("\n").append(path).append(" script\n");
                }
                continue;
            }
            if (checkType(target, loader, path, elf, path.equals(launcher))) {
                libraries.add(path);
            }
            checkVersions(path, elf.versions());
            var search = directories(root, path, elf.rpath());
            if (!elf.runpath().isEmpty()) {
                search = directories(root, path, elf.runpath());
            }
            report.append('\n').append(path).append(elf.type() == 2 ? " ET_EXEC" : " ET_DYN");
            if (launcher != null) {
                report.append(" sha256=").append(ArchiveFiles.sha256(root.resolve(path)));
            }
            if (elf.interpreter() != null) {
                report.append("\n  INTERP ").append(elf.interpreter());
            }
            if (elf.soname() != null) {
                checkName(path, elf.soname());
                report.append("\n  SONAME ").append(elf.soname());
            }
            report.append("\n  RPATH ").append(elf.rpath()).append("\n  RUNPATH ").append(elf.runpath())
                    .append("\n  VERNEED ").append(elf.versions()).append('\n');
            for (var name : elf.needed()) {
                checkName(path, name);
                var match = search.stream().map(dir -> dir.resolve(name)).filter(files::contains).findFirst();
                report.append("  NEEDED ").append(name).append(" -> ");
                if (match.isPresent()) {
                    required.add(match.get());
                    report.append(match.get());
                } else if (SYSTEM.contains(name) || loaderName.equals(name)) {
                    report.append("system");
                } else if (launcher != null && path.equals(WEBVIEW)) {
                    report.append("optional WebView system dependency (unverified)");
                } else {
                    throw new IOException(path + " needs " + name + ". Supply that filename on its $ORIGIN "
                            + "search path. RUNPATH " + elf.runpath() + ", RPATH " + elf.rpath() + ".");
                }
                report.append('\n');
            }
            if (report.length() > 4 * 1024 * 1024) {
                throw new IOException("Excessive ELF metadata in Linux distribution.");
            }
        }
        required.removeAll(libraries);
        if (!required.isEmpty()) {
            throw new IOException("Expected " + target.id() + " ELF shared libraries at " + required);
        }
        return report.toString();
    }

    private static boolean checkType(GuestTarget target, String loader, Path path, ElfFile elf, boolean launcher)
            throws IOException {
        int machine = target == GuestTarget.LINUX_X64 ? 62 : 183;
        if (elf.machine() != machine || elf.type() != 2 && elf.type() != 3) {
            throw new IOException("Expected " + target.id() + " ELF executable or shared object at " + path
                    + ", found machine " + elf.machine() + " and type " + elf.type());
        }
        boolean library = elf.type() == 3 && elf.interpreter() == null && !elf.pie();
        if (library && launcher) {
            throw new IOException("Linux launcher is a shared library: " + path);
        }
        if (!library && !loader.equals(elf.interpreter())) {
            throw new IOException("Expected Linux interpreter " + loader + " for " + path);
        }
        return library;
    }

    private static void checkName(Path path, String name) throws IOException {
        if (name.isBlank() || name.contains("/") || name.contains("\\") || name.contains("$")
                || name.equals(".") || name.equals("..")) {
            throw new IOException("Expected a library filename in " + path + ", found " + name);
        }
    }

    private static List<Path> directories(Path root, Path path, List<String> entries) throws IOException {
        var directories = new ArrayList<Path>();
        for (var entry : entries) {
            var parts = entry.split("/", -1);
            if ((!parts[0].equals("$ORIGIN") && !parts[0].equals("${ORIGIN}"))
                    || entry.contains(";") || entry.contains("\\")) {
                throw new IOException("Expected an $ORIGIN-relative loader path in " + path + ", found '" + entry + "'");
            }
            var directory = path.resolveSibling("");
            for (int i = 1; i < parts.length; i++) {
                if (parts[i].equals("..") && !Files.isDirectory(root.resolve(directory))) {
                    throw new IOException("Missing directory before '..' in " + path + ": " + entry);
                }
                directory = directory.resolve(parts[i]).normalize();
                if (directory.startsWith("..") || parts[i].contains("$")) {
                    throw new IOException("Unsafe loader path in " + path + ": " + entry);
                }
            }
            directories.add(directory);
        }
        return directories;
    }

    private static void checkVersions(Path path, List<String> versions) throws IOException {
        for (var version : versions) {
            var parts = version.split("_", 2);
            var limit = BASELINE.get(parts[0]);
            if (limit == null || parts.length != 2 || !parts[1].matches("[0-9.]+")) {
                continue;
            }
            if (!parts[1].matches("[0-9]{1,6}(?:\\.[0-9]{1,6}){0,3}") || Version.parse(parts[1]).compareTo(limit) > 0) {
                throw new IOException(path + " requires unsupported " + version + ". Ubuntu 26.04 baseline: "
                        + parts[0] + "_" + limit);
            }
        }
    }
}
