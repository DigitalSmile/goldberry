package dev.goldberry.gradle.application.cross;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import groovy.json.JsonOutput;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

/// Probes the actual host on each invocation. Preparation also verifies the requested compiler inputs.
@DisableCachingByDefault(because = "Installed tools and downloaded content must be checked on every run")
public abstract class CrossInputs extends DefaultTask {
    @Input public abstract Property<String> getHost();
    @Input public abstract ListProperty<String> getTargets();
    @Input public abstract Property<Boolean> getPrepare();
    @Input public abstract Property<Boolean> getOffline();
    @Internal public abstract Property<Boolean> getRefresh();
    @Internal public abstract DirectoryProperty getHome();
    @Internal public abstract DirectoryProperty getCache();
    @Internal public abstract DirectoryProperty getDestination();
    @Internal public abstract Property<String> getCatalog();
    @Internal public abstract Property<String> getCatalogSha256();
    @Internal public abstract Property<String> getCatalogKey();
    @Internal public abstract DirectoryProperty getCatalogHistory();
    @Internal public abstract DirectoryProperty getLinuxArm64Sysroot();
    @Internal public abstract RegularFileProperty getWindowsCrt();
    @Internal public abstract RegularFileProperty getWindowsSdk();

    /// Registers the checks separately from all application, packaging and remote execution tasks.
    public static void register(Project project, GoldberryWeaveExtension extension,
            Provider<String> host, Provider<List<String>> targets) {
        var layout = project.getLayout();
        var directory = layout.getProjectDirectory().getAsFile();
        var providers = project.getProviders();
        // A prerequisite check must not trigger Gradle toolchain provisioning.
        var installed = providers.environmentVariable("GRAALVM_HOME").orElse(providers.systemProperty("java.home"));
        var home = extension.getGraalvmHome().orElse(layout.dir(installed.map(File::new)));
        var location = providers.gradleProperty("goldberry.crossCatalog").map(value ->
                value.contains("://") ? value : directory.toPath().resolve(value).toUri().toString());
        for (var prepare : List.of(false, true)) {
            var name = prepare ? "goldberryCrossPrepare" : "goldberryCrossCheck";
            project.getTasks().register(name, CrossInputs.class, task -> {
                task.setGroup("distribution");
                task.setDescription(prepare ? "Checks the host and prepares verified cross-compilation inputs."
                        : "Checks host tools for the selected targets without downloading artifacts.");
                task.getPrepare().set(prepare);
                task.getHost().set(host);
                task.getTargets().set(targets);
                task.getHome().set(home);
                task.getLinuxArm64Sysroot().set(layout.getProjectDirectory().dir(
                        providers.gradleProperty("goldberry.linuxArm64Sysroot")));
                task.getWindowsCrt().set(layout.getProjectDirectory().file(providers.gradleProperty("goldberry.windowsCrt")));
                task.getWindowsSdk().set(layout.getProjectDirectory().file(providers.gradleProperty("goldberry.windowsSdk")));
                task.getOffline().set(project.getGradle().getStartParameter().isOffline());
                task.getRefresh().set(project.getGradle().getStartParameter().isRefreshDependencies());
                task.getCache().fileValue(project.getGradle().getGradleUserHomeDir().toPath()
                        .resolve("caches/goldberry/toolchains").toFile());
                task.getDestination().set(layout.getBuildDirectory().dir("goldberry/cross"));
                task.getCatalog().set(location.orElse(Ghcr.CATALOG.toString()));
                task.getCatalogSha256().set(providers.gradleProperty("goldberry.crossCatalogSha256"));
                task.getCatalogKey().set(providers.gradleProperty("goldberry.crossCatalogKey")
                        .map(key -> directory.toPath().resolve(key).toString()));
                task.getCatalogHistory().fileValue(project.getGradle().getGradleUserHomeDir().toPath()
                        .resolve("goldberry/catalogs").toFile());
            });
        }
    }

