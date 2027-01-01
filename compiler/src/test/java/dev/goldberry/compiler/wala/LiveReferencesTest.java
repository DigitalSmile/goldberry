package dev.goldberry.compiler.wala;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.SSAArrayLoadInstruction;
import com.ibm.wala.ssa.SSAGetInstruction;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSANewInstruction;

import dev.goldberry.compiler.wala.analysis.LiveReferences;

class LiveReferencesTest {
    static class Tables {
        static final int[] VALUES = new int[1];
    }

    static class Sample {
        static int tokens(int x, int n) {
            Class<?> type = x == 0 ? Integer.TYPE : Long.TYPE;
            var array = new byte[n];
            return type == null ? 0 : array.length;
        }

        static int metadata(int x, int n) {
            Class<?> type = x == 0 ? Sample.class : int[][].class;
            var module = type.getModule();
            var loader = type.getClassLoader();
            var array = new byte[n];
            return module == null || type == null || loader == null ? 0 : array.length;
        }

        static int branch(int x, int n) {
            var first = new int[n];
            var selected = x == 0 ? first : new int[n];
            var other = new int[n];
            return selected[0] + other[0];
        }

        static int swap(int x, int n) {
            var a = new int[n];
            var b = new int[n];
            a[0] = x;
            for (int i = 0; i < n; i++) {
                var temp = a;
                a = b;
                b = temp;
                var scratch = new int[n];
                scratch[0] = i;
            }
            return a[0] - b[0];
        }

        static int transfer(int x, int n) {
            var a = new int[n];
            a[0] = x;
            return helper(a, null, n);
        }

        static int helper(int[] a, int[] unused, int n) {
            int saved = a[0];
            var replacement = new int[n];
            return saved + replacement[0];
        }

        static int[] create(int n) { return new int[n]; }

        static int fields(int x, int n) {
            var local = create(n);
            var table = Tables.VALUES;
            var other = new int[n];
            return local[0] + table[0] + other[0];
        }
    }

    private static Program program(String method) throws Exception {
        var classes = Path.of(Sample.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        return WalaMain.graph(classes, null, Sample.class.getName() + "." + method + "(II)I");
    }

    private static List<SSAInstruction> sites(CGNode node) {
        return Arrays.stream(node.getIR().getInstructions()).filter(op -> op instanceof SSANewInstruction
                || op instanceof SSAInvokeInstruction || op instanceof SSAGetInstruction).toList();
    }

    @Test
    void keepsPrimitiveClassTokensOutOfTheRootChainAndTextOperations() throws Exception {
        var node = program("tokens").entry();
        var live = new LiveReferences(node);
        int token = node.getIR().iteratePhis().next().getDef();
        assertTrue(live.permanent(token));
        assertFalse(live.text(token));
        assertEquals(0, live.capacity());
    }

    @Test
    void keepsLiteralsModulesAndLoadersOutOfTracedSlots() throws Exception {
        var node = program("metadata").entry();
        var live = new LiveReferences(node);
        assertTrue(live.permanent(node.getIR().iteratePhis().next().getDef()));
        for (var site : sites(node))
            if (site instanceof SSAInvokeInstruction call) assertTrue(live.permanent(call.getReturnValue(0)));
        assertEquals(0, live.capacity());
    }

    @Test
    void keepsOnlyTheSelectedAliasAfterTheJoin() throws Exception {
        var node = program("branch").entry();
        var live = new LiveReferences(node);
        var sites = sites(node);
        int selected = node.getIR().iteratePhis().next().getDef();
        assertEquals(1, live.capacity());
        assertEquals(0, live.across(sites.get(1)).length);
        assertArrayEquals(new int[]{selected}, live.across(sites.getLast()));
    }

    @Test
    void keepsBothLoopCarriedArraysButDropsTheirOriginalNamesAndTheIntegerPhi() throws Exception {
        var node = program("swap").entry();
        var live = new LiveReferences(node);
        var sites = sites(node);
        var arrays = Arrays.stream(node.getIR().getInstructions()).filter(SSAArrayLoadInstruction.class::isInstance)
                .mapToInt(op -> op.getUse(0)).sorted().toArray();
        assertEquals(2, live.capacity());
        assertArrayEquals(new int[]{sites.getFirst().getDef()}, live.across(sites.get(1)));
        assertArrayEquals(arrays, live.across(sites.getLast()));
    }

    @Test
    void transfersTheArgumentToTheCalleeUntilItsLastUse() throws Exception {
        var program = program("transfer");
        var caller = program.entry();
        var helper = program.target(caller, (SSAInvokeInstruction) sites(caller).getLast());
        assertEquals(0, new LiveReferences(caller).capacity());
        var live = new LiveReferences(helper);
        assertEquals(1, live.capacity());
        assertArrayEquals(new int[]{helper.getIR().getParameter(0)}, live.atEntry());
        assertEquals(0, live.across(sites(helper).getFirst()).length);
    }

    @Test
    void preservesAReturnedArrayAcrossInitializationAndAFieldReadAcrossAllocation() throws Exception {
        var node = program("fields").entry();
        var live = new LiveReferences(node);
        var sites = sites(node);
        int returned = sites.getFirst().getDef();
        int field = sites.get(1).getDef();
        assertEquals(2, live.capacity());
        assertEquals(0, live.across(sites.getFirst()).length);
        assertArrayEquals(new int[]{returned}, live.across(sites.get(1)));
        assertArrayEquals(new int[]{returned, field}, live.across(sites.getLast()));
    }
}
