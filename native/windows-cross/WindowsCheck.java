package dev.goldberry.prototype;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/// Runs the Linux-generated objects and native controls from the same input kit in an x64 Developer Prompt.
final class WindowsCheck {
    private static final String RELEASE = "563eb5cf05cb91b044715e2039ef946ae0e0928cf640cab6cb5cc7299a0a8ee5";

    public static void main(String[] args) throws Exception {
        var jdk = Path.of(System.getProperty("java.home"));
        var vc = System.getenv("VCToolsInstallDir");
        if (!System.getProperty("os.name").startsWith("Windows") || vc == null || System.getenv("WindowsSdkDir") == null) {
            throw new IOException("Run from an x64 Visual Studio Developer Command Prompt with the Windows SDK.");
        }
        var linker = Path.of(vc, "bin/Hostx64/x64/link.exe");
        if (!Files.isRegularFile(linker)) throw new IOException("Missing x64 MSVC linker " + linker);
        System.out.println(System.getProperty("os.name") + " " + System.getProperty("os.version")
                + ", MSVC " + vc + ", SDK " + System.getenv("WindowsSDKVersion"));
        verify(jdk);
        var work = Files.createTempDirectory(Path.of(".").toAbsolutePath().normalize(), "windows-check-");
        var moved = Files.createDirectory(work.resolve("relocated З"));
        System.out.println("Reports in " + work);
        for (var name : List.of("probe", "counter")) {
            run(control(jdk, name), work.resolve(name + "-control-build.log"), 1800, work);
            run(link(linker, jdk, name, work), work.resolve(name + "-link.log"), 120, Path.of("."));
            for (var label : List.of(name + "-control", name)) {
                var exe = Files.move(work.resolve(label + ".exe"), moved.resolve(label + ".exe"));
                var report = WindowsImage.inspect(Files.readAllBytes(exe));
                var details = sha256(exe) + "  " + label + ".exe\n" + report;
                Files.writeString(work.resolve(label + ".txt"), details);
                System.out.println(details);
                var command = new ArrayList<>(List.of(exe.toString()));
                if (name.equals("counter")) command.add("--smoke");
                var log = work.resolve(label + "-smoke.log");
                run(command, log, 120, moved);
                String marker = name.equals("probe") ? "Windows x64 probe passed" : "Goldberry counter smoke passed";
                if (Files.readAllLines(log).stream().noneMatch(marker::equals)) {
                    throw new IOException("Missing success message in " + log);
                }
            }
        }
        System.out.println("Both Windows controls and both relocated cross-builds passed");
    }

    static void verify(Path jdk) throws Exception {
        if (!sha256(jdk.resolve("release")).equals(RELEASE)) throw new IOException("Expected Windows x64 CE 25i6");
        CounterJar.check(Path.of("modules/hello.jar"));
        for (var name : List.of("probe", "counter")) {
            var object = Path.of(name + ".obj");
            if (!Files.readString(Path.of(name + ".obj.sha256")).strip().equals(sha256(object) + "  " + object)) {
                throw new IOException("Object digest mismatch for " + object);
            }
            WindowsObject.main(new String[]{object.toString(), jdk.toString()});
        }
    }

    static List<String> link(Path linker, Path jdk, String name, Path work) {
        var command = new ArrayList<>(List.of(linker.toString(), "/machine:x64", "/subsystem:console",
                "/incremental:no", "/nodefaultlib:libcmt", "/filealign:4096", "/out:" + work.resolve(name + ".exe"),
                "/implib:" + work.resolve(name + ".lib"), name + ".obj"));
        for (var lib : List.of("jvm", "libchelper")) {
            command.add(jdk.resolve("lib/svm/clibraries/windows-amd64/" + lib + ".lib").toString());
        }
        for (var lib : List.of("java", "net", "nio", "extnet", "zip", "prefs", "sunmscapi")) {
            command.add(jdk.resolve("lib/static/windows-amd64/" + lib + ".lib").toString());
        }
        command.addAll(List.of("msvcrt.lib", "kernel32.lib", "advapi32.lib", "ws2_32.lib", "secur32.lib",
                "iphlpapi.lib", "userenv.lib", "mswsock.lib", "version.lib", "ncrypt.lib", "crypt32.lib"));
        if (name.equals("probe")) command.add("winhttp.lib");
        return command;
    }

    // Wine reports writable bind mounts as read-only to the driver's explicit output path check.
    static List<String> control(Path jdk, String name) throws IOException {
        var kit = Path.of("").toAbsolutePath();
        var args = new ArrayList<>(List.of(jdk.resolve("lib/svm/bin/native-image.exe").toString(),
                "-Ob", "-march=compatibility", "--verbose", "-o", name + "-control",
                "-H:+UnlockExperimentalVMOptions", "-H:ConfigurationFileDirectories=" + kit.resolve(name),
                "-H:-UnlockExperimentalVMOptions"));
        if (name.equals("probe")) {
            args.addAll(List.of("--enable-native-access=ALL-UNNAMED", "-cp", kit.resolve("check.jar").toString(),
                    "dev.goldberry.prototype.windows.probe.WindowsProbe"));
        } else {
            try (var jars = Files.list(kit.resolve("modules"))) {
                var modules = jars.filter(p -> p.toString().endsWith(".jar")).sorted().map(Path::toString)
                        .collect(Collectors.joining(File.pathSeparator));
                args.addAll(List.of("--enable-native-access=dev.goldberry.natives", "-cp", kit.resolve("windows-x64.jar").toString(),
                        "--module-path", modules, "--module", "com.example.hello/com.example.hello.Hello"));
            }
        }
        return args;
    }

    private static String sha256(Path file) throws IOException, NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }

    private static void run(List<String> command, Path log, int seconds, Path directory)
            throws IOException, InterruptedException {
        System.out.println(command + " -> " + log);
        var process = new ProcessBuilder(command).directory(directory.toFile())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        if (!process.waitFor(seconds, TimeUnit.SECONDS)) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            throw new IOException("Timed out, see " + log);
        }
        if (process.exitValue() != 0) throw new IOException("Exit " + process.exitValue() + ", see " + log);
    }
}
