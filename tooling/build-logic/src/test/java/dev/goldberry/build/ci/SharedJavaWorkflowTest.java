package dev.goldberry.build.ci;

import dev.goldberry.build.repository.Repository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedJavaWorkflowTest {
    private static final String WORKFLOW = Repository.workflow("shared-java-trial.yml");

    @Test
    void oneMatrixAllocatesExactlyTheFourPublishedTargets() {
        var jobs = WORKFLOW.substring(WORKFLOW.indexOf("\njobs:\n"));
        assertEquals(List.of("platform"), matches("^  ([\\w-]+):$", jobs));
        assertEquals(List.of("linux-x64", "linux-aarch64", "macos-aarch64", "windows-x64"),
                matches("^          - target: ([\\w-]+)$", jobs));
        assertFalse(jobs.contains("uses: ./.github/workflows/"));
    }

    @Test
    void linuxSharesJavaBeforeWeavingAndPackagesAfterPeerVerification() {
        inOrder("trialJavaBundle", "name: shared-java", "git worktree add", "-Pgoldberry.nativeImage=true",
                "Run the native and renderer suites", "name: verified-", "Wait for the three peer jobs to pass",
                "pattern: verified-*", "publishToMavenLocal");
        for (var module : List.of("media", "vector", "html")) {
            assertTrue(WORKFLOW.contains(":optional:" + module + ":testNativesJar"));
        }
    }

    @Test
    void mediaChecksGpuParityWithTheReferenceSampler() {
        inOrder(":optional:gpu:gpuTest", "GALLIVM_PERF=no_aos_sampling MESA_SHADER_CACHE_DISABLE=true",
                ":optional:media:gpuTest --rerun");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void nativeBuildsOverlapAndOneFailureFailsTheRunner(@TempDir Path dir) throws Exception {
        var cmake = dir.resolve("cmake");
        Files.writeString(cmake, """
                #!/usr/bin/env bash
                case "$2" in
                  optional/media/src/main/cmake)
                    read -r < "$TRIAL_WORK/gate"
                    exit 7 ;;
                  optional/vector/src/main/cmake)
                    echo started > "$TRIAL_WORK/gate"
                    mkdir -p "$TRIAL_WORK/vector-install/lib"
                    touch "$TRIAL_WORK/vector-install/lib/verified" ;;
                esac
                """);
        assertTrue(cmake.toFile().setExecutable(true));
        var script = Repository.root().resolve(".github/scripts/trial-natives.sh");
        var build = new ProcessBuilder("bash", "-c", "mkfifo gate && timeout 15s bash \"$1\" codecs",
                "trial", script.toString()).directory(dir.toFile());
        build.environment().put("PATH", dir + ":" + System.getenv("PATH"));
        build.environment().put("TARGET", "linux-x64");
        build.environment().put("TRIAL_WORK", dir.toString());
        build.environment().put("TRIAL_ARTIFACTS", dir.toString());
        assertEquals(1, build.start().waitFor());
        assertTrue(Files.exists(dir.resolve("vector-natives/linux-x64/verified")));
    }

    private static List<String> matches(String pattern, String text) {
        return Pattern.compile(pattern, Pattern.MULTILINE).matcher(text).results()
                .map(match -> match.group(1)).toList();
    }

    private static void inOrder(String... markers) {
        int position = 0;
        for (var marker : markers) {
            int found = WORKFLOW.indexOf(marker, position);
            assertTrue(found >= 0, "Expected the next workflow step to contain " + marker);
            position = found + marker.length();
        }
    }
}
