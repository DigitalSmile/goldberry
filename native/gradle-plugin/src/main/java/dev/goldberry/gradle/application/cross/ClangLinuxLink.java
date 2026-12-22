package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/// Uses the same Clang target, sysroot and LLD driver for preflight and Native Image.
record ClangLinuxLink(LinuxTarget profile, String host) {
    // LLD's build-time vendor string precedes its name, e.g. "Homebrew LLD 23.1.7".
    private static final Pattern LLD_VERSION = Pattern.compile(
            "(?:[A-Za-z0-9._+-]+ )*LLD [0-9]+(?:\\.[0-9]+)+(?:git)?(?: \\(.+\\))?");
    private static final Set<String> HOST_PATHS = Set.of("SDKROOT", "MACOSX_DEPLOYMENT_TARGET", "CPATH",
            "C_INCLUDE_PATH", "LIBRARY_PATH", "COMPILER_PATH", "INCLUDE", "LIB", "LIBPATH", "CL", "_CL_", "LINK");

    private boolean windows() {
        return host.equals(CrossCompile.WINDOWS);
    }

    // MSYS2 Clang defaults to compiler-rt and libunwind for every target. Both
    // Linux sysroots supply GCC's runtime and unwinder for their respective CPUs.
    private List<String> linkerOptions() {
        var options = new ArrayList<>(List.of("-fuse-ld=lld", "-Wl,-z,max-page-size=65536"));
        if (windows()) options.addAll(List.of("--rtlib=libgcc", "--unwindlib=libgcc"));
        return options;
    }

    private String setup() {
        var tools = windows() ? "Put Windows tar.exe, clang.exe, ld.lld.exe and llvm-readelf.exe"
                : "Install Apple Command Line Tools, put ld.lld and llvm-readelf";
        return tools + " on PATH, and set -P"
                + profile.sysrootProperty() + "=<directory> to the " + profile.triple
                + " sysroot with glibc, GCC startup objects and zlib development files.";
    }

    private Path compiler(HostChecks tools) throws IOException, InterruptedException {
        return windows() ? LinuxCross.driver("clang.exe") : Path.of(tools.run("xcrun", "--find", "clang").strip());
    }

    void configure(HostChecks tools, Path jdk, Path target, Path sysroot, List<String> args)
            throws IOException, InterruptedException {
        var work = tools.work();
        if (sysroot == null) throw new IOException(setup());
        options(args, work, compiler(tools), sysroot.toRealPath());
        if (windows()) {
            configureWindows(tools, jdk, target);
            return;
        }
        LinuxCross.copySources(work, "MacLinuxBuilder.java", "MacLinuxProviders.java",
                "mac-linux/DefaultFileSystemProvider.java", "mac-linux/DefaultSelectorProvider.java",
                "mac-linux/FileDispatcherImpl.java");
        var javac = jdk.resolve("bin/javac").toString();
        tools.run(javac, "-d", "builder", "UnixBuilder.java", "MacLinuxBuilder.java");
        tools.run(jdk.resolve("bin/java").toString(), "-cp", "builder", "dev.goldberry.prototype.MacLinuxBuilder",
                "patch", target.resolve("jmods").toString(), profile.id);
        tools.run(javac, "--patch-module", "java.base=mac-linux", "-d", "patch/java.base",
                "mac-linux/DefaultFileSystemProvider.java", "mac-linux/DefaultSelectorProvider.java",
                "mac-linux/FileDispatcherImpl.java");
        tools.run(javac, "--add-modules", "org.graalvm.nativeimage", "-d", "substitutions",
                profile.providers, "MacLinuxProviders.java");
    }

