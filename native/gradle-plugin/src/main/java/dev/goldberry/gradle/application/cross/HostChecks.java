package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Pattern;

import dev.goldberry.gradle.application.HostTarget;
import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.progress.LogRedaction;

/// Probes installed host tools in a private directory. Target binaries are only read as data.
record HostChecks(Path work) {
    private static final String INSTALL_CE = "Install GraalVM CE 25+ from "
            + "https://github.com/graalvm/graalvm-ce-builds/releases and set goldberry.graalvmHome or GRAALVM_HOME.";
    private static final List<String> DARWIN_OPTIONS = List.of("-arch", "-platform_version",
            "-exported_symbols_list", "-Z", "-ignore_auto_link", "-fatal_warnings", "-S", "-dead_strip",
            "-dead_strip_dylibs", "-fixup_chains", "-adhoc_codesign");

    static List<String> check(Path home, String host, List<String> targets, boolean prepare) throws InterruptedException {
        return check(home, host, targets, prepare, profile -> null, null, null);
    }

    static List<String> check(Path home, String host, List<String> targets, boolean prepare,
            Function<LinuxTarget, Path> sysroot, Path windowsCrt, Path windowsSdk) throws InterruptedException {
        var failures = new ArrayList<String>();
        try {
            var work = Files.createTempDirectory("goldberry-cross-");
            try {
                var checks = new HostChecks(work);
                checks.checkJdk(home.toAbsolutePath(), host, failures);
                var windowsHost = host.equals(CrossCompile.WINDOWS);
                if (windowsHost && !prepare && targets.stream().anyMatch(target -> !host.equals(target))) {
                    checks.checkWindowsDriver(home.toAbsolutePath(), failures);
                }
                for (var target : targets) {
                    try {
                        // Preparing foreign data on Windows needs neither LLVM nor a target sysroot.
                        if (windowsHost && prepare && !host.equals(target)) continue;
                        if (target.equals(CrossCompile.WINDOWS) && (isLinux(host) || host.equals(CrossCompile.MAC))) {
                            // The JDK can be prepared independently of Microsoft's development archives.
                            if (prepare) continue;
                            var probe = new HostChecks(Files.createDirectories(work.resolve(CrossCompile.WINDOWS)));
                            probe.checkWindows(host, windowsCrt, windowsSdk, failures);
                        } else if ((host.equals(CrossCompile.MAC) || windowsHost) && target.startsWith("linux-")) {
                            if (prepare) continue;
                            var profile = LinuxTarget.of(target);
                            var probe = new HostChecks(Files.createDirectories(work.resolve(profile.id)));
                            new ClangLinuxLink(profile, host).check(probe, sysroot.apply(profile));
                        } else {
                            checks.checkLink(host, target);
                        }
                    } catch (IOException failure) {
                        failures.add(host + " → " + target + " link: " + failure.getMessage());
                    }
                }
            } finally {
                ArchiveFiles.removeOutput(work);
            }
        } catch (IOException failure) {
            failures.add("Cannot prepare or clean the host probe directory: " + failure.getMessage());
        }
        return failures;
    }

    /// Validate the host identity before invoking any tools in a selected JDK.
    static Properties release(Path home, String host) throws IOException {
        var properties = new Properties();
        try (var input = Files.newBufferedReader(home.resolve("release"))) {
            properties.load(input);
            properties.replaceAll((key, value) -> value.toString().replaceAll("^\"|\"$", ""));
            for (var name : List.of("IMPLEMENTOR", "JAVA_VERSION", "GRAALVM_VERSION", "JAVA_RUNTIME_VERSION",
                    "SOURCE", "OS_NAME", "OS_ARCH")) {
                if (properties.getProperty(name, "").isBlank()) {
                    throw new IOException("Missing " + name + " in " + home.resolve("release"));
                }
            }
            var platform = HostTarget.platform(properties.getProperty("OS_NAME"), properties.getProperty("OS_ARCH"));
            var vendor = properties.getProperty("IMPLEMENTOR");
            var java = properties.getProperty("JAVA_VERSION");
            var graal = properties.getProperty("GRAALVM_VERSION");
            if (!host.equals(platform) || !vendor.equals("GraalVM Community") || Runtime.Version.parse(java).feature() < 25
                    || !graal.matches("[0-9]+(\\.[0-9]+)*") || Integer.parseInt(graal.split("\\.")[0]) < 25) {
                throw new IOException("Expected GraalVM CE 25+ for " + host + ", found " + vendor + " " + graal
                        + " (Java " + java + ", " + platform + ")");
            }
            return properties;
        } catch (IllegalArgumentException malformed) {
            throw new IOException("Invalid JDK release metadata at " + home, malformed);
        }
    }

