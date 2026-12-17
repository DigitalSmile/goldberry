package dev.goldberry.platform;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.regex.Pattern;

/// Resolves a logical native library name in the running application's staged distribution.
/// A JVM launcher supplies an absolute `goldberry.native.root` system property. A native image
/// uses the directory of its executable, so the distribution can move as a unit.
///
/// ```java
/// var entry = GoldberryNativeLibraries.path("codec");
/// var symbols = SymbolLookup.libraryLookup(entry, arena);
/// ```
///
/// The caller owns the lookup and its arena. Resolution reads the descriptor and checks
/// files on the calling thread each time. It neither opens libraries nor changes the loader's
/// search path.
///
/// Read more: [Native image](https://goldberry.dev/docs/native.html).
public final class GoldberryNativeLibraries {
    private static final String DESCRIPTOR = "goldberry-native-libraries.tsv";
    private static final Pattern UNSAFE = Pattern.compile("[<>:\"/\\\\|?*\\p{Cntrl}]|[ .]$");
    private static final Pattern DEVICE =
            Pattern.compile("(?i)^(?:con|prn|aux|nul|conin\\$|conout\\$|com[1-9¹²³]|lpt[1-9¹²³]) *(?:\\.|$)");

    private GoldberryNativeLibraries() {}

    /// Returns the absolute entry path for `name` on this operating system and architecture.
    ///
    /// @throws IOException if the root, descriptor or target is invalid, the name is unknown
    ///     or a required file is missing or escapes the distribution
    public static Path path(String name) throws IOException {
        checkSegment(name);
        var root = root().toRealPath();
        var descriptor = root.resolve(DESCRIPTOR);
        if (!Files.isRegularFile(descriptor, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Missing native library descriptor " + descriptor);
        }
        var selected = select(descriptor, name);
        for (int i = 1; i < selected.length; i++) {
            var file = root.resolve(selected[i]);
            var real = file.toRealPath();
            if (!real.startsWith(root)
                    || real.equals(descriptor)
                    || !Files.isRegularFile(real)
                    || (i == 1 && Files.size(real) == 0)) {
                throw new IOException("Invalid file for native library '" + name + "': " + file);
            }
        }
        return root.resolve(selected[1]);
    }

    private static String[] select(Path descriptor, String name) throws IOException {
        var target = target(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
        var names = new HashSet<String>();
        String[] selected = null;
        try (var reader = Files.newBufferedReader(descriptor)) {
            if (!("goldberry-native-libraries\t1\t" + target).equals(reader.readLine())) {
                throw new IOException(
                        "Expected a version 1 native library descriptor for " + target + " at " + descriptor);
            }
            for (String line; (line = reader.readLine()) != null; ) {
                var fields = line.split("\t", -1);
                checkSegment(fields[0]);
                if (fields.length < 2 || !names.add(fields[0])) {
                    throw new IOException("Invalid or duplicate native library '" + fields[0] + "' in " + descriptor);
                }
                for (int i = 1; i < fields.length; i++) {
                    for (var part : fields[i].split("/", -1)) {
                        checkSegment(part);
                    }
                }
                if (name.equals(fields[0])) {
                    selected = fields;
                }
            }
        }
        if (selected == null) {
            throw new IOException("Unknown native library '" + name + "' in " + descriptor);
        }
        return selected;
    }

    private static void checkSegment(String part) throws IOException {
        if (part.isBlank()
                || UNSAFE.matcher(part).find()
                || DEVICE.matcher(part).find()) {
            throw new IOException("Invalid native library name or path component '" + part + "'");
        }
    }

    private static Path root() throws IOException {
        if ("runtime".equals(System.getProperty("org.graalvm.nativeimage.imagecode"))) {
            return ProcessHandle.current()
                    .info()
                    .command()
                    .map(Path::of)
                    .filter(Path::isAbsolute)
                    .map(Path::getParent)
                    .orElseThrow(() -> new IOException("Cannot locate the executable for native libraries"));
        }
        try {
            var root = Path.of(System.getProperty("goldberry.native.root", ""));
            if (root.isAbsolute()) {
                return root;
            }
        } catch (InvalidPathException e) {
            throw new IOException("Invalid goldberry.native.root", e);
        }
        throw new IOException("Set goldberry.native.root to the absolute native library staging directory");
    }

    static String target(String osName, String osArch) throws IOException {
        var os = osName.toLowerCase(Locale.ROOT);
        var arch = switch (osArch.toLowerCase(Locale.ROOT)) {
            case "amd64", "x86_64", "x64" -> "x64";
            case "aarch64", "arm64" -> "arm64";
            default -> throw new IOException("Unsupported native library architecture " + osArch);
        };
        if (os.contains("linux")) {
            return "linux-" + arch;
        }
        if (os.contains("windows") && arch.equals("x64")) {
            return "windows-x64";
        }
        if ((os.contains("mac") || os.contains("darwin")) && arch.equals("arm64")) {
            return "macos-arm64";
        }
        throw new IOException("Unsupported native library target " + osName + " " + osArch);
    }
}
