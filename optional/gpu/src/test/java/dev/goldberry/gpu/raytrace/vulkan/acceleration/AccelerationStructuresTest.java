package dev.goldberry.gpu.raytrace.vulkan.acceleration;

import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.foreign.Arena;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.goldberry.gpu.raytrace.Instance;
import dev.goldberry.gpu.raytrace.SceneGeometry;
import dev.goldberry.gpu.raytrace.Transform;
import dev.goldberry.gpu.raytrace.TriangleMesh;
import dev.goldberry.gpu.raytrace.Vector3;
import dev.goldberry.natives.vulkan.layout.VkConstants;
import dev.goldberry.natives.vulkan.layout.VkStructs;

@DisplayName("Vulkan acceleration structures")
class AccelerationStructuresTest {

    @Nested
    @DisplayName("an update's meshes")
    class UpdatedMeshes {

        @Test
        @DisplayName("are found among the built ones by identity, in any order and number")
        void found() {
            var a = TriangleMesh.of(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0}, new int[] {0, 1, 2});
            var b = TriangleMesh.of(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0}, new int[] {0, 1, 2});
            var geometry = new SceneGeometry(List.of(
                    Instance.of(b, Transform.IDENTITY, 1),
                    Instance.of(a, Transform.IDENTITY, 2),
                    Instance.of(b, Transform.translation(new Vector3(1, 0, 0)), 3)));
            assertArrayEquals(new int[] {1, 0, 1}, AccelerationScene.meshIndices(List.of(a, b), geometry));
        }

        @Test
        @DisplayName("refuse a mesh the scene was not built with, even one of equal triangles")
        void refused() {
            var a = TriangleMesh.of(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0}, new int[] {0, 1, 2});
            var twin = TriangleMesh.of(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0}, new int[] {0, 1, 2});
            var geometry =
                    SceneGeometry.of(Instance.of(a, Transform.IDENTITY, 1), Instance.of(twin, Transform.IDENTITY, 9));
            var refusal = assertThrows(
                    IllegalArgumentException.class, () -> AccelerationScene.meshIndices(List.of(a), geometry));
            assertTrue(refusal.getMessage().contains("instance 9"), refusal.getMessage());
        }
    }

    @Nested
    @DisplayName("an instance's record")
    class Records {

        @Test
        @DisplayName("holds the transform row by row, the id and mask in one word, and the structure's address")
        void packs() {
            var mesh = TriangleMesh.of(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0}, new int[] {0, 1, 2});
            var transform = Transform.translation(new Vector3(1, 2, 3));
            try (var arena = Arena.ofConfined()) {
                var records = arena.allocate(InstanceRecords.SIZE * 2, 16);
                InstanceRecords.write(records, 1, new Instance(mesh, transform, 0xAB_CDEF, 0x0F), 0x1234_5678_9ABCL);
                var record = records.asSlice(InstanceRecords.SIZE, InstanceRecords.SIZE);
                assertEquals(64, InstanceRecords.SIZE);
                assertEquals(1, record.get(JAVA_FLOAT, 0));
                assertEquals(1, record.get(JAVA_FLOAT, 12), "m03, the move along x");
                assertEquals(2, record.get(JAVA_FLOAT, 28), "m13");
                assertEquals(3, record.get(JAVA_FLOAT, 44), "m23");
                assertEquals(0x0FAB_CDEF, record.get(JAVA_INT, 48), "id in the low 24 bits, mask in the top 8");
                assertEquals(
                        VkConstants.VK_GEOMETRY_INSTANCE_TRIANGLE_FACING_CULL_DISABLE_BIT_KHR << 24,
                        record.get(JAVA_INT, 52),
                        "both faces hit; the first hit group");
                assertEquals(0x1234_5678_9ABCL, record.get(JAVA_LONG, 56));
                assertEquals(0, records.get(JAVA_LONG, 56), "record 0 untouched");
                assertEquals(
                        VkStructs.VkAccelerationStructureInstanceKHR.accelerationStructureReference,
                        56,
                        "the generated layout agrees");
            }
        }
    }
}
