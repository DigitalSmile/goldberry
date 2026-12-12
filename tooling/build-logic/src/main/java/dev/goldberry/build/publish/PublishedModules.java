package dev.goldberry.build.publish;

import dev.goldberry.build.publish.PublishedModule.Bom;
import dev.goldberry.build.publish.PublishedModule.GradlePlugin;
import dev.goldberry.build.publish.PublishedModule.Inclusion;
import dev.goldberry.build.publish.PublishedModule.Library;
import dev.goldberry.build.publish.PublishedModule.Umbrella;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Everything published to Maven Central.
 *
 * <p>Written down once rather than inferred from which build scripts apply
 * {@code goldberry.publish}, so that applying it to a build-time tool by mistake
 * fails the build instead of putting {@code goldberry-assets} on Central, where
 * nothing can ever take it back. {@code PublishedModulesTest} holds the build
 * scripts to this list in the other direction. The BOM's constraints and the
 * umbrella's dependencies are generated from it, so a new content module is one
 * line here and nothing else.
 */
public final class PublishedModules {

    /// The group of the implementation artifacts. Gradle markers use their plugin IDs.
    public static final String GROUP = "dev.goldberry";

    /**
     * Everything, in dependency order. {@code :tooling:assets} is a build-time tool of
     * this repository's own and {@code :example} is the showcase, which ships as
     * a native image on a GitHub Release instead. {@code :native:weaver} is a build-time
     * tool too, but an application's: its widgets need a catalog, and a native
     * image needs its models woven, so it ships, with the Gradle plugin that runs
     * it.
     */
    public static final List<PublishedModule> ALL = List.of(
            new Library(":common", Inclusion.REQUIRED),
            new Library(":native:libgoldberry", Inclusion.REQUIRED, "goldberry-natives"),
            new Library(":core", Inclusion.REQUIRED),
            new Library(":widgets", Inclusion.REQUIRED),
            new Library(":optional:html", Inclusion.OPTIONAL),
            new Library(":optional:emoji", Inclusion.OPTIONAL),
            new Library(":optional:gpu", Inclusion.OPTIONAL),
            // Audio and video: Java demuxers, the reference decoders, and the
            // operating system's. The natives ride as `natives-<target>` classifiers,
            // as libgoldberry rides `goldberry-natives`.
            new Library(":optional:media", Inclusion.OPTIONAL),
            new Library(":optional:mic", Inclusion.OPTIONAL),
            new Library(":optional:camera", Inclusion.OPTIONAL),
            new Library(":optional:plot", Inclusion.OPTIONAL),
            new Library(":optional:math", Inclusion.OPTIONAL),
            // Spell checking: Hunspell dictionaries read in Java by Lucene, which
            // comes with it as a dependency. No dictionary ships.
            new Library(":optional:spell", Inclusion.OPTIONAL),
            // SVG: ThorVG in a library of its own, whose natives ride as
            // `natives-<target>` classifiers, as the media library's do.
            new Library(":optional:vector", Inclusion.OPTIONAL),
            // What an application's build runs over its compiled classes, and the
            // plugin that runs it: in the BOM, and in no application's run time.
            new Library(":native:weaver", Inclusion.TOOL),
            new GradlePlugin(":native:gradle-plugin", Set.of("dev.goldberry.application", "dev.goldberry.weave")),
            new Bom(),
            new Umbrella());

    private PublishedModules() {
    }

    /** Every library, required and optional. */
    public static List<Library> libraries() {
        return ALL.stream()
                .<Library>mapMulti((module, sink) -> {
                    if (module instanceof Library library) {
                        sink.accept(library);
                    }
                })
                .toList();
    }

    /** The libraries an application gets through the umbrella in that way. */
    public static List<Library> libraries(Inclusion inclusion) {
        return libraries().stream().filter(library -> library.inclusion() == inclusion).toList();
    }

    /** Every Gradle project that applies {@code goldberry.publish}. */
    public static List<String> projectNames() {
        return ALL.stream().map(PublishedModule::project).toList();
    }

    /** The module a Gradle project publishes, if it publishes one. */
    public static Optional<PublishedModule> find(String project) {
        return ALL.stream().filter(module -> module.project().equals(project)).findFirst();
    }

    /** Whether the project of that name ships. */
    public static boolean isPublished(String project) {
        return find(project).isPresent();
    }

    /**
     * The module a Gradle project publishes.
     *
     * @throws IllegalArgumentException for a project that is not published
     */
    public static PublishedModule require(String project) {
        return find(project).orElseThrow(() -> new IllegalArgumentException(
                ":" + project + " is not a published module; the published ones are " + projectNames()
                        + " (PublishedModules)"));
    }

    /// Resolves a publication by its absolute Gradle project path.
    ///
    /// @throws IllegalArgumentException for a path outside the publication list
    public static PublishedModule requireProjectPath(String projectPath) {
        return ALL.stream().filter(module -> module.projectPath().equals(projectPath)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        projectPath + " is not a published module; the published ones are "
                                + ALL.stream().map(PublishedModule::projectPath).toList()));
    }

    /**
     * The artifact id a project is published under.
     *
     * @throws IllegalArgumentException for a project that is not published
     */
    public static String artifactId(String project) {
        return require(project).artifactId();
    }

    /**
     * How a module is shown in a POM's {@code <name>}: {@code Goldberry core},
     * {@code Goldberry BOM}, {@code Goldberry}.
     */
    public static String displayName(PublishedModule module) {
        return switch (module) {
            case Library(var _, var _, var artifactId) ->
                    "Goldberry " + artifactId.substring(PublishedModule.ARTIFACT_PREFIX.length());
            case GradlePlugin _ -> "Goldberry Gradle plugin";
            case Bom _ -> "Goldberry BOM";
            case Umbrella _ -> "Goldberry";
        };
    }
}
