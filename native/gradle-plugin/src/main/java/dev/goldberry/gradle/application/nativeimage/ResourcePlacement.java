package dev.goldberry.gradle.application.nativeimage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.regex.Pattern;

/// Splits the woven application into the image input and its external resources.
final class ResourcePlacement {
    private ResourcePlacement() {}

    static List<String> stage(Path woven, Path filtered, Path resources, List<String> nativeResources,
            List<String> external) throws IOException {
        var move = selected(nativeResources).and(matches(external));
        var moved = new ArrayList<String>();
        var order = Comparator.comparing((JarEntry entry) -> !entry.getName().equals(JarFile.MANIFEST_NAME))
                .thenComparing(JarEntry::getName);
        try (var input = new JarFile(woven.toFile());
                var output = new JarOutputStream(Files.newOutputStream(filtered, StandardOpenOption.CREATE_NEW))) {
            for (var entry : input.stream().sorted(order).toList()) {
                var name = entry.getName();
                checkPath(entry.isDirectory() ? name.substring(0, name.length() - 1) : name);
                try (var contents = input.getInputStream(entry)) {
                    if (!entry.isDirectory() && !name.startsWith("META-INF/") && move.test(name)) {
                        Files.copy(contents, destination(resources, name));
                        moved.add(name);
                    } else {
                        // Reweaving timestamps must not trigger a relink for an external-only edit.
                        var copy = new JarEntry(name);
                        copy.setTimeLocal(LocalDateTime.of(2000, 1, 1, 0, 0));
                        output.putNextEntry(copy);
                        contents.transferTo(output);
                        output.closeEntry();
                    }
                }
            }
        }
        return List.copyOf(moved);
    }

    private static void checkPath(String name) throws IOException {
        if (name.contains("\\") || name.contains(":") || name.chars().anyMatch(Character::isISOControl)
                || Arrays.stream(name.split("/", -1))
                        .anyMatch(part -> part.isEmpty() || part.equals(".") || part.equals(".."))) {
            throw new IOException("Unsafe application resource path: " + name.replaceAll("\\p{Cc}", "?"));
        }
    }

    private static Path destination(Path root, String name) throws IOException {
        var path = root;
        for (var part : name.split("/")) {
            if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                Files.createDirectory(path);
            }
            path = path.resolve(part);
        }
        return path;
    }

    static Predicate<String> selected(List<String> nativeResources) {
        var extra = matches(nativeResources);
        return name -> !name.endsWith(".class")
                && (name.endsWith(".css") || name.endsWith(".kdl") || extra.test(name));
    }

    static Predicate<String> matches(List<String> globs) {
        var patterns = globs.stream().map(ResourcePlacement::glob).toList();
        return name -> patterns.stream().anyMatch(pattern -> pattern.matcher(name).matches());
    }

    // Jar paths always use '/', and a recursive wildcard may match zero directories.
    private static Pattern glob(String glob) {
        if (glob.isEmpty() || glob.contains("//") || glob.contains("***") || glob.contains("**/**")) {
            throw new IllegalArgumentException("Invalid native resource glob: " + glob);
        }
        var regex = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            boolean level = i == 0 || glob.charAt(i - 1) == '/';
            if (level && glob.startsWith("**/", i)) {
                regex.append("(?:.*/)?");
                i += 2;
            } else if (level && i + 2 == glob.length() && glob.endsWith("**")) {
                regex.append(".*");
                i++;
            } else if (c == '*') {
                regex.append("[^/]*");
            } else {
                if (c == '\\' && i + 1 < glob.length() && "*?[]{}".indexOf(glob.charAt(i + 1)) >= 0) {
                    c = glob.charAt(++i);
                } else if ("\\?[]{}".indexOf(c) >= 0) {
                    throw new IllegalArgumentException("Invalid native resource glob: " + glob);
                }
                regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return Pattern.compile(regex.toString());
    }
}
