package dev.goldberry.build.publish;

import dev.goldberry.build.repository.Repository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The shape of the publishing workflows -- Central is fed once per run, by
 * {@code publish.yml} alone -- held as text.
 *
 * <p>Each rule here is one that fails quietly when broken. A per-OS workflow that
 * regains its {@code push} trigger builds every native library twice per commit
 * and turns nothing red. A second publisher of snapshots races the first and
 * leaves Central's {@code maven-metadata.xml} listing one platform's classifier
 * jar -- which is a resolution failure on a consumer's machine, days later.
 */
@DisplayName("the publishing workflows")
class PublishWorkflowsTest {

    /** A top-level {@code push:} trigger, indented under {@code on:}. */
    private static final Pattern PUSH_TRIGGER = Pattern.compile("(?m)^  push:");

    @ParameterizedTest(name = "{0} is not triggered by a push")
    @ValueSource(strings = {"linux.yml", "macos.yml", "windows.yml"})
    @DisplayName("the per-OS workflows run on a push only through snapshot.yml")
    void perOsWorkflowsHaveNoPushTrigger(String name) {
        var text = Repository.workflow(name);
        assertAll(
                () -> assertFalse(PUSH_TRIGGER.matcher(text).find(),
                        name + " has a push trigger; snapshot.yml already runs it on every push to master"),
                () -> assertTrue(text.contains("workflow_call:"), name + " must stay callable"),
                () -> assertTrue(text.contains("pull_request:"), name + " must still gate pull requests"));
    }

    @Test
    void linuxVerifiesLivePagesOnBothArchitectures() {
        var workflow = Repository.workflow("linux.yml");
        var verify = workflow.substring(workflow.indexOf("\n  verify:"));
        assertAll(
                () -> assertTrue(verify.contains("target: linux-x64")),
                () -> assertTrue(verify.contains("target: linux-aarch64")),
                () -> assertTrue(verify.contains("libegl-mesa0")),
                () -> assertTrue(verify.contains("dbus-run-session -- xvfb-run -a ./gradlew :native:libgoldberry:test --rerun")),
                () -> assertTrue(verify.contains("for probe in Init SignIn Exit")),
                () -> assertTrue(verify.contains("skipped=\"0\"")));
    }

    @ParameterizedTest(name = "{0} builds and tests its library in one Gradle job")
    @CsvSource({"macos.yml, macos-aarch64", "windows.yml, windows-x64"})
    @DisplayName("macOS and Windows build libgoldberry through Gradle and upload the one the tests passed against")
    void platformsBuildThroughGradle(String name, String target) {
        var text = Repository.workflow(name);
        var build = text.indexOf("./gradlew :native:libgoldberry:cmakeBuild");
        var tests = text.indexOf("./gradlew build");
        var upload = text.indexOf("name: native-" + target);
        assertAll(
                () -> assertTrue(build >= 0, name + " needs :native:libgoldberry:cmakeBuild"),
                () -> assertFalse(text.contains("cmake -S"), name + " configures CMake itself again"),
                () -> assertFalse(text.contains("download-artifact"), name + " tests a library it downloaded"),
                () -> assertTrue(text.contains("-Pgoldberry.native.required=true"), name + " lets a test skip"),
                () -> assertTrue(build < tests && tests < upload,
                        name + " must build, then test, then upload native-" + target + " for publish.yml"));
    }

    @ParameterizedTest(name = "{0} uses exactly one Mac during publication and keeps a standalone build")
    @ValueSource(strings = {"html", "media", "vector"})
    void macClassifierHasOneOwner(String module) {
        var publish = Repository.workflow("publish.yml");
        var desktop = Repository.workflow("macos.yml");
        var optional = Repository.workflow(module + ".yml");
        for (var workflow : new String[]{"macos", module}) {
            var start = publish.indexOf("uses: ./.github/workflows/" + workflow + ".yml");
            assertTrue(start >= 0, workflow);
            assertTrue(publish.substring(start, publish.indexOf("\n\n", start)).contains("shared_macos: true"));
        }
        var action = "uses: ./.github/actions/macos-classifier\n        with:\n          module: " + module;
        assertTrue(desktop.contains("if: inputs.shared_macos\n        " + action));
        assertEquals(1, desktop.lines().filter(line -> line.contains("runs-on:")).count());
        assertTrue(optional.contains(module + "-macos:\n    if: ${{ !inputs.shared_macos }}\n    runs-on: macos-15"));
        assertTrue(optional.contains(action));
        assertFalse(optional.contains("target: macos-aarch64"));
        assertFalse(optional.contains("continue-on-error: true"));
        assertFalse(desktop.contains("continue-on-error: true"));
        assertFalse(Repository.workflow("showcase.yml").contains("shared_macos: true"));
    }

