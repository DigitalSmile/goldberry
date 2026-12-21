package dev.goldberry.prototype;

import java.nio.file.Path;
import java.util.List;

/// Checks the link arguments and staged inputs from the kit root, without launching a Windows program.
final class WindowsCheckTest {
    public static void main(String[] args) throws Exception {
        var home = Path.of(args[0]);
        try (var input = WindowsCheckTest.class.getResourceAsStream("WindowsCheckTest.class")) {
            if (CounterJar.woven(input.readAllBytes())) throw new AssertionError("Accepted an unwoven class");
        }
        WindowsCheck.verify(home);
        var linker = Path.of("Host x64", "link.exe");
        var work = Path.of("build directory");
        for (var name : List.of("probe", "counter")) {
            var link = WindowsCheck.link(linker, home, name, work);
            if (!link.getFirst().equals(linker.toString())
                    || !link.containsAll(List.of(name + ".obj", "/subsystem:console", "/filealign:4096",
                            "/out:" + work.resolve(name + ".exe"), "/nodefaultlib:libcmt", "version.lib",
                            home.resolve("lib/static/windows-amd64/sunmscapi.lib").toString(), "ncrypt.lib", "crypt32.lib"))
                    || link.contains("winhttp.lib") != name.equals("probe")
                    || link.stream().anyMatch(arg -> arg.startsWith("/force"))) {
                throw new AssertionError(link);
            }
            var control = WindowsCheck.control(home, name);
            var source = name.equals("probe") ? "check.jar" : "windows-x64.jar";
            if (!control.get(control.indexOf("-o") + 1).equals(name + "-control")
                    || !control.contains(Path.of(source).toAbsolutePath().toString())
                    || !control.contains("-H:ConfigurationFileDirectories=" + Path.of(name).toAbsolutePath())
                    || control.contains("--module-path") != name.equals("counter")
                    || control.stream().anyMatch(arg -> arg.contains("patch-module") || arg.contains("CAPCache"))) {
                throw new AssertionError(control);
            }
        }
    }
}
