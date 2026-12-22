package dev.goldberry.build.ci;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.goldberry.build.repository.Repository;

/// Keep signing offline and the stable writer out of rehearsal and nightly measurement.
class CatalogPromotionWorkflowTest {
    private final String workflow = Repository.workflow("catalog-promotion.yml");
    private final String action = Repository.read(".github/actions/verify-catalog/action.yml");

    @Test
    void onlyExplicitPromotionOnTheDefaultBranchCanWrite() {
        assertTrue(workflow.contains("on:\n  workflow_dispatch:"));
        assertTrue(workflow.contains("default: rehearse"));
        assertFalse(workflow.contains("schedule:"));
        var jobs = workflow.split("\n  promote:\n");
        assertEquals(2, jobs.length);
        assertFalse(jobs[0].contains(": write"));
        assertTrue(jobs[1].contains("needs: rehearse"));
        assertTrue(jobs[1].contains("inputs.operation == 'promote'"));
        assertTrue(jobs[1].contains("github.repository == 'DigitalSmile/goldberry'"));
        assertTrue(jobs[1].contains("github.ref_type == 'branch'"));
        assertTrue(jobs[1].contains("github.ref_name == github.event.repository.default_branch"));
        assertTrue(jobs[1].contains("environment: toolchain-stable"));
        assertTrue(jobs[1].contains("group: goldberry-toolchain-stable"));
        assertTrue(jobs[1].contains("cancel-in-progress: false"));
        assertTrue(jobs[1].contains("packages: write"));
        assertTrue(jobs[1].contains(":promoteCrossCatalog"));
        assertFalse(Repository.workflow("toolchains.yml").contains(":promoteCrossCatalog"));
    }

    @Test
    void bothJobsRecheckThePinnedDecisionWithAnIndependentKey() {
        assertTrue(workflow.contains("GOLDBERRY_CATALOG_SHA256: ${{ inputs.digest }}"));
        assertEquals(2, workflow.lines().filter(line -> line.contains("uses: ./.github/actions/verify-catalog")).count());
        assertEquals(2, workflow.lines().filter(line -> line.contains("vars.GOLDBERRY_CATALOG_PUBLIC_KEY_BASE64")).count());
        assertTrue(action.contains(":verifyCrossCatalog"));
        assertFalse(action.contains("GITHUB_TOKEN:"));
        assertFalse(action.contains(":promoteCrossCatalog"));
        for (var source : new String[]{workflow, action}) {
            assertFalse(source.contains("PRIVATE_KEY"));
            assertFalse(source.contains(":signCrossCatalog"));
            assertFalse(source.contains(":stageCrossCatalog"));
            assertFalse(source.contains("continue-on-error: true"));
        }
    }
}
