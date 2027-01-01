package dev.goldberry.compiler.wala;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.ibm.wala.ssa.SSAFieldAccessInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.types.FieldReference;

import dev.goldberry.compiler.wala.analysis.HeapAnalysis;

class ProgramTest {
    static class Seed {
        static int value = 7;
    }

    static class SharedDestination {
        static final int[] SHARED = {1};
        static Throwable[] missing;
        static int read(int x, int y) { return missing[x] == null ? x : y; }
        static int copy(int x, int y) {
            int[] destination = x == 0 ? SHARED : new int[1];
            System.arraycopy(new int[]{y}, 0, destination, 0, 1);
            return SHARED[0];
        }
    }

    static class ArraysInHelpers {
        static int atLimit(int x, int y) { return (new int[2047])[x] + lookup(y); }
        static int overLimit(int x, int y) { return (new int[2048])[x] + lookup(y); }
        static int lookup(int index) { return (new int[2047])[index]; }
    }

    static class Bias {
        static final int SMALL = -13;
        static final long LARGE = 1L << 50;
        static final int VALUE = twice(Seed.value);
        static int twice(int n) { return n + n; }
    }

    static class Inherited extends Bias {
        static int unused = 3;
    }

    static class Recursive {
        static int value = recurse();
        static int recurse() { return recurse(); }
    }

    static class Read {
        static int run(int x, int y) { return y == 0 ? x : x + Inherited.VALUE; }
        static int recursive(int x, int y) { return Recursive.value; }
    }

    static class Mirrors {
        static class Wrapper {
            static final Class<?> TYPE = boolean.class;
        }

        static int run(int x, int y) {
            Class<?> other = x == 0 ? char.class : float.class;
            return Wrapper.TYPE == other ? x : y;
        }
    }

    interface Shared {
        int VALUE = Bias.twice(2);
        default int shared() { return VALUE; }
    }

    interface Left extends Shared {
        int LEFT = Bias.twice(3);
        default int left() { return LEFT; }
        static int run(int x, int y) { return x + y; }
    }

    interface Right extends Shared {
        int RIGHT = Bias.twice(4);
        default int right() { return RIGHT; }
    }

    interface Passive {
        int IGNORED = Recursive.value;
        private static int hidden() { return IGNORED; }
    }

    interface PrivateMethod {
        int VALUE = Bias.twice(5);
        private int hidden() { return VALUE; }
    }

    static class Child extends Seed implements Left, Passive, PrivateMethod, Right {
        static int run(int x, int y) { return x + y; }
    }

    static class Conflict extends Bias implements Shared {
        static int run(int x, int y) { return x + y; }
    }

    static class One {
        static int value = Two.value + 1;
    }

    static class Two {
        static int value = One.value + 1;
    }

    static class Choice {
        static int run(int x, int y) { return x == 0 ? One.value : Two.value; }
    }