    private void configureWindows(HostChecks tools, Path jdk, Path target) throws IOException, InterruptedException {
        LinuxCross.copySources(tools.work(), "WindowsHostBuilder.java", "WindowsHostBuilderTest.java",
                "WindowsLinuxCompiler.java", "WindowsHostProviders.java", "UnixFeature.java");
        var javac = jdk.resolve("bin/javac.exe").toString();
        var java = jdk.resolve("bin/java.exe").toString();
        tools.run(javac, "-d", "builder", "UnixBuilder.java", "WindowsHostBuilder.java", "WindowsHostBuilderTest.java",
                "WindowsLinuxCompiler.java");
        tools.run(java, "-cp", "builder", "dev.goldberry.prototype.WindowsHostBuilder",
                "patch", target.resolve("jmods").toString(), profile.id);
        tools.run(java, "-cp", "builder", "dev.goldberry.prototype.WindowsLinuxCompiler", "patch/builder");
        tools.run(java, "-Xverify:all", providers(tools.work()),
                "--patch-module=java.base=patch/java.base", "--patch-module=java.prefs=patch/java.prefs",
                "--patch-module=jdk.net=patch/jdk.net", "--patch-module=jdk.sctp=patch/jdk.sctp",
                "-cp", "builder", "dev.goldberry.prototype.WindowsHostBuilderTest", "patch", profile.id);
        tools.run(javac, "--add-modules", "org.graalvm.nativeimage", "-d", "substitutions",
                "WindowsHostProviders.java", "UnixFeature.java");
    }

    private static String providers(Path work) {
        return "-Djava.security.properties=" + work.resolve("patch/providers.properties").toUri().toASCIIString();
    }

    void options(List<String> args, Path work, Path compiler, Path sysroot) throws IOException {
        for (var arg : args) {
            if (arg.startsWith("--native-compiler-options") || arg.startsWith("-H:CCompilerOption")
                    || arg.startsWith("-H:NativeLinkerOption")) {
                throw new IOException("The " + host + " to Linux adapter selects the sysroot and linker");
            }
        }
        LinuxCross.options(profile, args, work, compiler);
        // Non-Linux drivers omit the glibc subdirectory containing the target's replacement libjvm.
        var provider = windows() ? "dev.goldberry.prototype.unix.WindowsHostProviders,"
                + "sun.nio.ch.UnixDomainSockets,sun.nio.fs.UnixNativeDispatcher" : "dev.goldberry.prototype.linux.MacLinuxProviders";
        var options = new ArrayList<>(List.of("-J-Dsvm.targetName=Linux",
                "--native-compiler-options=--target=" + profile.triple, "--native-compiler-options=--sysroot=" + sysroot,
                "-H:+UnlockExperimentalVMOptions",
                "-H:CLibraryPath=" + work.resolve("host/lib/svm/clibraries/linux-" + profile.arch + "/glibc")));
        for (var option : linkerOptions()) options.add("-H:NativeLinkerOption=" + option);
        options.addAll(List.of("-H:-UnlockExperimentalVMOptions",
                "-J--patch-module=org.graalvm.nativeimage.objectfile=" + work.resolve("patch/objectfile"),
                "-J--patch-module=jdk.net=" + work.resolve("patch/jdk.net"),
                "-J--patch-module=jdk.sctp=" + work.resolve("patch/jdk.sctp"),
                "--future-defaults=run-time-initialize-file-system-providers",
                "--initialize-at-run-time=" + provider + ",java.net.DefaultInterface,"
                        + "sun.nio.ch.SocketOptionRegistry$LazyInitialization,sun.nio.fs.LinuxNativeDispatcher,sun.nio.ch.EPoll"));
        args.addAll(0, options);
        if (windows()) {
            args.addAll(0, List.of("-J--patch-module=java.prefs=" + work.resolve("patch/java.prefs"),
                    "-J--patch-module=org.graalvm.nativeimage.builder=" + work.resolve("patch/builder"),
                    "-J--add-opens=java.base/jdk.internal.module=ALL-UNNAMED",
                    "-J" + providers(work),
                    "-J-Dgoldberry.unix.security=" + work.resolve("target/conf/security/java.security"),
                    // Windows skips the Unix TCP provider. Initializing on the host freezes a null provider.
                    "--initialize-at-run-time=sun.net.NetHooks",
                    "--features=dev.goldberry.prototype.unix.UnixFeature"));
        }
    }

