package dev.goldberry.gradle.application.guest;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Properties;

import dev.goldberry.gradle.GoldberryPluginVersion;
import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.guest.dependencies.GuestRepository;

/// Supplies the running plugin and resolved application dependencies to the offline Wrapper.
/// The guest receives no host checkout path, init scripts, repository credentials or Gradle user home.
final class GuestBootstrap {
    private static final String REPOSITORY = "goldberry-guest-maven";
    private static final String INIT = """
            beforeSettings { settings ->
                def repo = new File(settings.settingsDir, 'goldberry-guest-maven')
                settings.pluginManagement.repositories.maven { url = repo.toURI() }
                settings.pluginManagement.resolutionStrategy.eachPlugin {
                    if (requested.id.id == 'dev.goldberry.application') {
                        useModule("dev.goldberry:goldberry-gradle-plugin:" + settings.providers.gradleProperty('goldberry.version').get())
                    }
                }
                def resolution = settings.dependencyResolutionManagement
                resolution.repositories.maven { url = repo.toURI() }
                gradle.beforeProject { project ->
                    if (resolution.repositoriesMode.get() == RepositoriesMode.PREFER_PROJECT) {
                        project.repositories.maven { url = repo.toURI() }
                    }
                }
            }
            """;

    private GuestBootstrap() {}

    static void stage(Path workspace, GuestRepository dependencies, boolean nativeImage) throws IOException {
        var repository = workspace.resolve(REPOSITORY);
        GuestRepository.stage(dependencies, repository);
        var version = GoldberryPluginVersion.current();
        ArchiveFiles.checkSegment(version);
        var module = Files.createDirectories(repository.resolve("dev/goldberry/goldberry-gradle-plugin").resolve(version));
        var name = "goldberry-gradle-plugin-" + version;
        try {
            var source = Path.of(GuestBootstrap.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (!Files.isRegularFile(source)) {
                throw new IOException("Run the guest build with the packaged Goldberry plugin JAR.");
            }
            Files.copy(source, module.resolve(name + ".jar"));
        } catch (URISyntaxException invalid) {
            throw new IOException("Cannot locate the Goldberry Gradle plugin JAR.", invalid);
        }
        Files.writeString(module.resolve(name + ".pom"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>dev.goldberry</groupId>
                  <artifactId>goldberry-gradle-plugin</artifactId>
                  <version>%s</version>
                </project>
                """.formatted(version), StandardOpenOption.CREATE_NEW);
        Files.writeString(workspace.resolve("goldberry-guest.init.gradle"), INIT, StandardOpenOption.CREATE_NEW);
        var settings = workspace.resolve("gradle.properties");
        var properties = new Properties();
        if (Files.exists(settings, LinkOption.NOFOLLOW_LINKS)) {
            try (var input = Files.newInputStream(settings, LinkOption.NOFOLLOW_LINKS)) {
                properties.load(input);
            }
        }
        properties.remove("goldberry.pluginBuild");
        properties.setProperty("goldberry.repository", REPOSITORY);
        properties.setProperty("goldberry.version", version);
        properties.setProperty("goldberry.guestNative", Boolean.toString(nativeImage));
        try (var output = Files.newOutputStream(settings, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS)) {
            properties.store(output, null);
        }
    }
}
