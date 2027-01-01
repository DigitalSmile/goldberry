package dev.goldberry.compiler.wala;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.SSABinaryOpInstruction;
import com.ibm.wala.ssa.SSAGetInstruction;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.ssa.SSAPutInstruction;
import com.ibm.wala.ssa.SSAReturnInstruction;
import com.ibm.wala.ssa.SSAThrowInstruction;
import com.ibm.wala.types.TypeReference;

class ExceptionHandlersTest {
    static class Broken {
        static int value = Sample.divide(1, 0);
        static int read() { return value; }
    }

    static class Saved {
        static ArithmeticException failure;
    }

    static class Sample {
        static int divide(int x, int y) { return x / y; }

        static int ordered(int x, int y) {
            try {
                return Broken.read();
            } catch (ArithmeticException _) {
                return 2;
            } catch (IndexOutOfBoundsException | NullPointerException _) {
                return 3;
            } catch (RuntimeException _) {
                return 4;
            } catch (OutOfMemoryError _) {
                return 5;
            } catch (LinkageError _) {
                return 7;
            }
        }

        static int directRead(int x, int y) {
            try {
                return Broken.value;
            } catch (ExceptionInInitializerError _) {
                return x;
            }
        }

        static int[] allocate(int n) { return new int[n]; }

        static int replace(int x, int y) {
            var a = new int[x];
            try {
                a = allocate(y);
                return x / y;
            } catch (Exception _) {
                var scratch = new int[x];
                return a[0] + scratch[0];
            }
        }

        static int rethrow(int x, int y) {
            try {
                return x / y;
            } finally {
                allocate(x);
            }
        }

        static int explicit(int x, int y) {
            Saved.failure = new ArithmeticException();
            var failure = Saved.failure;
            allocate(x);
            throw failure;
        }
    }

    private static CGNode entry(String method) throws Exception {
        var classes = Path.of(Sample.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        return WalaMain.graph(classes, null, Sample.class.getName() + "." + method + "(II)I").entry();
    }

    private static <T extends SSAInstruction> List<T> operations(CGNode node, Class<T> type) {
        return Arrays.stream(node.getIR().getInstructions()).filter(type::isInstance).map(type::cast).toList();
    }

    @Test
    void dispatchesInTableOrderIncludingMultiCatchAndInitializationErrors() throws Exception {
        var node = entry("ordered");
        var call = operations(node, SSAInvokeInstruction.class).getFirst();
        var handlers = new ExceptionHandlers(node);
        int[] expected = {2, 3, 4, 5, 3, 7, 7};
        for (int status = 2; status <= 8; status++) {
            var target = handlers.handler(call, status);
            assertTrue(target.isCatchBlock());
            var result = (SSAReturnInstruction) target.getLastInstruction();
            assertEquals(expected[status - 2], node.getIR().getSymbolTable().getIntValue(result.getResult()));
        }
    }

    @Test
    void refusesToInventAnEdgeWhenWalaOmitsAProtectedStaticRead() throws Exception {
        var node = entry("directRead");
        var read = operations(node, SSAGetInstruction.class).getFirst();
        var handlers = new ExceptionHandlers(node);
        assertNull(handlers.handler(read, 8));
        var error = assertThrows(IllegalArgumentException.class, () -> handlers.handler(read, 7));
        assertTrue(error.getMessage().contains("at bytecode"), error::getMessage);
    }

    @Test
    void usesTheOldLocalWhenReplacementThrowsAndTheNewOneForALaterFailure() throws Exception {
        var node = entry("replace");
        var arrays = operations(node, SSANewInstruction.class);
        var call = operations(node, SSAInvokeInstruction.class).getFirst();
        var divide = operations(node, SSABinaryOpInstruction.class).getFirst();
        var handlers = new ExceptionHandlers(node);
        var target = handlers.handler(call, 4);
        assertEquals(target, handlers.handler(divide, 2));
        assertNull(handlers.handler(call, 5));
        var roots = new LiveReferences(node);
        assertArrayEquals(new int[]{arrays.getFirst().getDef()}, roots.across(call));
        assertArrayEquals(new int[]{call.getDef()}, roots.across(divide));
        assertArrayEquals(new int[]{target.iteratePhis().next().getDef()}, roots.across(arrays.getLast()));
    }

    @Test
    void keepsTheCaughtReferenceWhileFinallyCallsAnAllocatingHelper() throws Exception {
        var node = entry("rethrow");
        var divide = operations(node, SSABinaryOpInstruction.class).getFirst();
        var handlers = new ExceptionHandlers(node);
        var target = handlers.handler(divide, 2);
        assertEquals(target, handlers.handler(divide, 5));
        var caught = node.getIR().iterateCatchInstructions().next();
        var rethrow = operations(node, SSAThrowInstruction.class).getFirst();
        assertEquals(caught.getDef(), rethrow.getUse(0));
        assertNull(handlers.handler(rethrow, 2));
        var roots = new LiveReferences(node);
        assertEquals(0, roots.across(divide).length);
        assertArrayEquals(new int[]{caught.getDef()}, roots.across(target.getLastInstruction()));
    }

    @Test
    void keepsTheThrowableWhileInitializingItsFieldOwnerAndAfterReadingIt() throws Exception {
        var node = entry("explicit");
        var allocation = operations(node, SSANewInstruction.class).getFirst();
        assertEquals(2, ExceptionHandlers.status(allocation.getConcreteType()));
        assertEquals(0, ExceptionHandlers.status(TypeReference.JavaLangRuntimeException));
        var roots = new LiveReferences(node);
        var store = operations(node, SSAPutInstruction.class).getFirst();
        var get = operations(node, SSAGetInstruction.class).getFirst();
        var call = operations(node, SSAInvokeInstruction.class).getLast();
        assertArrayEquals(new int[]{allocation.getDef()}, roots.across(store));
        assertArrayEquals(new int[]{get.getDef()}, roots.across(call));
    }
}
