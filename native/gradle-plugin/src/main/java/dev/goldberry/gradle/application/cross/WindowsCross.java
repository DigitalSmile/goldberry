package dev.goldberry.gradle.application.cross;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

import groovy.json.JsonSlurper;
import org.gradle.api.logging.Logging;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Builds checked AMD64 COFF on a private host JDK and links a Windows console executable with LLD.
final class WindowsCross {
    private static final String PREFIX = "graalvm-community-25.6.5.1+2.1/";
    private static final String STATIC = "lib/static/windows-amd64/";
    private static final String SUPPORT = "lib/svm/clibraries/windows-amd64/";
    // Applications using the management beans need the target JDK's JNI archives and PSAPI.
    private static final List<String> LIBRARIES = List.of("java", "net", "nio", "extnet", "zip", "prefs", "sunmscapi",
            "management", "management_ext");
    private static final List<String> IMPORTS = List.of("kernel32.Lib", "AdvAPI32.Lib", "WS2_32.Lib", "Secur32.Lib",
            "iphlpapi.lib", "UserEnv.Lib", "MsWSock.Lib", "Version.Lib", "ncrypt.lib", "Crypt32.Lib", "winhttp.lib",
            "psapi.lib");
    private static final String METADATA = "-H:ConfigurationFileDirectories=";

    private WindowsCross() {}

    static void checkLibraries(Path crt, Path sdk) throws IOException {
        if (crt == null || sdk == null) {
            throw new IOException("Set -Pgoldberry.windowsCrt=<CRT VSIX> and -Pgoldberry.windowsSdk=<SDK NuGet package>.");
        }
        if (!Files.isRegularFile(crt)
                || !ArchiveFiles.sha256(crt).equals("9135b03c0df53c7a0aa9bef7230a1c2ff4263a0ee7baa7e419d034f484f6bb56")) {
            throw new IOException("Expected Microsoft.VC.14.44.17.14.CRT.x64.Store.base.vsix at " + crt);
        }
        if (!Files.isRegularFile(sdk)
                || !ArchiveFiles.sha256(sdk).equals("52bd17c63d3b6d268f385c358f34d0eb595b9c1deb3273855abd2ec5c095d132")) {
            throw new IOException("Expected Microsoft.Windows.SDK.CPP.x64 10.0.26100.9457 NuGet package at " + sdk);
        }
    }

    static void build(Path home, Path archive, Path abi, Path work, File projectDir, List<String> args,
            Path output, Path crt, Path sdk) throws IOException, InterruptedException {
        checkLibraries(crt, sdk);
        var commands = new HostChecks(work);
        var jdk = work.resolve("host");
        var target = work.resolve("target");
        var libs = Files.createDirectory(work.resolve("imports"));
        extractImports(crt, sdk, libs);
        extractJdk(archive, target);
        commands.run("cp", "-a", home.toRealPath().toString(), jdk.toString());
        var provider = patch(commands, jdk, target);
        var queries = Files.createDirectory(work.resolve("queries"));
        var cache = work.resolve("cache");
        var temp = Files.createDirectory(work.resolve("temp"));
        var image = options(work, args, provider);
        var query = compile(commands, projectDir, image,
                "-H:+ExitAfterQueryCodeGeneration", "-H:QueryCodeDir=" + queries);
        if (!query.contains("Exiting image generation because of -H:+ExitAfterQueryCodeGeneration")) {
            throw new IOException("Native Image did not confirm query generation for windows-x64");
        }
        WindowsMeasurements.verify(abi, queries, jdk, target, cache);
        var logger = Logging.getLogger(WindowsCross.class);
        logger.lifecycle("Compiling Windows x64 object. Native Image log at {}", work.resolve("output.log"));
        compile(commands, projectDir, image, "-H:+UseCAPCache", "-H:CAPCacheDir=" + cache,
                "-H:-QueryIfNotInCAPCache", "-H:+GenerateEmbeddedResourcesFile",
                "-H:+ExitAfterRelocatableImageWrite", "-H:TempDirectory=" + temp);
        var log = Files.move(work.resolve("output.log"), work.resolve("compile.log"));
        try (var lines = Files.lines(log)) {
            var foreign = Pattern.compile("[1-9][0-9]* downcalls and [1-9][0-9]* upcalls registered");
            if (lines.noneMatch(foreign.asPredicate())) throw new IOException("Missing Windows foreign call metadata");
        }
        verifyResources(args, work.resolve("embedded-resources.json"));
        var object = object(temp);
        var java = jdk.resolve("bin/java").toString();
        commands.run(java, "-cp", "builder", "dev.goldberry.prototype.WindowsObject", object.toString(), target.toString());
        var exe = work.resolve("application.exe");
        logger.lifecycle("Linking Windows x64 executable and checking PE imports and unwind records");
        commands.run(link(object, target, libs, exe).toArray(String[]::new));
        commands.run(java, "-cp", "builder", "dev.goldberry.prototype.WindowsImage", exe.toString());
        Files.move(exe, output);
    }

