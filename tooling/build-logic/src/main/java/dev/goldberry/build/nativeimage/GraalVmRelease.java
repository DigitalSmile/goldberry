package dev.goldberry.build.nativeimage;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/// A GraalVM release, as its `release` file names it in `GRAALVM_VERSION`.
///
/// GraalVM 25.6.5.1 is based on JDK 25.0.5.1. A Java version alone cannot
/// identify the Native Image compiler. [#CI_VERSION] records the release
/// Showcase CI installs, and `:example:nativeImage` warns when a local
/// compiler uses a different feature line.
///
/// @param components the dotted numbers, at least a major and a minor
public record GraalVmRelease(List<Integer> components) {

    /// The release the Showcase workflow passes to `setup-graalvm`.
    public static final String CI_VERSION = "25.6.5.1";

    private static final Pattern VERSION = Pattern.compile("\\d+(?:\\.\\d+)+");

    private static final Pattern RELEASE_FILE_ENTRY =
            Pattern.compile("(?m)^GRAALVM_VERSION=\"?(\\d+(?:\\.\\d+)+)\"?\\s*$");

    /// The feature line of the pinned CI release.
    public static final String CI_LINE = parse(CI_VERSION).line();

    public GraalVmRelease {
        components = List.copyOf(components);
        if (components.size() < 2) {
            throw new IllegalArgumentException("a GraalVM version has at least a major and a minor: " + components);
        }
    }

    /**
     * Reads {@code 25.3.4.1}.
     *
     * @throws IllegalArgumentException if the text lacks dotted integer components
     */
    public static GraalVmRelease parse(String text) {
        var stripped = text.strip();
        if (!VERSION.matcher(stripped).matches()) {
            throw new IllegalArgumentException("'" + text + "' is not a GraalVM version such as 25.3.4.1");
        }
        return parseComponents(stripped).orElseThrow(() -> new IllegalArgumentException(
                "'" + text + "' has a GraalVM version component outside the integer range"));
    }

    /**
     * The release a GraalVM home's {@code release} file declares, or empty if
     * its version entry is missing or invalid.
     */
    public static Optional<GraalVmRelease> fromReleaseFile(String releaseFile) {
        return RELEASE_FILE_ENTRY.matcher(releaseFile).results()
                .findFirst()
                .flatMap(match -> parseComponents(match.group(1)));
    }

    private static Optional<GraalVmRelease> parseComponents(String dotted) {
        var components = new ArrayList<Integer>();
        for (var component : dotted.split("\\.")) {
            try {
                components.add(Integer.parseInt(component));
            } catch (NumberFormatException _) {
                return Optional.empty();
            }
        }
        return Optional.of(new GraalVmRelease(components));
    }

    /// The feature line, such as `25.6` for `25.6.5.1`.
    public String line() {
        return components.get(0) + "." + components.get(1);
    }

    /** Whether this is the line CI builds with. */
    public boolean isCiLine() {
        return line().equals(CI_LINE);
    }

    /**
     * What to tell someone building an image on this release, if anything: nothing
     * on the CI line, a warning naming both lines off it.
     */
    public Optional<String> mismatchWarning() {
        return isCiLine()
                ? Optional.empty()
                : Optional.of("GraalVM " + this + " is not on the " + CI_LINE + " line CI builds native images with"
                        + " (showcase.yml). An image that works here may not in CI, and the reverse.");
    }

    @Override
    public String toString() {
        return String.join(".", components.stream().map(String::valueOf).toList());
    }
}
