package dev.goldberry.gradle.application.guest.workspace;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.guest.library.DeclaredNativePlan;
import dev.goldberry.gradle.application.guest.library.NativeSource;

/// A private snapshot of explicitly selected files from one Gradle settings directory.
/// The caller must keep inputs stable during staging and review their contents for secrets.
public final class GuestWorkspace {
    private static final Pattern PRIVATE = Pattern.compile(
            "(?i)\\.(git|gradle|idea|kotlin|ssh|aws|gnupg|docker|netrc|npmrc|git-credentials)|\\.env(?:\\..*)?"
                    + "|local\\.properties|\\.?(?:secrets?|credentials)(?:\\.(?:json|properties|toml|ya?ml|xml|txt))?"
                    + "|id_(?:rsa|ed25519|ecdsa|dsa)"
                    + "|.*\\.(?:key|pem|jks|keystore|p12|pfx)");
    private static final Pattern CREDENTIAL = Pattern.compile("(?i)password|passwd|secret|token|(?:private|api)[._-]?key");
    private static final String WRAPPER = "gradle/wrapper/gradle-wrapper.properties";
    private final Set<Path> requested = new HashSet<>();
    private final Set<Path> parents = new HashSet<>();
    private final Set<Path> excluded = new HashSet<>();
    // Leave one entry for the job context added after staging.
    private int entries = 16383;
    private long remaining = 512L << 20;

    private GuestWorkspace() {}

    /// Select standard Gradle build files and project sources without copying the checkout or user home.
    public static List<String> conventional(Path root, List<File> projects, Path application,
            DeclaredNativePlan libraries, List<String> extras) throws IOException {
        var inputs = new LinkedHashSet<>(extras);
        inputs.add("gradlew");
        inputs.add("gradle/wrapper");
        for (var file : List.of("settings.gradle", "settings.gradle.kts", "gradle/libs.versions.toml",
                "gradle/verification-metadata.xml", "gradle/verification-keyring.keys", "gradle/verification-keyring.gpg")) {
            if (Files.exists(root.resolve(file), LinkOption.NOFOLLOW_LINKS)) {
                inputs.add(file);
            }
        }
        for (var project : projects) {
            var dir = project.toPath();
            if (!dir.startsWith(root)) {
                throw new IOException("Guest application projects must be under the settings directory.");
            }
            for (var name : List.of("build.gradle", "build.gradle.kts", "gradle.lockfile", "src")) {
                if (Files.exists(dir.resolve(name), LinkOption.NOFOLLOW_LINKS)) {
                    inputs.add(root.relativize(dir.resolve(name)).toString());
                }
            }
        }
        for (var variant : libraries.libraries().values()) {
            if (variant.source() instanceof NativeSource.Local local) {
                inputs.add(root.relativize(application.resolve(local.path())).toString());
            }
        }
        return List.copyOf(inputs);
    }

    /// Creates a new owner-only directory under a trusted parent. Inputs are relative
    /// to the settings directory. Outputs are absolute Gradle build directories.
    /// Discard the job directory on failure.
    public static void stage(Path root, Path destination, List<Path> outputs, List<String> inputs) throws IOException {
        var snapshot = new GuestWorkspace();
        if (inputs.isEmpty() || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Select the project files and Wrapper for the guest workspace.");
        }
        for (var name : inputs) {
            var input = relative(name);
            snapshot.requested.add(input);
            for (var parent = input.getParent(); parent != null; parent = parent.getParent()) {
                snapshot.parents.add(parent);
            }
        }
        var settings = root.toAbsolutePath().normalize();
        for (var output : outputs) {
            snapshot.excluded.add(output.toAbsolutePath().normalize());
        }
        if (snapshot.excluded.stream().anyMatch(settings::startsWith)) {
            throw new IOException("The guest workspace root must be outside Gradle build outputs.");
        }
        snapshot.excluded.add(destination.toAbsolutePath().normalize());
        var owner = PosixFilePermissions.fromString("rwx------");
        Files.createDirectory(destination, PosixFilePermissions.asFileAttribute(owner));
        snapshot.copy(settings, destination, Path.of(""), false);
        if (!snapshot.requested.isEmpty()) {
            throw new IOException("Missing or excluded guest input: " + snapshot.requested.iterator().next());
        }
        for (var required : List.of("gradlew", WRAPPER, "gradle/wrapper/gradle-wrapper.jar")) {
            if (!Files.isRegularFile(destination.resolve(required))) {
                throw new IOException("Missing guest Wrapper input: " + required);
            }
        }
        if (!Files.isExecutable(destination.resolve("gradlew"))) {
            throw new IOException("The guest Wrapper gradlew must be executable.");
        }
        if (!Files.isRegularFile(destination.resolve("settings.gradle"))
                && !Files.isRegularFile(destination.resolve("settings.gradle.kts"))) {
            throw new IOException("Include settings.gradle or settings.gradle.kts in the guest workspace.");
        }
    }