    private static void extractJdk(Path archive, Path target) throws IOException {
        try (var zip = new ZipFile(archive.toFile())) {
            var paths = new ArrayList<>(CapMeasurements.JDK_FILES);
            paths.addAll(List.of("jmods/jdk.crypto.mscapi.jmod", "conf/security/java.security",
                    SUPPORT + "jvm.lib", SUPPORT + "jvm.lib.symbols", SUPPORT + "libchelper.lib"));
            for (var name : LIBRARIES) {
                paths.add(STATIC + name + ".lib");
                paths.add(STATIC + name + ".lib.symbols");
            }
            for (var path : paths) extract(zip, PREFIX + path, target.resolve(path));
        }
    }

    static void extractImports(Path crt, Path sdk, Path libs) throws IOException {
        try (var zip = new ZipFile(crt.toFile())) {
            for (var name : List.of("msvcrt.lib", "msvcprt.lib", "vcruntime.lib", "oldnames.lib")) {
                extract(zip, "Contents/VC/Tools/MSVC/14.44.35207/lib/x64/" + name, libs.resolve(name));
            }
        }
        importAlias(libs.resolve("msvcrt.lib"), libs.resolve("MSVCRT.lib"));
        importAlias(libs.resolve("oldnames.lib"), libs.resolve("OLDNAMES.lib"));
        try (var zip = new ZipFile(sdk.toFile())) {
            extract(zip, "c/ucrt/x64/ucrt.lib", libs.resolve("ucrt.lib"));
            for (var name : IMPORTS) extract(zip, "c/um/x64/" + name, libs.resolve(name.toLowerCase(Locale.ROOT)));
            extract(zip, "c/um/x64/User32.Lib", libs.resolve("user32.lib"));
            extract(zip, "c/um/x64/Uuid.Lib", libs.resolve("uuid.lib"));
        }
    }

    /// MSVC default libraries use both spellings. A case-insensitive volume already provides the alias.
    static void importAlias(Path library, Path alias) throws IOException {
        if (Files.notExists(alias, LinkOption.NOFOLLOW_LINKS)) {
            Files.createLink(alias, library);
        } else if (!Files.isRegularFile(alias, LinkOption.NOFOLLOW_LINKS) || !Files.isSameFile(alias, library)) {
            throw new IOException("Conflicting Windows import library " + alias);
        }
    }

    private static void extract(ZipFile zip, String name, Path destination) throws IOException {
        var entry = zip.getEntry(name);
        if (entry == null || entry.isDirectory()) throw new IOException("Missing Windows input " + name);
        Files.createDirectories(destination.getParent());
        try (var stream = zip.getInputStream(entry)) {
            Files.copy(stream, destination);
        }
    }

