package dev.goldberry.build.ci;

import dev.goldberry.build.repository.Repository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Keep the manual execution lane separate from publication and catalog promotion.
class CrossE2eWorkflowTest {
    private final String workflow = Repository.workflow("cross-e2e.yml");

    @Test
    void usesReadOnlyDispatchAndTheCheckoutPluginInBothJobs() {
        var setup = Repository.read(".github/actions/cross-jdk/action.yml");
        assertTrue(workflow.contains("on:\n  workflow_dispatch:"));
        assertTrue(workflow.contains("default: linux-aarch64"));
        assertTrue(workflow.contains("permissions:\n  contents: read"));
        assertEquals(2, workflow.lines().filter(line -> line.contains("uses: ./.github/actions/cross-jdk")).count());
        assertTrue(setup.contains(":native:gradle-plugin:jar"));
        assertTrue(setup.contains("version: '25.6.5.1'"));
        for (var source : new String[]{workflow, setup}) {
            assertFalse(source.contains(": write"));
            assertFalse(source.contains("secrets."));
            assertFalse(source.contains("publishCrossCatalog"));
            assertFalse(source.contains("promoteCrossCatalog"));
        }
    }

    @Test
    void transfersOnlyTheCheckedHandoffAndRunsTheNativeControlOnTheDestination() {
        var split = workflow.indexOf("\n  verify:");
        assertTrue(split > 0);
        var builds = workflow.substring(0, split);
        var checks = workflow.substring(split);
        assertTrue(builds.contains("fromJSON(needs.plan.outputs.builds)"));
        assertTrue(builds.contains("goldberryCrossCompile e2eInputs"));
        assertTrue(builds.contains("path: native/cross/e2e/build/handoff/"));
        assertFalse(builds.contains("cross_e2e.py verify"));
        assertTrue(checks.contains("fromJSON(needs.plan.outputs.checks)"));
        assertTrue(checks.contains("test nativeDistribution e2eInputs"));
        assertTrue(checks.contains("pattern: counter-*-to-${{ matrix.target }}"));
        assertTrue(checks.contains("cross_e2e.py verify"));
        assertFalse(checks.contains("goldberryCrossCompile"));
    }
}