    private void copy(Path root, Path destination, Path directory, boolean subtree) throws IOException {
        try (var children = Files.newDirectoryStream(root.resolve(directory))) {
            for (var source : children) {
                var path = root.relativize(source);
                boolean selected = requested.contains(path);
                if (!subtree && !selected && !parents.contains(path)) {
                    continue;
                }
                var name = source.getFileName().toString();
                if (excluded.contains(source) || PRIVATE.matcher(name).matches()
                        || !selected && name.equals("gradle.properties")
                        || path.startsWith("goldberry-guest.properties") || path.startsWith("goldberry-guest-result")
                        || path.startsWith("goldberry-guest.init.gradle") || path.startsWith("goldberry-guest-maven")) {
                    continue;
                }
                if (--entries < 0 || !relative(path.toString()).equals(path)) {
                    throw new IOException("Too many or unrepresentable guest workspace entries.");
                }
                requested.remove(path);
                var target = destination.resolve(path);
                if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
                    Files.createDirectory(target);
                    copy(root, destination, path, subtree || selected);
                } else if (selected || subtree) {
                    copyFile(source, target, path);
                }
            }
        }
    }

    private void copyFile(Path source, Path target, Path path) throws IOException {
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)
                || (int) Files.getAttribute(source, "unix:nlink", LinkOption.NOFOLLOW_LINKS) != 1) {
            throw new IOException("Unsupported guest workspace link or special file: " + path);
        }
        long size = Files.size(source);
        if (size > remaining) {
            throw new IOException("Guest workspace exceeds 512 MiB at " + path);
        }
        remaining -= size;
        try (var in = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS)) {
            if (ArchiveFiles.copyAtMost(in, target, size) != size || in.read() != -1) {
                throw new IOException("Guest input changed during staging: " + path);
            }
        }
        var mode = Files.isExecutable(source) ? "rwx------" : "rw-------";
        Files.setPosixFilePermissions(target, PosixFilePermissions.fromString(mode));
        if (path.toString().equals(WRAPPER) || path.getFileName().toString().equals("gradle.properties")) {
            checkProperties(target, path.toString().equals(WRAPPER));
        }
    }

    private static void checkProperties(Path path, boolean wrapper) throws IOException {
        var properties = new Properties();
        try (var input = Files.newInputStream(path)) {
            properties.load(input);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid " + path.getFileName());
        }
        var url = properties.getProperty("distributionUrl", "");
        if (wrapper && (url.isBlank() || !properties.getProperty("distributionSha256Sum", "").matches("[0-9a-fA-F]{64}"))) {
            throw new IOException("A guest build requires distributionUrl and distributionSha256Sum in " + path.getFileName());
        }
        if (url.contains("@") || url.contains("?")
                || properties.stringPropertyNames().stream().anyMatch(key -> CREDENTIAL.matcher(key).find())) {
            throw new IOException("Remove credentials from guest input " + path.getFileName());
        }
    }

    /// A normalized relative path representable on the Linux worker channel.
    public static Path relative(String name) throws IOException {
        try {
            var path = Path.of(name);
            if (!name.isBlank() && !path.isAbsolute() && path.toString().equals(name)
                    && path.normalize().equals(path) && !path.startsWith("..")
                    && name.length() <= 4096 && path.getNameCount() <= 64
                    && !name.contains("\\") && !name.contains(":") && name.chars().noneMatch(Character::isISOControl)) {
                return path;
            }
        } catch (InvalidPathException invalid) {
            throw new IOException("Invalid guest input path.", invalid);
        }
        throw new IOException("Expected a safe, relative guest workspace path.");
    }
}