    private void checkJdk(Path home, String host, List<String> failures) throws InterruptedException {
        Properties release;
        try {
            release = release(home, host);
        } catch (IOException failure) {
            failures.add(host + " JDK at " + home + ": " + failure.getMessage() + ". " + INSTALL_CE);
            return;
        }
        var windows = host.equals("windows-x64");
        for (var name : List.of("java", "javac", "native-image")) {
            var tool = home.resolve("bin").resolve(windows ? name + ".exe" : name);
            if (windows && name.equals("native-image") && Files.notExists(tool)) {
                var driver = home.resolve(WindowsHost.DRIVER);
                tool = Files.isRegularFile(driver) ? driver : tool.resolveSibling("native-image.cmd");
            }
            try {
                var output = run(tool.toString(), "--version");
                var expected = (name.equals("java") ? "openjdk" : name) + " " + release.getProperty("JAVA_VERSION");
                var graal = release.getProperty("GRAALVM_VERSION");
                if (output.lines().noneMatch(line -> line.equals(expected) || line.startsWith(expected + " "))
                        || !name.equals("javac") && !reportsCe(output, graal)) {
                    throw new IOException("Expected " + expected + " from GraalVM CE " + graal + ", got " + firstLine(output));
                }
            } catch (IOException failure) {
                failures.add(host + " " + tool + ": " + failure.getMessage() + ". " + INSTALL_CE);
            }
        }
    }

    static boolean reportsCe(String output, String graal) {
        // The first 25.0.0 release prints "GraalVM CE 25+37.1".
        return output.contains("GraalVM CE " + graal + "+") || graal.matches("[0-9]+\\.0\\.0")
                && output.contains("GraalVM CE " + graal.substring(0, graal.indexOf('.')) + "+");
    }

    private void checkWindowsDriver(Path home, List<String> failures) throws InterruptedException {
        if (!Files.isRegularFile(home.resolve(WindowsHost.DRIVER))) {
            failures.add("Missing " + home.resolve(WindowsHost.DRIVER) + ". " + INSTALL_CE);
            return;
        }
        if (!failures.isEmpty()) return; // Never launch a driver from an unverified JDK.
        // CE also supports discovering Visual Studio outside a Developer Command Prompt.
        // Let the real driver initialize its environment without starting image generation.
        try {
            var command = WindowsHost.driver(home, work.resolve("host probe.args"),
                    List.of("--dry-run", "-cp", work.toString(), "GoldberryPreflight"));
            var process = new ProcessBuilder(command).directory(work.toFile());
            process.environment().put("JAVA_HOME", home.toString());
            process.environment().put("GRAALVM_HOME", home.toString());
            run(process, 30);
        } catch (IOException failure) {
            failures.add("Windows Native Image driver: " + failure.getMessage()
                    + ". Use an x64 Developer Command Prompt with cl.exe on PATH.");
        }
    }