    @Test
    void macBuildVerifiesItsUploadAndCanReplaceArtifactsOnRerun() {
        var action = Repository.read(".github/actions/macos-classifier/action.yml");
        var build = action.indexOf("build-optional.sh \"$MODULE\" macos-aarch64");
        var artifact = "name: ${{ inputs.module }}-natives-macos-aarch64";
        var upload = action.indexOf(artifact);
        var download = action.indexOf("uses: actions/download-artifact");
        var verify = action.indexOf("verify-optional.sh \"$MODULE\"");
        assertTrue(build >= 0 && build < upload && upload < download && download < verify);
        assertTrue(action.contains("id: classifier\n      with:\n        " + artifact));
        assertTrue(action.contains("if: env.GOLDBERRY_STATIC_ARCHIVES == 'ON'"));
        assertTrue(action.contains("name: ${{ inputs.module }}-static-macos-aarch64"));
        for (var workflow : new String[]{action, Repository.workflow("macos.yml")}) {
            for (var step : workflow.split("\n +- ")) {
                if (step.contains("uses: actions/upload-artifact")) {
                    assertTrue(step.contains("overwrite: ${{ github.run_attempt != '1' }}"), step);
                }
            }
        }
    }

    @Test
    void macClassifierRetriesOnlyTheDownloadAndRequiresTheSameUploadBeforeTesting() {
        var action = Repository.read(".github/actions/macos-classifier/action.yml");
        var steps = Pattern.compile("\n    - ").splitAsStream(action).toList();
        var downloads = steps.stream().filter(step -> step.contains("uses: actions/download-artifact@")).toList();
        assertEquals(2, downloads.size());
        for (var download : downloads) {
            assertTrue(download.contains("artifact-ids: ${{ steps.classifier.outputs.artifact-id || 'missing' }}"));
            assertTrue(download.contains("path: ${{ inputs.module }}-natives"));
            assertFalse(download.contains("digest-mismatch:"));
        }
        var first = downloads.getFirst();
        var next = steps.indexOf(first) + 1;
        assertTrue(first.contains("id: fetch\n      continue-on-error: true"));
        assertEquals(1, action.lines().filter(line -> line.contains("continue-on-error:")).count());
        var condition = "if: steps.fetch.outcome == 'failure'";
        assertTrue(steps.get(next).contains(condition));
        assertTrue(steps.get(next).contains("mv \"$MODULE-natives\" \"$RUNNER_TEMP/$MODULE-incomplete\""));
        assertTrue(steps.get(next).contains("sleep "));
        assertEquals(downloads.getLast(), steps.get(next + 1));
        assertTrue(downloads.getLast().contains(condition));
        assertTrue(steps.get(next + 2).contains("verify-optional.sh \"$MODULE\""));
        assertEquals(1, action.lines().filter(line -> line.contains("verify-optional.sh")).count());
    }

