package dev.goldberry.build.publish;

import java.util.Set;

/**
 * One thing Goldberry publishes to Maven Central, and the Gradle project it is
 * built from.
 *
 * <p>Four kinds, because they are published four different ways: a
 * {@link Library} is a {@code java-library} with code in it; the {@link Bom} is a
 * {@code java-platform} that pins every other artifact's version; the
 * {@link Umbrella} is the one dependency an application starts from, carrying the
 * required libraries and naming the optional ones; a {@link GradlePlugin} is a
 * {@code java-gradle-plugin}, published with the marker artifacts that let a
 * build apply it by id.
 */
public sealed interface PublishedModule
        permits PublishedModule.Library, PublishedModule.Bom, PublishedModule.Umbrella, PublishedModule.GradlePlugin {

    /** What every artifact id but the umbrella's starts with. */
    String ARTIFACT_PREFIX = "goldberry-";

    /// The Gradle project's leaf name.
    default String project() {
        return projectName(projectPath());
    }

    /// The absolute Gradle project path used to resolve this project within the build.
    String projectPath();

    /** The Maven artifact id. */
    String artifactId();

    private static String projectName(String projectPath) {
        return projectPath.substring(projectPath.lastIndexOf(':') + 1);
    }

    /** Whether an application gets a library through the umbrella, or opts into it. */
    enum Inclusion {
        /** A compile dependency of {@code goldberry}: every application has it. */
        REQUIRED,
        /**
         * An {@code <optional>} dependency of {@code goldberry}: listed, versioned
         * by the BOM, and added by an application that wants it. Its project
         * lives under {@code :optional}.
         */
        OPTIONAL,
        /**
         * A build-time tool: versioned by the BOM, and no dependency of
         * {@code goldberry} at all, because it never reaches an application's
         * run time -- the weaver.
         */
        TOOL
    }

    /// A module with code in it and an independently named Maven artifact.
    record Library(String projectPath, Inclusion inclusion, String artifactId) implements PublishedModule {
        /// Publishes a library as `goldberry-<project>`.
        public Library(String projectPath, Inclusion inclusion) {
            this(projectPath, inclusion, ARTIFACT_PREFIX + projectName(projectPath));
        }
    }

    /** {@code goldberry-bom}, the version alignment for everything else. */
    record Bom() implements PublishedModule {
        @Override
        public String projectPath() {
            return ":tooling:bom";
        }

        @Override
        public String artifactId() {
            return ARTIFACT_PREFIX + "bom";
        }
    }

    /** {@code goldberry}, the one dependency to start from. */
    record Umbrella() implements PublishedModule {
        @Override
        public String projectPath() {
            return ":tooling:toolkit";
        }

        @Override
        public String artifactId() {
            return "goldberry";
        }
    }

    /// One Gradle implementation jar, published as `goldberry-<project>` with a
    /// `<pluginId>.gradle.plugin` marker for every ID that applies it.
    record GradlePlugin(String projectPath, Set<String> pluginIds) implements PublishedModule {
        public GradlePlugin {
            pluginIds = Set.copyOf(pluginIds);
        }

        @Override
        public String artifactId() {
            return ARTIFACT_PREFIX + project();
        }
    }
}