    private static Program program(String entry) throws Exception {
        var classes = Path.of(ProgramTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        return WalaMain.graph(classes, null, entry + "(II)I");
    }

    @Test
    void followsTheJdkBodyAndInitializerUpToTheNativeLeaf() throws Exception {
        var program = program(WalaMainTest.Example.class.getName() + ".library");
        var graph = program.graph();
        assertEquals(Set.of(program.entry()), Set.copyOf(graph.getEntrypointNodes()));
        var rotate = graph.getSuccNodes(program.entry()).next();
        assertEquals("java.lang.Integer.rotateLeft(II)I", rotate.getMethod().getSignature());
        var owner = rotate.getMethod().getDeclaringClass();
        assertFalse(Program.application(owner));
        var initializer = program.initializer(owner);
        assertEquals(List.of(program.entry(), rotate, initializer), program.nodes());
        assertEquals("java.lang.Integer.<clinit>()V", initializer.getMethod().getSignature());
        var lookup = graph.getSuccNodes(initializer).next();
        assertTrue(lookup.getMethod().isNative());
        assertEquals("java.lang.Class.getPrimitiveClass(Ljava/lang/String;)Ljava/lang/Class;",
                lookup.getMethod().getSignature());
        assertFalse(HeapAnalysis.requiresHeap(program));
    }

    @Test
    void readsPrimitiveMirrorsWithoutBypassingApplicationTypeFields() throws Exception {
        var program = program(Mirrors.class.getName() + ".run");
        assertEquals(Set.of(Mirrors.class.getName() + ".run(II)I", Mirrors.Wrapper.class.getName() + ".<clinit>()V",
                        "java.lang.Character.<clinit>()V", "java.lang.Float.<clinit>()V"),
                program.nodes().stream().map(node -> node.getMethod().getSignature()).collect(Collectors.toSet()));
        assertFalse(HeapAnalysis.requiresHeap(program));
    }

    @Test
    void keepsTheEntryInTheApplication() {
        var error = assertThrows(IllegalArgumentException.class, () -> program("java.lang.Integer.rotateLeft"));
        assertTrue(error.getMessage().contains("Missing static application entry"), error::getMessage);
    }

    @Test
    void keepsOnlyProvenPrivatePrimitiveCopiesIndependent() throws Exception {
        assertFalse(HeapAnalysis.requiresHeap(program(ProgramEmissionTest.class.getName() + ".copy")));
        assertTrue(HeapAnalysis.requiresHeap(program(SharedDestination.class.getName() + ".copy")));
        assertTrue(HeapAnalysis.requiresHeap(program(SharedDestination.class.getName() + ".read")));
    }

    @Test
    void countsArrayLengthWordsAcrossHelpersBeforeSelectingStorage() throws Exception {
        var owner = ArraysInHelpers.class.getName();
        assertFalse(HeapAnalysis.requiresHeap(program(owner + ".atLimit")));
        assertTrue(HeapAnalysis.requiresHeap(program(owner + ".overLimit")));
    }

    @Test
    void reusesTheInitializerOutsideTheRequestedEntryWalk() throws Exception {
        var name = "dev.goldberry.image.qr.encoding.GaloisField";
        var program = program(name + ".multiply");
        var initializer = program.initializer(program.entry().getMethod().getDeclaringClass());
        assertEquals(name + ".multiply(II)I", program.entry().getMethod().getSignature());
        assertEquals(List.of(program.entry(), initializer), program.nodes());
        assertNotNull(initializer.getIR());
    }

    @Test
    void followsFieldOnlyUsesToTheDeclaringClassAndItsDependencies() throws Exception {
        var program = program(Read.class.getName() + ".run");
        assertEquals(Read.class.getName() + ".run(II)I", program.entry().getMethod().getSignature());
        var signatures = program.nodes().stream().map(n -> n.getMethod().getSignature()).collect(Collectors.toSet());
        assertEquals(Set.of(Read.class.getName() + ".run(II)I", Bias.class.getName() + ".<clinit>()V",
                Bias.class.getName() + ".twice(I)I", Seed.class.getName() + ".<clinit>()V"), signatures);
        var read = Arrays.stream(program.entry().getIR().getInstructions()).filter(SSAFieldAccessInstruction.class::isInstance)
                .map(SSAFieldAccessInstruction.class::cast).findFirst().orElseThrow();
        var field = program.field(read);
        var owner = field.getDeclaringClass();
        var initializer = program.initializer(owner);
        var call = Arrays.stream(initializer.getIR().getInstructions()).filter(SSAInvokeInstruction.class::isInstance)
                .map(SSAInvokeInstruction.class::cast).findFirst().orElseThrow();
        assertEquals(Bias.class.getName() + ".twice(I)I", program.target(initializer, call).getMethod().getSignature());
        for (var member : owner.getDeclaredStaticFields()) {
            var expected = switch (member.getName().toString()) {
                case "SMALL" -> OptionalLong.of(-13);
                case "LARGE" -> OptionalLong.of(1L << 50);
                default -> OptionalLong.empty();
            };
            assertEquals(expected, Program.constantValue(member));
        }
    }

    @Test
    void initializesTheSuperclassThenInterfacesWithConcreteInstanceMethods() throws Exception {
        var program = program(Child.class.getName() + ".run");
        var parents = Program.parents(program.entry().getMethod().getDeclaringClass());
        assertEquals(List.of(Seed.class, Shared.class, Left.class, PrivateMethod.class, Right.class).stream()
                        .map(c -> c.getName() + ".<clinit>()V").toList(),
                parents.stream().map(c -> program.initializer(c).getMethod().getSignature()).toList());
        assertTrue(Program.parents(parents.get(2)).isEmpty());
    }

    @Test
    void checksRecursionThroughNewlyDiscoveredInitializers() {
        var error = assertThrows(IllegalArgumentException.class, () -> program(Read.class.getName() + ".recursive"));
        assertTrue(error.getMessage().contains("Recursive calls"), error::getMessage);
    }

    @Test
    void rejectsUnknownLookupOptions() {
        var error = assertThrows(IllegalArgumentException.class,
                () -> WalaMain.main(new String[]{"target", "entry", "input", "output", "--other"}));
        assertEquals("Expected TARGET OWNER.METHOD(II)I INPUT NEW_DIRECTORY [--runtime-lookup]", error.getMessage());
    }

    @Test
    void rejectsMissingAncestryEvenWhenTheInterfaceHasNoRequiredParents() throws Exception {
        var classes = Path.of(Left.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var file = classes.resolve(Left.class.getName().replace('.', '/') + ".class");
        var error = assertThrows(IllegalArgumentException.class, () ->
                WalaMain.graph(file, null, Left.class.getName() + ".run(II)I"));
        assertTrue(error.getMessage().contains("Missing superinterface"), error::getMessage);
    }

    @Test
    void refusesABinaryReferenceWithConflictingInheritedDeclarations() throws Exception {
        var program = program(Conflict.class.getName() + ".run");
        var owner = program.entry().getMethod().getDeclaringClass();
        var field = FieldReference.findOrCreate(owner.getReference().getClassLoader(), owner.getName().toString(), "VALUE", "I");
        var read = owner.getClassLoader().getInstructionFactory().GetInstruction(0, 1, field);
        var error = assertThrows(IllegalArgumentException.class, () -> program.field(read));
        assertTrue(error.getMessage().contains("Ambiguous inherited field"), error::getMessage);
    }

    @Test
    void detectsInputDependentFirstUseOfCyclicInitializers() throws Exception {
        var program = program(Choice.class.getName() + ".run");
        assertTrue(program.hasInitializationCycle());
    }
}