    @ParameterizedTest(name = "{0} keeps the classifier checks on every runner")
    @CsvSource({"html, testNativesJar", "vector, test testNativesJar",
            "media, test testWithoutGpu testNativesJar gpuTest"})
    void allPlatformsCheckTheSameClassifier(String module, String tasks) {
        var jobs = Repository.workflow(module + ".yml").split("\n  " + module + "-test:\n", 2);
        assertEquals(2, jobs.length);
        var build = jobs[0];
        var tests = jobs[1];
        // Keep separate job IDs for setup-gradle's caches.
        assertTrue(build.contains("\n  " + module + "-natives:\n"));
        assertTrue(build.contains("build-optional.sh " + module + " \"${{ matrix.target }}\""));
        assertTrue(tests.contains("needs: " + module + "-natives"));
        var artifact = "name: " + module + "-natives-${{ matrix.target }}";
        var overwrite = "\n          overwrite: ${{ github.run_attempt != '1' }}";
        assertTrue(build.contains(artifact + overwrite));
        assertTrue(build.contains("name: " + module + "-static-${{ matrix.target }}" + overwrite));
        assertTrue(tests.contains(artifact + "\n          path: " + module + "-natives"));
        assertTrue(tests.indexOf(artifact) < tests.indexOf("verify-optional.sh " + module));
        for (var target : new String[]{"linux-x64", "linux-aarch64", "windows-x64"}) {
            assertTrue(build.contains("target: " + target), target);
            assertTrue(tests.contains("target: " + target), target);
        }
        var script = Repository.read(".github/scripts/verify-optional.sh");
        var start = script.indexOf("    " + module + ")\n");
        assertTrue(start >= 0, module);
        var command = script.substring(start, script.indexOf(";;", start)).replaceAll("\\s+", " ");
        var prefix = ":optional:" + module + ":";
        assertTrue(command.contains("checks=(" + prefix + tasks.replace(" ", " " + prefix)), command);
        assertFalse(command.contains(prefix + "check"));
        assertTrue(script.contains("./gradlew \"${checks[@]}\" -Pgoldberry.skipNative=true"));
        assertTrue(script.contains("-Pgoldberry.$module.libdir=${GITHUB_WORKSPACE:-$PWD}/$module-natives"));
        if (!module.equals("html")) {
            assertTrue(tests.contains("\n  " + module + "-sanitizer:\n"));
            assertTrue(command.contains("-Pgoldberry." + module + ".required=true"));
        }
        if (module.equals("media")) {
            assertTrue(command.contains("-Pgoldberry.platform.required=true"));
        }
    }

    @Test
    void javaBuildStillRunsAllModuleChecksIncludingFormatting() {
        assertTrue(Repository.workflow("linux.yml").contains(
                "run: ./gradlew build checkLicenses checkMarkdown -Pgoldberry.skipNative=true --no-daemon"));
    }

    @ParameterizedTest
    @CsvSource({
        "settings.gradle, dependencyResolutionManagement, false",
        "settings.gradle, pluginManagement, true",
        "tooling/build-logic/settings.gradle, dependencyResolutionManagement, true"
    })
    void repositoriesTryCentralThenItsMirrorBeforeThePluginPortal(String path, String block, boolean usesPortal) {
        var settings = Repository.read(path);
        var start = settings.indexOf(block + " {");
        var dependencies = settings.substring(start, settings.indexOf("\n}", start));
        var central = dependencies.indexOf("mavenCentral {");
        var fallback = dependencies.indexOf("allowInsecureContinueWhenDisabled.set(true)");
        var mirror = dependencies.indexOf("https://maven-central.storage-download.googleapis.com/maven2/");
        assertTrue(central >= 0 && central < fallback && fallback < mirror);
        if (usesPortal) {
            assertTrue(dependencies.indexOf("gradlePluginPortal()") > mirror,
                    "The Plugin Portal redirects Central modules to the same rate-limited endpoint");
        }
        assertFalse(dependencies.contains("goldberry.centralMirror"));
        assertFalse(Repository.workflow("vector.yml").contains("goldberry.centralMirror"));
    }

    @ParameterizedTest(name = "{0} calls publish.yml")
    @ValueSource(strings = {"snapshot.yml", "release.yml"})
    @DisplayName("snapshots and releases go through the one publishing workflow")
    void callersUseTheReusableWorkflow(String name) {
        var text = Repository.workflow(name);
        assertAll(
                () -> assertTrue(text.contains("uses: ./.github/workflows/publish.yml"), name),
                () -> assertTrue(text.contains("secrets: inherit"),
                        name + " must hand its secrets to publish.yml, or Central sees no credentials"));
    }

