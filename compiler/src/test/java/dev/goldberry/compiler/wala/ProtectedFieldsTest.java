package dev.goldberry.compiler.wala;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ssa.SSAFieldAccessInstruction;
import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSANewInstruction;

import dev.goldberry.compiler.wala.analysis.LiveReferences;
import dev.goldberry.compiler.wala.exceptions.ExceptionHandlers;
import dev.goldberry.compiler.wala.input.ProtectedFields;

class ProtectedFieldsTest {
    static class Owner {
        static long value = 1;
        static int $gb$field$0() { return 4; }
    }

    static class Derived extends Owner {
        static int unused = 42;
    }

    static class Other {
        static int inherited() { return Sample.$gb$field$0(); }
    }

    static class Sample extends Owner {
        static int run(int x, int y) {
            var saved = new int[x];
            try {
                Derived.value = x;
                saved = new int[y];
                return (int) Derived.value + Other.inherited();
            } catch (LinkageError _) {
                return saved[0];
            }
        }
    }

    private static <T extends SSAInstruction> List<T> operations(CGNode node, Class<T> type) {
        return Arrays.stream(node.getIR().getInstructions()).filter(type::isInstance).map(type::cast).toList();
    }

    @Test
    void preservesTheJarAndTheDeclaringClassAndLocalsOfEachAccess(@TempDir Path work) throws Exception {
        var path = work.resolve("fields.jar");
        try (var jar = new JarOutputStream(Files.newOutputStream(path))) {
            for (var type : List.of(Owner.class, Derived.class, Sample.class, Other.class)) {
                var name = type.getName().replace('.', '/') + ".class";
                jar.putNextEntry(new JarEntry(name));
                try (var input = type.getResourceAsStream("/" + name)) {
                    input.transferTo(jar);
                }
                jar.closeEntry();
            }
        }
        var original = Files.readAllBytes(path);
        try (var jar = new JarFile(path.toFile())) {
            var program = WalaMain.graph(path, jar, Sample.class.getName() + ".run(II)I");
            var entry = program.entry();
            var calls = operations(entry, SSAInvokeInstruction.class);
            var arrays = operations(entry, SSANewInstruction.class);
            var handlers = new ExceptionHandlers(entry);
            var live = new LiveReferences(entry);
            assertEquals(3, calls.size());
            var other = program.target(entry, calls.getLast());
            var inherited = program.target(other, operations(other, SSAInvokeInstruction.class).getFirst());
            assertFalse(ProtectedFields.isAccessor(inherited.getMethod()));
            assertEquals(Owner.class.getName() + ".$gb$field$0()I", inherited.getMethod().getSignature());
            assertTrue(handlers.handler(calls.getFirst(), 7).iteratePhis().hasNext());
            for (int i = 0; i < 2; i++) {
                var call = calls.get(i);
                var accessor = program.target(entry, call);
                assertTrue(ProtectedFields.isAccessor(accessor.getMethod()));
                var field = operations(accessor, SSAFieldAccessInstruction.class).getFirst();
                assertEquals(Owner.class.getName() + ".<clinit>()V",
                        program.initializer(program.field(field).getDeclaringClass()).getMethod().getSignature());
                assertArrayEquals(new int[]{arrays.get(i).getDef()}, live.across(call));
            }
        }
        assertArrayEquals(original, Files.readAllBytes(path));
    }
}