    private void checkWindows(String host, Path crt, Path sdk, List<String> failures) throws IOException, InterruptedException {
        var prefix = host + " → " + CrossCompile.WINDOWS + ": ";
        var before = failures.size();
        // BSD cp supports the archive copy used for the private JDK but has no --version.
        var source = Files.writeString(work.resolve("probe.c"), """
                __declspec(dllimport) void ExitProcess(unsigned int);
                int main(void) { ExitProcess(0); return 0; }
                """);
        try {
            run("cp", "-a", "probe.c", "copy.c");
            if (Files.mismatch(source, work.resolve("copy.c")) != -1) throw new IOException("Copied file differs");
        } catch (IOException failure) {
            failures.add(prefix + failure.getMessage() + ". Put cp with archive mode (-a) on PATH.");
        }
        try {
            if (!run("lld-link", "--version").contains("LLD ")) throw new IOException("Expected LLVM LLD");
        } catch (IOException failure) {
            failures.add(prefix + failure.getMessage() + ". Put LLVM's lld-link on PATH.");
        }
        try {
            WindowsCross.checkLibraries(crt, sdk);
        } catch (IOException failure) {
            failures.add(prefix + "Windows x64 import libraries: " + failure.getMessage());
        }
        if (!host.equals(CrossCompile.MAC)) return;
        try {
            var clang = run("xcrun", "--find", "clang").strip();
            run(clang, "--target=x86_64-pc-windows-msvc", "-nostdinc", "-c", "probe.c", "-o", "probe.obj");
        } catch (IOException failure) {
            throw new IOException(failure.getMessage() + ". Install Apple Command Line Tools with xcode-select --install.", failure);
        }
        if (failures.size() != before) return;
        // Check the actual COFF driver and its CRT search paths without launching a foreign program.
        WindowsCross.extractImports(crt, sdk, Files.createDirectory(work.resolve("imports")));
        try {
            run("lld-link", "/machine:x64", "/subsystem:console", "/incremental:no", "/filealign:4096", "/timestamp:0",
                    "/libpath:imports", "/out:probe.exe", "probe.obj", "msvcrt.lib", "kernel32.lib");
            CrossCompile.checkImage(CrossCompile.WINDOWS, work.resolve("probe.exe"));
        } catch (IOException failure) {
            throw new IOException(failure.getMessage() + ". Use LLVM's COFF driver lld-link on PATH.", failure);
        }
    }

    private static boolean isLinux(String host) {
        return host.equals("linux-x64") || host.equals("linux-aarch64");
    }

    private void checkLink(String host, String target) throws IOException, InterruptedException {
        if ((isLinux(host) || host.equals(CrossCompile.WINDOWS)) && target.equals(CrossCompile.MAC)) {
            var windows = host.equals(CrossCompile.WINDOWS);
            var python = windows ? "python.exe" : "python3";
            var linker = windows ? "ld64.lld.exe" : "ld64.lld";
            try {
                run(python, "-I", "-c", "import sys; sys.exit(sys.version_info < (3, 10))");
            } catch (IOException failure) {
                throw new IOException("Put Python 3.10 or newer on PATH as " + python + ".", failure);
            }
            try {
                verifyDarwin(run(linker, "--version"), run(linker, "--help"));
            } catch (IOException failure) {
                throw new IOException(failure.getMessage() + ". Put the Darwin driver " + linker + " from "
                        + "https://github.com/llvm/llvm-project/releases on PATH.", failure);
            }
        } else if (isLinux(host) && isLinux(target)) {
            var arm = target.equals("linux-aarch64");
            var driver = host.equals(target) ? "cc" : LinuxTarget.of(target).driver;
            var packages = host.equals(target) ? "build-essential" : arm ? "gcc-aarch64-linux-gnu libc6-dev-arm64-cross"
                    : "gcc-x86-64-linux-gnu libc6-dev-amd64-cross";
            if (!host.equals(target)) {
                for (var tool : List.of("cp", "tar", "readelf")) {
                    try {
                        run(tool, "--version");
                    } catch (IOException failure) {
                        throw new IOException("Install coreutils, tar and binutils for " + tool, failure);
                    }
                }
                link(target, "Install the cross compiler, libc headers and target zlib. On Debian/Ubuntu install "
                        + packages + " and zlib1g-dev:" + (arm ? "arm64" : "amd64") + ".",
                        driver, "probe.c", "-o", "probe.exe", "-lz");
            } else {
                link(target, "Install the target compiler and libc headers. On Debian/Ubuntu run sudo apt install "
                        + packages, driver, "probe.c", "-o", "probe.exe");
            }
        } else if (host.equals(target) && host.equals("macos-aarch64")) {
            link(target, "Install Command Line Tools with xcode-select --install", "xcrun", "--sdk", "macosx",
                    "clang", "-arch", "arm64", "probe.c", "-o", "probe.exe");
        } else if (host.equals(target) && host.equals("windows-x64")) {
            link(target, "Use an x64 Developer Command Prompt with MSVC and Windows 11 SDK from "
                    + "https://visualstudio.microsoft.com/visual-cpp-build-tools/", "cl.exe", "/nologo", "probe.c");
        }
    }