    @Test
    @DisplayName("publish.yml builds every platform before it publishes anything")
    void publishBuildsEveryPlatform() {
        var text = Repository.workflow("publish.yml");
        assertAll(
                () -> assertTrue(text.contains("uses: ./.github/workflows/linux.yml")),
                () -> assertTrue(text.contains("uses: ./.github/workflows/macos.yml")),
                () -> assertTrue(text.contains("uses: ./.github/workflows/windows.yml")),
                // libgoldberry-media for goldberry-media's classifiers.
                () -> assertTrue(text.contains("uses: ./.github/workflows/media.yml")),
                // libgoldberry-vector for goldberry-vector's.
                () -> assertTrue(text.contains("uses: ./.github/workflows/vector.yml")),
                () -> assertTrue(text.contains("uses: ./.github/workflows/html.yml")),
                () -> assertTrue(text.contains("needs: [linux, windows, macos, media, vector, html]")),
                () -> assertTrue(text.contains("-Pgoldberry.media.artifactsDir=")),
                () -> assertTrue(text.contains("-Pgoldberry.vector.artifactsDir=")),
                () -> assertTrue(text.contains("-Pgoldberry.html.artifactsDir=")),
                () -> assertTrue(text.contains("publishToMavenCentral")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"gradle.properties", "tooling/build-logic/gradle.properties",
            "native/gradle-plugin/src/test/fixtures/counter/gradle.properties"})
    @DisplayName("each Gradle root gives Maven Central time to recover between download attempts")
    void repositoryBackoff(String path) throws IOException {
        var properties = new Properties();
        properties.load(new StringReader(Repository.read(path)));
        assertEquals("15000", properties.getProperty("systemProp.org.gradle.internal.repository.initial.backoff"), path);
        assertEquals("4", properties.getProperty("systemProp.org.gradle.internal.repository.max.tentatives"), path);
    }

    @Test
    void releasePackagesVerifiedZipInputsBeforeSigningAndAttachesThemOnlyToTheTagDraft() {
        var publish = Repository.workflow("publish.yml");
        var release = Repository.workflow("release.yml");
        var build = publish.indexOf(":native:gradle-plugin:nativeReleaseArchives");
        var verify = publish.indexOf("--tests '*NativeReleaseArchivesTest'");
        var stage = publish.indexOf("name: goldberry-native-release");
        assertTrue(build >= 0 && build < verify && verify < stage && stage < publish.indexOf("./gradlew publishToMavenCentral"));
        assertTrue(publish.contains("pattern: '*-static-*'"));
        assertTrue(publish.contains("pattern: webview-linux-*"));
        assertTrue(publish.contains("-Pgoldberry.staticArtifactsDir=static-artifacts"));
        assertFalse(publish.contains("gh release upload"));
        for (var workflow : new String[]{"linux", "macos", "media", "vector", "html"}) {
            assertTrue(publish.contains("uses: ./.github/workflows/" + workflow + ".yml\n"
                    + "    with:\n      static_archives: ${{ inputs.release || !inputs.publish }}"));
            assertTrue(Repository.workflow(workflow + ".yml").contains("inputs.static_archives"));
        }
        var attach = release.substring(release.indexOf("\n  native-archives:"), release.indexOf("\n  bump:"));
        assertTrue(attach.contains("needs: [publish, notes]"));
        assertTrue(attach.contains("if: github.event_name == 'push' && startsWith(github.ref, 'refs/tags/v')"));
        assertTrue(attach.contains("name: goldberry-native-release"));
        assertTrue(attach.contains("--json isDraft"));
        assertTrue(attach.contains("sha256sum --check --strict SHA256SUMS"));
        assertTrue(attach.indexOf("sha256sum") < attach.indexOf("gh release upload"));
    }

    @Test
    @DisplayName("the Maven artifact includes packages and POMs from grouped projects")
    void uploadIncludesNestedPublications() {
        var text = Repository.workflow("publish.yml");
        assertAll(
                () -> assertTrue(text.contains("**/build/libs/goldberry-*.jar")),
                () -> assertTrue(text.contains("native/weaver/build/libs/weaver-*.jar")),
                () -> assertTrue(text.contains("native/gradle-plugin/build/libs/gradle-plugin-*.jar")),
                () -> assertTrue(text.contains("optional/media/build/media-natives-jars/goldberry-media-natives-*.jar")),
                () -> assertTrue(text.contains("optional/vector/build/vector-natives-jars/goldberry-vector-natives-*.jar")),
                () -> assertTrue(text.contains("optional/html/build/html-natives-jars/goldberry-html-*-natives-*.jar")),
                () -> assertTrue(text.contains("**/build/publications/*/pom-default.xml")));
    }

    @Test
    void portalRequiresADeliberateReleaseDispatchAfterCentralAndThePublicRelease() {
        var workflow = Repository.workflow("plugin-portal.yml");
        var triggers = workflow.substring(workflow.indexOf("on:"), workflow.indexOf("permissions:"));
        var release = workflow.indexOf("gh release download");
        var check = workflow.indexOf("verifyPortalArtifacts");
        var counter = workflow.indexOf("run --args=--smoke test");
        var credentials = workflow.indexOf("secrets.GRADLE_PUBLISH_KEY");
        var validate = workflow.indexOf("publishPlugins --validate-only");
        var submit = workflow.indexOf("if: inputs.publish");
        var publish = workflow.indexOf("publishPlugins --no-validate-only");
        assertAll(
                () -> assertTrue(triggers.contains("workflow_dispatch:")),
                () -> assertTrue(triggers.contains("type: boolean\n        default: false")),
                () -> assertFalse(PUSH_TRIGGER.matcher(triggers).find()),
                () -> assertFalse(triggers.contains("pull_request")),
                () -> assertTrue(workflow.contains("startsWith(github.ref, 'refs/tags/v')")),
                () -> assertTrue(workflow.contains("environment: gradle-plugin-portal")),
                () -> assertTrue(workflow.contains("contents: read")),
                () -> assertTrue(workflow.contains("--json isDraft --jq .isDraft")),
                () -> assertTrue(workflow.contains("-Pgoldberry.releaseTag=\"$TAG\"")),
                () -> assertTrue(workflow.contains("-Pgoldberry.nativeChecksums=\"$RUNNER_TEMP/SHA256SUMS\"")),
                () -> assertTrue(release >= 0 && release < check && check < counter && counter < credentials),
                () -> assertTrue(credentials < validate && validate < submit && submit < publish),
                () -> assertFalse(workflow.contains("publishToMavenCentral")));
        for (var name : Repository.workflowNames()) {
            if (!name.equals("plugin-portal.yml")) {
                var other = Repository.workflow(name);
                assertFalse(other.contains("publishPlugins") || other.contains("secrets.GRADLE_PUBLISH_"), name);
            }
        }
    }

    @Test
    void rehearsalSeparatesThePortalMarkerFromTheToolkitRepository() {
        var workflow = Repository.workflow("publish.yml");
        var stage = workflow.indexOf("-p native/gradle-plugin/portal publishToMavenLocal");
        var consume = workflow.indexOf("counterRunsFromPortalArtifacts");
        assertTrue(stage > workflow.indexOf("- name: Rehearse into mavenLocal") && consume > stage);
        assertTrue(workflow.contains("-Pgoldberry.portalRepository=\"$RUNNER_TEMP/goldberry-maven\""));
        assertTrue(workflow.contains("-Dmaven.repo.local=\"$RUNNER_TEMP/goldberry-portal\""));
        assertTrue(workflow.contains("-Pgoldberry.consumer.portalRepository=$RUNNER_TEMP/goldberry-portal"));
        var portal = Repository.read("native/gradle-plugin/portal/build.gradle");
        assertTrue(portal.contains("apply from: '../application.gradle'"));
        assertTrue(portal.contains("validateOnly.convention(true)"));
        assertFalse(portal.contains("dev.goldberry.weave"));
    }

    @Test
    @DisplayName("the rehearsal checks the Gradle plugin from its isolated Maven repository")
    void rehearsalVerifiesTheGradlePluginPublication() {
        var workflow = Repository.workflow("publish.yml");
        var stage = workflow.indexOf("- name: Rehearse into mavenLocal");
        var verify = workflow.indexOf("- name: Verify the Gradle plugin publication");
        var upload = workflow.indexOf("name: goldberry-maven");
        assertTrue(stage >= 0 && stage < verify && verify < upload);

        var repository = "\"$RUNNER_TEMP/goldberry-maven\"";
        var rehearsal = workflow.substring(stage, verify);
        var verification = workflow.substring(verify, upload);
        assertAll(
                () -> assertTrue(rehearsal.contains("-Dmaven.repo.local=" + repository)),
                () -> assertTrue(verification.contains("if: steps.gate.outputs.upload != 'true'")),
                () -> assertTrue(verification.contains("-Pgoldberry.consumer.repository=" + repository)),
                () -> assertTrue(verification.contains("--tests '*PublishedPluginArtifactsTest'")),
                () -> assertTrue(verification.contains("counterRunsFromPublishedArtifacts")),
                () -> assertTrue(verification.contains("applicationPluginWeavesLibraries")),
                () -> assertTrue(verification.contains("standaloneWeavePluginIsUnavailable")));
    }

    @ParameterizedTest(name = "{0} uploads nested diagnostics")
    @ValueSource(strings = {"macos.yml", "windows.yml"})
    void uploadIncludesNestedTestReports(String name) {
        var text = Repository.workflow(name);
        assertAll(
                () -> assertTrue(text.contains("**/build/golden-failures")),
                () -> assertTrue(text.contains("**/build/reports/tests")));
    }

    @Test
    @DisplayName("the benchmark upload includes grouped projects")
    void uploadIncludesNestedBenchmarks() {
        assertTrue(Repository.workflow("benchmarks.yml").contains("**/build/reports/tests/benchmark"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"media", "vector"})
    void optionalNativeCachesKeepOnlyCheckoutsAndGitMetadata(String module) {
        var caches = cacheSteps(Repository.workflow(module + ".yml"));
        assertEquals(2, caches.size());
        assertSourceCache(caches.getFirst(), module, "${{ matrix.target }}");
        assertSourceCache(caches.getLast(), module, "linux-x64-asan");
    }

    @Test
    void sharedMacBuildAlsoExcludesMesonState() {
        var caches = cacheSteps(Repository.read(".github/actions/macos-classifier/action.yml"));
        assertEquals(1, caches.size());
        assertSourceCache(caches.getFirst(), "${{ inputs.module }}", "macos-aarch64");
    }

    private static List<String> cacheSteps(String workflow) {
        return Pattern.compile("\n +- ").splitAsStream(workflow)
                .filter(step -> step.startsWith("uses: actions/cache@")).toList();
    }

    // A directory generated by a different Meson release can fail even at setup.
    private static void assertSourceCache(String step, String module, String target) {
        var base = "optional/" + module + "/.deps/" + target;
        var paths = step.lines().map(String::strip).dropWhile(line -> !line.equals("path: |"))
                .skip(1).takeWhile(line -> !line.startsWith("key:")).toList();
        assertEquals(List.of(base + "/*-src", base + "/*/src/*-stamp/*-git*.txt"), paths);
        assertTrue(step.contains("key: " + module + "-sources-" + target + "-"), step);
        assertFalse(step.contains("restore-keys:"), step);
    }

    @Test
    void windowsMediaInstallsPerlForLibvpx() {
        var media = Repository.workflow("media.yml");
        var setup = media.indexOf("uses: msys2/setup-msys2@");
        assertTrue(setup >= 0);
        var packages = media.substring(setup, media.indexOf("\n\n", setup)).split("install: >-", 2);
        assertEquals(2, packages.length);
        assertTrue(Pattern.compile("\\s+").splitAsStream(packages[1]).anyMatch("perl"::equals));
    }

    @Test
    @DisplayName("the shared Media build fetches the pinned Theora tag from Xiph's mirror")
    void mediaFetchesTheoraFromTheMirror() {
        var superbuild = Repository.read("optional/media/src/main/cmake/CMakeLists.txt");
        var theora = Pattern.compile(
                "(?s)FetchContent_Declare\\(theora\\b(.*?)\\)");
        assertTrue(theora.matcher(superbuild).results().anyMatch(source ->
                        source.group(1).contains("GIT_REPOSITORY https://github.com/xiph/theora.git")
                                && source.group(1).contains("GIT_TAG ${GOLDBERRY_THEORA_REF}")),
                "the Theora checkout must use the verified Xiph mirror and the catalog pin");
    }

    @ParameterizedTest(name = "{0} is fetched from Xiph's mirror")
    @CsvSource({"opus, OPUS", "ogg, OGG", "vorbis, VORBIS", "flac, FLAC"})
    @DisplayName("the shared Media build uses Xiph's mirrors for the pinned codec archives")
    void mediaFetchesXiphCodecsFromMirrors(String codec, String pin) {
        var superbuild = Repository.read("optional/media/src/main/cmake/CMakeLists.txt");
        var checkout = "goldberry_source(%s https://github.com/xiph/%s.git ${GOLDBERRY_%s_REF}"
                .formatted(codec, codec, pin);
        assertTrue(superbuild.contains(checkout), () -> codec + " must use the verified Xiph mirror and catalog pin");
    }

    @Test
    @DisplayName("exactly one workflow publishes to Maven Central")
    void oneCentralPublisher() {
        for (var name : new String[]{"linux.yml", "macos.yml", "windows.yml", "showcase.yml", "toolchains.yml",
                "snapshot.yml", "release.yml", "nightly.yml", "benchmarks.yml", "codeql.yml", "qodana.yml"}) {
            assertFalse(Repository.workflow(name).contains("publishToMavenCentral"),
                    name + " publishes to Central; only publish.yml may");
        }
    }

    @ParameterizedTest(name = "{0} measures on {1}")
    @CsvSource({"linux-x64, ubuntu-24.04", "linux-aarch64, ubuntu-24.04-arm",
            "macos-aarch64, macos-15", "windows-x64, windows-2022"})
    void toolchainMeasurementsUseNativeRunners(String target, String runner) {
        var workflow = Repository.workflow("toolchains.yml");
        assertTrue(workflow.contains("runs-on: ${{ matrix.runner }}"));
        var pair = Pattern.compile("(?m)target: " + target + "\\s+runner: " + Pattern.quote(runner) + "$");
        assertTrue(pair.matcher(workflow).find(), target);
    }

    @Test
    void nightlyToolchainsReuseMeasurementsAndRequireAllPlatforms() {
        var workflow = Repository.workflow("toolchains.yml");
        assertTrue(Pattern.compile("schedule:\\s+- cron:").matcher(workflow).find());
        var jobs = workflow.split("\n  (?:measure|catalog|publish):\n");
        assertEquals(4, jobs.length);
        for (var job : jobs) {
            assertTrue(job.contains("uses: graalvm/setup-graalvm@"));
            assertFalse(job.contains("uses: actions/setup-java@"));
            assertEquals(1, job.lines().filter(line -> line.strip().equals("distribution: graalvm-community")).count());
        }
        var discover = jobs[0];
        assertTrue(discover.contains("\ndefaults:\n  run:\n    shell: bash\n"),
                "PowerShell splits dotted Gradle properties on the Windows runner");
        assertTrue(discover.contains(":crossReleases"));
        assertTrue(discover.contains("steps.discover.outputs.releases"));
        var measure = jobs[1];
        var matrices = measure.split("\n  measure-macos:\n");
        assertEquals(2, matrices.length);
        for (var matrix : matrices) {
            assertTrue(matrix.contains("needs: discover"));
            assertTrue(matrix.contains("fromJSON(needs.discover.outputs.releases)"));
            assertTrue(matrix.contains("fail-fast: false"));
        }
        assertTrue(matrices[0].contains("target: [linux-x64, linux-aarch64, windows-x64]"));
        assertTrue(matrices[0].contains("steps: &measurements"));
        assertTrue(matrices[1].contains("target: [macos-aarch64]"));
        assertTrue(matrices[1].contains("max-parallel: 1\n"));
        assertTrue(matrices[1].contains("steps: *measurements"));
        assertTrue(measure.contains("version: ${{ matrix.release.version }}"));
        assertTrue(measure.contains("java-version: ${{ matrix.release.java }}"));
        assertTrue(measure.contains("toJSON(matrix.release)"));
        assertFalse(measure.contains("25i-latest"));
        for (var bootstrap : new String[]{discover, jobs[2], jobs[3]}) {
            var version = Pattern.compile("java-version: ['\"]?(\\d+)").matcher(bootstrap);
            assertTrue(version.find() && Integer.parseInt(version.group(1)) >= 25);
        }
        var steps = Pattern.compile("\n +- ").splitAsStream(measure).toList();
        var cache = steps.stream().filter(step -> step.contains("uses: actions/cache@")).findFirst().orElseThrow();
        assertTrue(cache.contains("id: measurements"));
        var key = cache.lines().map(String::strip).filter(line -> line.startsWith("key:")).findFirst().orElseThrow();
        assertTrue(key.contains("matrix.target") && key.contains("steps.fingerprint.outputs.key"), key);
        assertTrue(key.contains("matrix.release.tag") && key.contains("matrix.release.assets[matrix.target].sha256"), key);
        assertTrue(key.contains("matrix.target == 'macos-aarch64' && hashFiles('native/macos-cross/target-files.txt')"), key);
        assertFalse(key.contains("github.sha") || key.contains("github.run_"), key);
        var probes = steps.stream().filter(step -> step.contains(":crossManifest")).toList();
        assertEquals(1, probes.size());
        assertTrue(probes.getFirst().contains("if: steps.measurements.outputs.cache-hit != 'true'"));
        assertTrue(steps.stream().anyMatch(step -> step.contains("uses: actions/upload-artifact@")
                && step.contains("matrix.target") && !step.contains("cache-hit")));
        assertTrue(measure.contains("name: ${{ matrix.release.tag }}-${{ matrix.target }}"));
        var catalog = jobs[2];
        assertTrue(catalog.contains("needs: [discover, measure, measure-macos]"));
        assertTrue(catalog.contains("GOLDBERRY_CE_RELEASES: ${{ needs.discover.outputs.releases }}"));
        var download = catalog.indexOf("uses: actions/download-artifact@");
        assertTrue(download >= 0 && download < catalog.indexOf(":crossCatalog"));
        assertTrue(catalog.contains("archive: false"));
        assertFalse(discover.contains("packages: write") || measure.contains("packages: write") || catalog.contains("packages: write"));
        var publish = jobs[3];
        assertTrue(publish.contains("needs: catalog"));
        assertTrue(publish.contains("github.repository == 'DigitalSmile/goldberry'"));
        assertTrue(publish.contains("github.ref_type == 'branch'"));
        assertTrue(publish.contains("github.ref_name == github.event.repository.default_branch"));
        assertTrue(publish.contains("packages: write"));
        assertTrue(publish.contains("name: goldberry-toolchains.zip"));
        assertTrue(publish.contains("skip-decompress: true"));
        assertTrue(publish.contains(":publishCrossCatalog"));
        assertFalse(workflow.contains("continue-on-error: true"));
    }

    @Test
    @DisplayName("the showcase is a release artifact: built on a tag or by hand, attached to the release")
    void showcaseIsAReleaseArtifact() {
        var text = Repository.workflow("showcase.yml");
        assertAll(
                () -> assertTrue(text.contains("tags: ['v*']"), "a v* tag builds it"),
                () -> assertTrue(text.contains("workflow_dispatch:"), "and so does a manual run"),
                () -> assertFalse(text.contains("branches:"), "a push to a branch does not"),
                () -> assertFalse(text.contains("pull_request:"), "nor does a pull request"),
                () -> assertTrue(text.contains("gh release upload"), "the binaries go on the GitHub Release"),
                () -> assertTrue(text.contains("if: github.event_name == 'push' && startsWith(github.ref, 'refs/tags/v')"),
                        "only a tag push may attach the binaries to a release"));
    }

    @ParameterizedTest(name = "the native showcase embeds {0}")
    @ValueSource(strings = {"media", "vector"})
    @DisplayName("the showcase builds and downloads the same-run library for its target")
    void showcaseEmbedsNativeLibraries(String library) {
        var workflow = Repository.workflow("showcase.yml");
        assertAll(
                () -> assertTrue(workflow.contains("uses: ./.github/workflows/" + library + ".yml")),
                () -> assertTrue(workflow.contains("needs: [media, vector]")),
                () -> assertTrue(workflow.contains("name: " + library + "-natives-${{ matrix.target }}")),
                () -> assertTrue(workflow.contains("-Pgoldberry." + library + ".libdir=")));
    }

    @Test
    @DisplayName("the showcase verifies the executable can load the embedded libraries before uploading it")
    void showcaseVerifiesItsEmbeddedLibraries() {
        var workflow = Repository.workflow("showcase.yml");
        var build = workflow.indexOf("./gradlew :example:nativeImage --");
        var verify = workflow.indexOf("run: ./\"$IMAGE\" --verify-native-libraries");
        var upload = workflow.indexOf("uses: actions/upload-artifact");

        assertTrue(build >= 0 && build < verify && verify < upload,
                "The showcase must build, verify and upload in that order");
    }

    @Test
    @DisplayName("nothing goes to GitHub Packages, and no jlink image is built")
    void noPackagesAndNoJlink() {
        var showcase = Repository.workflow("showcase.yml");
        var example = Repository.read("example/build.gradle");
        assertAll(
                () -> assertFalse(showcase.contains("packages: write"), "showcase.yml asks to write packages"),
                () -> assertFalse(showcase.contains("maven.pkg.github.com")),
                () -> assertFalse(showcase.contains("showcaseImage") || showcase.contains("jlinkImage")),
                () -> assertFalse(example.contains("maven-publish"), "the example applies maven-publish"),
                () -> assertFalse(example.contains("maven.pkg.github.com")),
                () -> assertFalse(example.contains("jlinkImage")));
    }

    @Test
    @DisplayName("example.yml stays retired: the Linux verify leg runs the example's tests instead")
    void exampleIsFolded() {
        assertAll(
                () -> assertFalse(Repository.exists(".github/workflows/example.yml"),
                        "example.yml is back; it was folded into showcase.yml, and then into linux.yml"),
                () -> assertTrue(Repository.workflow("linux.yml").contains(":example:build"),
                        "linux.yml's verify leg must run the example's tests against the library"),
                () -> assertFalse(Repository.workflow("showcase.yml").contains(":example:build"),
                        "showcase.yml runs only on a tag now, so the example's tests cannot live there"));
    }
}