    private static List<String> patch(HostChecks commands, Path jdk, Path target) throws IOException, InterruptedException {
        var work = commands.work();
        var provider = jdk.resolve("lib/svm/builder/jdk.crypto.mscapi.jar");
        if (!provider.getParent().toRealPath().startsWith(jdk.toRealPath()) || Files.exists(provider, LinkOption.NOFOLLOW_LINKS)
                || !jdk.resolve("lib/svm/clibraries").toRealPath().startsWith(jdk.toRealPath())
                || Files.isSymbolicLink(jdk.resolve(SUPPORT))) {
            throw new IOException("Expected a private unmodified Native Image builder");
        }
        // The Linux driver scans this directory even when stopping at a Windows object.
        Files.createDirectories(jdk.resolve(SUPPORT + "glibc"));
        for (var name : List.of("UnixBuilder", "WindowsBuilder", "WindowsBuilderTest", "WindowsProviders",
                "WindowsFeature", "WindowsObject", "WindowsImage")) {
            try (var source = WindowsCross.class.getResourceAsStream(name + ".java")) {
                if (source == null) throw new IOException("Missing builder source " + name);
                Files.copy(source, work.resolve(name + ".java"));
            }
        }
        var bin = jdk.resolve("bin");
        commands.run(bin.resolve("javac").toString(), "-d", "builder", "UnixBuilder.java", "WindowsBuilder.java",
                "WindowsBuilderTest.java", "WindowsObject.java", "WindowsImage.java");
        commands.run(bin.resolve("javac").toString(), "--add-modules", "org.graalvm.nativeimage",
                "-d", "substitutions", "WindowsProviders.java", "WindowsFeature.java");
        commands.run(bin.resolve("jmod").toString(), "extract", "--dir", "patch/mscapi",
                target.resolve("jmods/jdk.crypto.mscapi.jmod").toString());
        commands.run(bin.resolve("java").toString(), "-cp", "builder", "dev.goldberry.prototype.WindowsBuilder",
                "patch", target.toString());
        commands.run(bin.resolve("jar").toString(), "--create", "--file", provider.toString(), "-C", "patch/mscapi/classes", ".");
        var properties = work.resolve("patch/providers.properties");
        Files.write(properties, Files.readAllLines(target.resolve("conf/security/java.security")).stream()
                .filter(line -> line.matches("security\\.provider\\.[0-9]+=.*")).toList());
        var flags = new ArrayList<>(List.of("--add-modules=jdk.crypto.mscapi", "-Djava.security.properties=" + properties));
        for (var pkg : List.of("jdk.internal.util", "sun.security.util", "sun.security.internal.spec", "sun.security.rsa")) {
            flags.add("--add-exports=java.base/" + pkg + "=jdk.crypto.mscapi");
        }
        for (var module : List.of("java.base", "java.prefs", "jdk.net")) {
            flags.add("--patch-module=" + module + "=" + work.resolve("patch/" + module));
        }
        var verify = new ArrayList<>(List.of(bin.resolve("java").toString(), "-Xverify:all", "--module-path", provider.toString()));
        verify.addAll(flags);
        verify.addAll(List.of("-cp", "builder", "dev.goldberry.prototype.WindowsBuilderTest", "patch/objectfile"));
        commands.run(verify.toArray(String[]::new));
        return flags;
    }

    static List<String> options(Path work, List<String> args, List<String> provider) {
        var target = work.resolve("target");
        var image = new ArrayList<>(List.of(work.resolve("host/bin/native-image").toString(),
                "--target=windows-amd64", "-J-Dsvm.targetArch=amd64", "-march=compatibility",
                "-J-Dgoldberry.windows.security=" + target.resolve("conf/security/java.security"),
                "--future-defaults=run-time-initialize-file-system-providers",
                // The Mac implementation caches a local network interface during class initialization.
                "--initialize-at-run-time=java.net.DefaultInterface",
                "--initialize-at-run-time=sun.nio.ch.WEPoll,sun.nio.ch.PipeImpl,sun.nio.ch.UnixDomainSockets",
                "-J--add-opens=java.base/jdk.internal.module=ALL-UNNAMED",
                "-J--add-exports=java.base/jdk.internal.foreign.abi.x64.windows=org.graalvm.nativeimage.foreign",
                "--features=dev.goldberry.prototype.windows.WindowsFeature",
                "-J--patch-module=org.graalvm.nativeimage.objectfile=" + work.resolve("patch/objectfile"),
                "-J--patch-module=org.graalvm.nativeimage.foreign=" + work.resolve("patch/foreign")));
        provider.forEach(option -> image.add("-J" + option));
        image.addAll(args);
        var cp = image.indexOf("-cp");
        image.set(cp + 1, image.get(cp + 1) + File.pathSeparator + work.resolve("substitutions"));
        image.addAll(List.of("-o", work.resolve("application").toString(), "-H:+UnlockExperimentalVMOptions",
                "-H:CLibraryPath=" + target.resolve(STATIC) + "," + target.resolve(SUPPORT)));
        return image;
    }