    static void verifyDarwin(String version, String usage) throws IOException {
        var options = Pattern.compile("(?m)^\\h*(-\\S+)").matcher(usage).results().map(match -> match.group(1)).toList();
        var missing = DARWIN_OPTIONS.stream().filter(option -> !options.contains(option)).toList();
        if (!Pattern.compile("\\bLLD\\b").matcher(version).find() || !missing.isEmpty()) {
            throw new IOException("Expected LLVM Darwin linker, got " + firstLine(version) + ", missing " + missing);
        }
    }

    private void link(String target, String hint, String... command) throws IOException, InterruptedException {
        var binary = work.resolve("probe.exe");
        try {
            Files.deleteIfExists(binary);
            var headers = target.equals("windows-x64") ? "#include <windows.h>\n" : "";
            Files.writeString(work.resolve("probe.c"), headers + "#include <stdio.h>\nint main(void){return puts(\"ok\") < 0;}\n");
            run(command);
            try (var input = Files.newInputStream(binary)) {
                if (!matches(target, input.readNBytes(4096))) {
                    throw new IOException("Expected a " + target + " executable");
                }
            }
        } catch (IOException failure) {
            throw new IOException(command[0] + " on PATH: " + failure.getMessage() + ". " + hint + ".", failure);
        }
    }

    static boolean matches(String target, byte[] header) {
        return matches(target, header, false);
    }

    static boolean matches(String target, byte[] header, boolean library) {
        if (header.length < 64) {
            return false;
        }
        var bytes = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        return switch (target) {
            case "linux-x64", "linux-aarch64" -> bytes.getInt(0) == 0x464c457f && bytes.get(4) == 2 && bytes.get(5) == 1
                    && (!library && bytes.getShort(16) == 2 || bytes.getShort(16) == 3)
                    && bytes.getShort(18) == (target.equals("linux-x64") ? 62 : 183);
            case "macos-aarch64" -> bytes.getInt(0) == 0xfeedfacf && bytes.getInt(4) == 0x0100000c
                    && bytes.getInt(12) == (library ? 6 : 2);
            case "windows-x64" -> {
                var pe = bytes.getInt(60);
                yield bytes.getShort(0) == 0x5a4d && pe >= 64 && pe <= header.length - 26
                        && bytes.getInt(pe) == 0x4550 && bytes.getShort(pe + 4) == (short) 0x8664
                        && ((bytes.getShort(pe + 22) & 0x2000) != 0) == library
                        && bytes.getShort(pe + 24) == 0x20b;
            }
            default -> false;
        };
    }

    String run(String... command) throws IOException, InterruptedException {
        return run(new ProcessBuilder(command).directory(work.toFile()), 30);
    }

    String run(ProcessBuilder builder, int timeout) throws IOException, InterruptedException {
        var command = builder.command().get(0);
        var log = work.resolve("output.log");
        builder.redirectErrorStream(true).redirectOutput(log.toFile());
        if (command.endsWith(".cmd")) {
            builder.command().addAll(0, List.of("cmd.exe", "/d", "/c"));
        }
        var process = builder.start();
        try {
            if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
                throw new IOException(command + " timed out");
            }
            try (var input = Files.newInputStream(log)) {
                var output = new String(input.readNBytes(256 * 1024), StandardCharsets.UTF_8);
                if (process.exitValue() != 0) {
                    throw new IOException("Exit " + process.exitValue() + " from " + command + ": " + diagnostic(output)
                            + (timeout > 30 ? ". See " + log : ""));
                }
                return output;
            }
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        }
    }

    // Clang's traces and Native Image's banner can precede the compiler's actual diagnostic.
    static String diagnostic(String output) {
        return output.lines().filter(line -> line.contains(": error:") || line.contains(": fatal error:")
                        || line.startsWith("Error: ") || line.startsWith("> "))
                .findFirst().map(LogRedaction::line).orElseGet(() -> firstLine(output));
    }

    private static String firstLine(String output) {
        return LogRedaction.line(output.lines().findFirst().orElse("no output"));
    }
}
