package dev.goldberry.build.ci;

import dev.goldberry.build.repository.Repository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Keep the manual execution lane separate from publication and catalog promotion.
class CrossE2eWorkflowTest {
    private final String workflow = Repository.workflow("cross-e2e.yml");
    private final String route = Repository.read(".github/actions/cross-target/action.yml");
    private final String compile = Repository.read(".github/scripts/cross-compile.sh");
    private final String upload = Repository.read(".github/actions/cross-handoff/action.yml");
    private final String comparison = Repository.read(".github/actions/cross-verify/action.yml");

    @Test
    void usesReadOnlyDispatchAndTheCheckoutPluginInAllJobs() {
        var setup = Repository.read(".github/actions/cross-jdk/action.yml");
        assertTrue(workflow.contains("on:\n  workflow_dispatch:"));
        assertTrue(workflow.contains("default: linux-aarch64"));
        assertTrue(workflow.contains("permissions:\n  contents: read"));
        assertEquals(3, workflow.lines().filter(line -> line.contains("uses: ./.github/actions/cross-jdk")).count());
        assertTrue(setup.contains(":native:gradle-plugin:jar"));
        assertTrue(setup.contains("version: '25.6.5.1'"));
        for (var source : new String[]{workflow, setup, route, compile, upload, comparison}) {
            assertFalse(source.contains(": write"));
            assertFalse(source.contains("secrets."));
            assertFalse(source.contains("publishCrossCatalog"));
            assertFalse(source.contains("promoteCrossCatalog"));
        }
    }

    @Test
    void waitsForTheMatchingSnapshotBeforeResolvingDependencies() {
        var plan = workflow.substring(workflow.indexOf("\n  plan:"), workflow.indexOf("\n  build:"));
        assertTrue(plan.contains("actions: read"));
        assertTrue(plan.contains("checks: read"));
        assertTrue(plan.contains("gh run list --workflow snapshot.yml --commit \"$GITHUB_SHA\""));
        assertTrue(plan.contains("gh run watch \"$snapshot\" --exit-status"));
    }

    @Test
    void schedulesOnlyTheAppleSiliconImageSelectedByThePlanner() {
        assertTrue(workflow.contains("options: [macos-26, macos-15]"));
        assertTrue(workflow.contains("default: macos-26"));
        assertTrue(workflow.contains("MACOS_RUNNER: ${{ inputs.macos_runner }}"));
        assertTrue(workflow.contains("runs-on: ${{ fromJSON(needs.plan.outputs.mac).runner }}"));
        assertTrue(workflow.contains("MAC_JOB_RESULT: ${{ needs.mac.result }}"));
    }

    @Test
    void keepsMacRoutesIndependentOnOneRunner() {
        var mac = workflow.substring(workflow.indexOf("\n  mac:"), workflow.indexOf("\n  verify:"));
        assertTrue(mac.contains("needs: [plan, build]"));
        assertTrue(mac.contains("if: env.HOST_IDS != ''"));
        assertTrue(mac.contains("uses: ./.github/actions/cross-verify"));
        assertTrue(mac.contains("!cancelled() && steps.setup.outcome == 'success' && env.TARGET_IDS != ''"));
        assertEquals(4, mac.lines().filter(line -> line.contains("uses: ./.github/actions/cross-target")).count());
        assertTrue(mac.contains("steps.tools.outcome == 'success' && inputs.profile == 'counter-batch'"));
        assertTrue(mac.contains("target: ${{ env.TARGET_IDS }}"));
        for (var target : new String[]{"linux-x64", "linux-aarch64", "windows-x64"}) {
            assertTrue(mac.contains("!cancelled() && steps.tools.outcome == 'success' "
                    + "&& inputs.profile != 'counter-batch' && contains(env.TARGET_IDS, '"
                    + target + "')"));
            assertTrue(mac.contains("target: " + target));
        }
        assertFalse(workflow.contains("continue-on-error: true"));
        assertTrue(compile.contains("tools=\"build/tools/$target\""));
        assertTrue(upload.contains("name: ${{ env.E2E_APP }}-${{ env.HOST_ID }}-to-${{ inputs.target }}"));
    }

    @Test
    void exercisesOfflineMultiTargetBuildsAndVisibleShowcaseProfiles() {
        assertTrue(workflow.contains("options: [counter, counter-batch, showcase-cpu, showcase-gpu]"));
        assertEquals(3, workflow.lines().filter(line -> line.contains("E2E_PROJECT: ${{ needs.plan.outputs.project }}")).count());
        assertTrue(route.contains("bash .github/scripts/cross-compile.sh"));
        assertTrue(compile.contains("-Pgoldberry.targets=$TARGET_IDS"));
        assertTrue(compile.contains("--offline --continue"));
        assertTrue(compile.contains("goldberryCrossCompile e2eInputs --dry-run"));
        assertTrue(compile.contains("Configuration cache entry reused."));
        for (var target : new String[]{"linux-x64", "linux-aarch64", "windows-x64", "macos-aarch64"}) {
            assertTrue(route.contains("contains(inputs.target, '" + target + "')"));
            assertTrue(route.contains("target: " + target));
        }
        assertTrue(comparison.contains("xvfb-run"));
        assertTrue(comparison.contains("VK_DRIVER_FILES="));
        assertFalse(comparison.contains("dummy"));
    }

    @Test
    void skipsEmptyGroupsBeforeExpandingTheMatrices() {
        assertTrue(workflow.contains("if: needs.plan.outputs.builds != ''"));
        for (var group : new String[]{"mac", "checks"}) {
            assertTrue(workflow.contains("!cancelled() && needs.plan.result == 'success' && needs.plan.outputs."
                    + group + " != ''"));
        }
        assertTrue(workflow.contains("needs: [plan, build, mac]"));
    }

    @Test
    void transfersOnlyTheCheckedHandoffAndRunsTheNativeControlOnTheDestination() {
        var builds = workflow.substring(workflow.indexOf("\n  build:"), workflow.indexOf("\n  mac:"));
        var checks = workflow.substring(workflow.indexOf("\n  verify:"));
        assertTrue(builds.contains("fromJSON(needs.plan.outputs.builds)"));
        assertTrue(builds.contains("uses: ./.github/actions/cross-target"));
        assertFalse(builds.contains("uses: ./.github/actions/cross-verify"));
        assertTrue(compile.contains("goldberryCrossCompile e2eInputs"));
        assertTrue(upload.contains("path: ${{ env.E2E_PROJECT }}/build/handoff/${{ inputs.target }}/"));
        assertFalse(compile.contains("cross_e2e.py verify"));
        assertTrue(checks.contains("fromJSON(needs.plan.outputs.checks)"));
        assertTrue(checks.contains("uses: ./.github/actions/cross-verify"));
        assertTrue(comparison.contains("test nativeDistribution e2eInputs"));
        assertTrue(comparison.contains("pattern: ${{ env.E2E_APP }}-*-to-${{ inputs.target }}"));
        assertTrue(comparison.contains("cross_e2e.py verify"));
        assertFalse(checks.contains("uses: ./.github/actions/cross-target"));
        assertFalse(comparison.contains("goldberryCrossCompile"));
    }
}