    private static String compile(HostChecks commands, File project, List<String> image, String... options)
            throws IOException, InterruptedException {
        var command = new ArrayList<>(image);
        command.addAll(List.of(options));
        command.add("-H:-UnlockExperimentalVMOptions");
        var process = new ProcessBuilder(command).directory(project);
        var home = commands.work().resolve("host").toString();
        process.environment().put("JAVA_HOME", home);
        process.environment().put("GRAALVM_HOME", home);
        return commands.run(process, 1800);
    }

    static void verifyResources(List<String> args, Path report) throws IOException {
        var metadata = args.stream().filter(arg -> arg.startsWith(METADATA)).reduce((a, b) -> b)
                .orElseThrow(() -> new IOException("Missing application resource metadata"));
        var file = Path.of(metadata.substring(METADATA.length()), "reachability-metadata.json");
        var embedded = new HashSet<String>();
        if (!(new JsonSlurper().parse(Files.readAllBytes(report)) instanceof List<?> rows)
                || !(Toolchain.json(Files.readAllBytes(file)).get("resources") instanceof List<?> resources)) {
            throw new IOException("Invalid native resource report");
        }
        for (var row : rows) {
            if (row instanceof Map<?, ?> entry && !Boolean.TRUE.equals(entry.get("is_missing"))
                    && entry.get("entries") instanceof List<?> entries && !entries.isEmpty()) {
                embedded.add(Toolchain.field(entry, "name"));
            }
        }
        for (var item : resources) {
            if (!(item instanceof Map<?, ?> entry)) throw new IOException("Invalid application resource");
            var name = Toolchain.field(entry, "glob");
            if ((name.endsWith(".dll") || name.endsWith(".kdl") || name.endsWith(".css"))
                    && !name.contains("*") && !name.contains("?") && !embedded.contains(name)) {
                throw new IOException("Missing embedded Windows resource " + name);
            }
        }
    }

    static Path object(Path temp) throws IOException {
        try (var directories = Files.newDirectoryStream(temp, "SVM-*")) {
            var iterator = directories.iterator();
            if (!iterator.hasNext()) throw new IOException("Missing Windows object directory");
            var object = iterator.next().resolve("application.obj");
            if (iterator.hasNext() || !Files.isRegularFile(object, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Expected one Windows application.obj");
            }
            return object;
        }
    }

    static List<String> link(Path object, Path target, Path libs, Path exe) {
        var command = new ArrayList<>(List.of("lld-link", "/machine:x64", "/subsystem:console", "/incremental:no",
                "/filealign:4096", "/timestamp:0", "/nodefaultlib:libcmt", "/nodefaultlib:LIBCMT",
                "/libpath:" + libs, "/out:" + exe, object.toString(), target.resolve(SUPPORT + "jvm.lib").toString(),
                target.resolve(SUPPORT + "libchelper.lib").toString()));
        for (var name : LIBRARIES) command.add(target.resolve(STATIC + name + ".lib").toString());
        command.add("msvcrt.lib");
        for (var name : IMPORTS) command.add(name.toLowerCase(Locale.ROOT));
        return command;
    }
}