    @TaskAction
    public void check() throws InterruptedException {
        var home = getHome().get().getAsFile().toPath();
        var host = getHost().get();
        var targets = getTargets().get();
        var failures = new ArrayList<>(HostChecks.check(home, host, targets, getPrepare().get(),
                getLinuxArm64Sysroot().getAsFile().map(File::toPath).getOrNull()));
        // Preparing a Windows JDK alone remains possible without Microsoft's development files.
        if (!getPrepare().get() && host.equals("linux-x64") && targets.contains(CrossCompile.WINDOWS)) {
            try {
                if (!getWindowsCrt().isPresent() || !getWindowsSdk().isPresent()) {
                    throw new IOException("Set -Pgoldberry.windowsCrt=<CRT VSIX> and -Pgoldberry.windowsSdk=<SDK NuGet package>.");
                }
                WindowsCross.checkLibraries(getWindowsCrt().get().getAsFile().toPath(), getWindowsSdk().get().getAsFile().toPath());
            } catch (IOException failure) {
                failures.add("Windows x64 import libraries: " + failure.getMessage());
            }
        }
        if (getPrepare().get() && (failures.isEmpty() || getOffline().get())) {
            try {
                prepare(home, host, targets, failures);
            } catch (IOException | IllegalArgumentException problem) {
                failures.add("Toolchain catalog: " + problem.getMessage());
            }
        }
        if (!failures.isEmpty()) {
            throw new GradleException(String.join("\n", failures) + "\nRetry ./gradlew " + getPath()
                    + " -Pgoldberry.targets=" + String.join(",", targets)
                    + (getPrepare().get() ? " with the same catalog settings." : ""));
        }
        getLogger().lifecycle("Checked host {} for {}. No application was compiled.", host, targets);
    }

    private void prepare(Path home, String host, List<String> targets, List<String> failures)
            throws IOException, InterruptedException {
        var cache = new ToolchainCache(getCache().get().getAsFile().toPath(), getOffline().get());
        var source = URI.create(getCatalog().get());
        var pin = getCatalogSha256().getOrNull();
        SignedCatalog signed = null;
        Catalog catalog;
        if (getCatalogKey().isPresent()) {
            var trusted = SignedCatalog.publicKey(Path.of(getCatalogKey().get()));
            try (var history = new CatalogHistory(getCatalogHistory().get().getAsFile().toPath(), trusted)) {
                if (pin == null) {
                    if (!source.equals(Ghcr.CATALOG)) {
                        throw new IOException("Set -Pgoldberry.crossCatalogSha256 for a custom catalog source.");
                    }
                    var snapshot = history.stable(Clock.systemUTC(), cache.offline(), getRefresh().getOrElse(false),
                            pending -> new Ghcr().downloadStable(pending));
                    pin = snapshot.pin();
                    signed = snapshot.signed();
                    getLogger().lifecycle("Using signed catalog revision {} (SHA-256 {})", signed.revision(), pin);
                } else {
                    signed = history.pinned(cache, source, pin, Clock.systemUTC());
                }
            }
            catalog = signed.catalog();
        } else {
            if (pin == null) {
                throw new IOException("Set -Pgoldberry.crossCatalogSha256=<ZIP digest> for a trusted candidate "
                        + "or -Pgoldberry.crossCatalogKey=<public key> for signed updates.");
            }
            catalog = Catalog.read(cache.fetch(source, Catalog.NAME, pin, Catalog.LIMIT));
        }
        var ready = failures.isEmpty();
        Properties release = null;
        Map<String, Toolchain> tools;
        if (!ready && catalog.releases().size() == 1) {
            // A single pinned release allows offline cache diagnostics even without an installed JDK.
            tools = catalog.releases().values().iterator().next();
        } else {
            release = HostChecks.release(home, host);
            tools = catalog.select(host, release);
        }
        for (var target : targets) {
            try {
                var tool = tools.get(target);
                if (signed != null) signed.requireLocal(host, tool);
                if (ready) {
                    tool.match(release);
                }
                var jdk = target.equals(host) ? home : cache.archive(tool);
                if (!ready) {
                    continue;
                }
                var dir = Files.createDirectories(getDestination().dir(target).get().getAsFile().toPath());
                Files.write(dir.resolve("manifest.json"), catalog.manifest(tool));
                Files.write(dir.resolve("abi.zip"), catalog.payload().get(Catalog.abi(tool)));
                Files.writeString(dir.resolve("inputs.json"), JsonOutput.toJson(Map.of(
                        "status", "prepared", "host", host, "target", target, "catalogSha256", pin,
                        "release", tool.tag(), "jdk", jdk.toString(), "abiSha256", tool.abiSha256())));
                getLogger().lifecycle("Prepared {} inputs at {}", target, dir);
            } catch (IOException problem) {
                failures.add(host + " → " + target + ": " + problem.getMessage());
            }
        }
    }
}