    void check(HostChecks tools, Path sysroot) throws IOException, InterruptedException {
        if (sysroot == null || !Files.isDirectory(sysroot)) {
            throw new IOException((sysroot == null ? "Missing " + profile.id + " sysroot" : "Invalid sysroot " + sysroot)
                    + ". " + setup());
        }
        try {
            var root = sysroot.toRealPath();
            if (root.getParent() == null) throw new IOException("The host filesystem cannot serve as a Linux sysroot");
            if (windows() && !tools.run("tar.exe", "--version").contains("bsdtar")) {
                throw new IOException("Use the Windows bsdtar for archives on drive-letter paths");
            }
            var compiler = compiler(tools).toString();
            var builtin = Path.of(tools.run(compiler, "-print-resource-dir").strip()).resolve("include").toRealPath();
            // Reference both libraries so a linker using --as-needed cannot discard zlib.
            Files.writeString(tools.work().resolve("probe.c"), """
                    #include <stdio.h>
                    #include <zlib.h>
                    int main(void) { return puts(zlibVersion()) < 0; }
                    """);
            var headers = clang(tools, compiler, root, "-H", "-c", "probe.c", "-o", "probe.o");
            checkHeaders(root, builtin, headers);
            var link = linkerOptions();
            link.addAll(List.of("-Wl,--trace,-v", "probe.o", "-lz", "-o", "probe"));
            var trace = clang(tools, compiler, root, link.toArray(String[]::new));
            checkTrace(root, trace);
            var image = tools.work().resolve("probe");
            CrossCompile.checkImage(profile.id, image);
            checkLibraries(LinuxElf.inspect(profile.id, image, tools.work(), "llvm-readelf"));
        } catch (IOException failure) {
            throw new IOException(failure.getMessage() + ". " + setup(), failure);
        }
    }

    private String clang(HostChecks tools, String compiler, Path root, String... args)
            throws IOException, InterruptedException {
        var command = new ArrayList<>(List.of(compiler, "--target=" + profile.triple, "--sysroot=" + root));
        command.addAll(List.of(args));
        var process = new ProcessBuilder(command).directory(tools.work().toFile());
        clearHostPaths(process.environment());
        return tools.run(process, 30);
    }

    static void clearHostPaths(Map<String, ?> environment) {
        // Windows environment names are case insensitive, including in a Developer Command Prompt.
        environment.keySet().removeIf(name -> HOST_PATHS.contains(name.toUpperCase(Locale.ROOT)));
    }

    /// Clang supplies builtin headers such as stddef.h. Other includes must come from the target.
    static void checkHeaders(Path root, Path builtin, String output) throws IOException {
        var stdio = false;
        var zlib = false;
        for (var line : output.lines().toList()) {
            if (!line.startsWith(".")) continue;
            var header = Path.of(line.replaceFirst("^\\.+ ", "")).toRealPath();
            if (header.startsWith(root)) {
                stdio |= header.endsWith("stdio.h");
                zlib |= header.endsWith("zlib.h");
            } else if (!header.startsWith(builtin)) {
                throw new IOException("Header outside the Linux sysroot and Clang resource directory: " + header);
            }
        }
        if (!stdio || !zlib) throw new IOException("Expected stdio.h and zlib.h from the Linux sysroot");
    }

    /// LLD can follow absolute symlinks in a copied sysroot. Inspect the resolved inputs.
    static void checkTrace(Path root, String trace) throws IOException {
        var lines = trace.lines().toList();
        if (lines.size() < 3 || !LLD_VERSION.matcher(lines.get(0)).matches() || !lines.contains("probe.o")) {
            throw new IOException("Expected an LLVM LLD link trace for probe.o");
        }
        for (var line : lines.subList(1, lines.size())) {
            if (line.equals("probe.o")) continue;
            var input = Path.of(line);
            if (!input.isAbsolute() || !input.toRealPath().startsWith(root)) {
                throw new IOException("Link input outside the Linux sysroot: " + line);
            }
        }
    }

    static void checkLibraries(Map<String, Object> requirements) throws IOException {
        if (!(requirements.get("needed") instanceof List<?> libraries) || !libraries.contains("libz.so.1")) {
            throw new IOException("Expected the Linux probe to require libz.so.1");
        }
    }
}
