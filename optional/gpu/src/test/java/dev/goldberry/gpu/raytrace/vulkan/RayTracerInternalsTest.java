package dev.goldberry.gpu.raytrace.vulkan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.goldberry.natives.vulkan.VulkanInstance;
import dev.goldberry.natives.vulkan.layout.VkConstants;
import dev.goldberry.natives.vulkan.result.VulkanException;

@DisplayName("The Vulkan ray tracing device")
class RayTracerInternalsTest {

    @Nested
    @DisplayName("the device")
    class Devices {

        private static RayDevice.Candidate candidate(int index, String name, int type) {
            return new RayDevice.Candidate(index, name, type, true, true, 0);
        }

        private final List<RayDevice.Candidate> machine = List.of(
                candidate(0, "llvmpipe (LLVM 21.1.8, 256 bits)", VkConstants.VK_PHYSICAL_DEVICE_TYPE_CPU),
                candidate(1, "NVIDIA GeForce GTX 1660 Ti", VkConstants.VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU),
                new RayDevice.Candidate(
                        2, "Old GPU", VkConstants.VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU, false, false, 0));

        @Test
        @DisplayName("is the discrete GPU before the CPU, unless one is named")
        void chooses() {
            assertEquals(
                    "NVIDIA GeForce GTX 1660 Ti",
                    RayDevice.choose(machine, null).orElseThrow().name());
            assertEquals(
                    "NVIDIA GeForce GTX 1660 Ti",
                    RayDevice.choose(machine, " ").orElseThrow().name());
            assertEquals(
                    "llvmpipe (LLVM 21.1.8, 256 bits)",
                    RayDevice.choose(machine, "LLVMPIPE").orElseThrow().name());
            assertEquals(Optional.empty(), RayDevice.choose(machine, "old gpu"), "named, and unusable");
        }

        @Test
        @DisplayName("says why none was chosen, device by device")
        void refusals() {
            assertEquals("no Vulkan device", RayDevice.refusal(List.of(), null));
            assertTrue(RayDevice.refusal(machine, "old").startsWith("Old GPU has no VK_KHR_acceleration_structure"));
            assertTrue(RayDevice.refusal(machine, "amd").contains("named like 'amd'"));
            var noQueue = new RayDevice.Candidate(0, "Odd", 1, true, true, -1);
            assertEquals("Odd has no queue that computes", noQueue.refusal());
            var noFeatures = new RayDevice.Candidate(0, "Half", 1, true, false, 0);
            assertEquals("Half has the extensions but not their features", noFeatures.refusal());
        }

        @Test
        @DisplayName("refuses lavapipe at 128-bit vectors, whose builds crash, and takes it at 256")
        void lavapipeAt128Bits() {
            var arm = "llvmpipe (LLVM 20.1.2, 128 bits)";
            assertTrue(RayDevice.buildsCrash(arm));
            assertFalse(RayDevice.buildsCrash("llvmpipe (LLVM 21.1.8, 256 bits)"));
            assertFalse(RayDevice.buildsCrash("NVIDIA GeForce GTX 1660 Ti"));
            var lavapipe = candidate(0, arm, VkConstants.VK_PHYSICAL_DEVICE_TYPE_CPU);
            assertFalse(lavapipe.usable());
            assertTrue(lavapipe.refusal().contains("128-bit"), lavapipe.refusal());
            assertEquals(Optional.empty(), RayDevice.choose(List.of(lavapipe), "llvmpipe"), "named, and refused");
            assertTrue(RayDevice.refusal(List.of(lavapipe), null).startsWith(arm + " crashes the process"));
        }

        @Test
        @DisplayName(
                "takes the first memory type with every flag, or any it may live in when that is only a preference")
        void memoryTypes() {
            var local = VkConstants.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT;
            var host =
                    VkConstants.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VkConstants.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
            var types = List.of(
                    new VulkanInstance.MemoryType(0, local),
                    new VulkanInstance.MemoryType(1, host),
                    new VulkanInstance.MemoryType(2, local | host));
            assertEquals(0, RayDevice.chooseMemoryType(types, 0b111, local, true));
            assertEquals(1, RayDevice.chooseMemoryType(types, 0b111, host, true));
            assertEquals(2, RayDevice.chooseMemoryType(types, 0b100, host, true), "only type 2 is allowed");
            assertEquals(1, RayDevice.chooseMemoryType(types, 0b010, local, false), "a preference gives way");
            assertThrows(VulkanException.class, () -> RayDevice.chooseMemoryType(types, 0b001, host, true));
        }

        @Test
        @DisplayName("reads back through cached memory where there is some, and coherent memory where not")
        void readbackMemory() {
            var host = DeviceBuffer.HOST;
            var cached = host | VkConstants.VK_MEMORY_PROPERTY_HOST_CACHED_BIT;
            var local = VkConstants.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT;
            var discrete = List.of(
                    new VulkanInstance.MemoryType(0, local),
                    new VulkanInstance.MemoryType(1, host),
                    new VulkanInstance.MemoryType(2, cached));
            assertEquals(2, RayDevice.chooseReadbackMemoryType(discrete, 0b111), "cached first");
            assertEquals(
                    1, RayDevice.chooseReadbackMemoryType(discrete, 0b011), "coherent where cached is not allowed");
            assertThrows(VulkanException.class, () -> RayDevice.chooseReadbackMemoryType(discrete, 0b001));
        }

        @Test
        @DisplayName("rounds sizes up to an alignment")
        void align() {
            assertEquals(64, DeviceBuffer.align(1, 64));
            assertEquals(64, DeviceBuffer.align(64, 64));
            assertEquals(96, DeviceBuffer.align(65, 32));
            assertEquals(7, DeviceBuffer.align(7, 1));
            assertEquals(0, DeviceBuffer.align(0, 256));
        }
    }
}
