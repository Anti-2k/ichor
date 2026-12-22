package dev.lich.ichor.vk;

import dev.lich.ichor.lwjgl.vulkan.VkBufferCreateInfo;
import dev.lich.ichor.lwjgl.vulkan.VkMemoryRequirements;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;

import java.nio.LongBuffer;

import static dev.lich.ichor.lwjgl.vulkan.VK10.*;

/**
 * A Vulkan buffer with memory of its own: in video memory, or in memory the CPU maps for the buffer's whole life
 * and reaches through {@link #address}.
 */
final class GpuBuffer {
    /** Who writes the buffer and who reads it, which decides its memory. */
    enum Memory {
        /** Only the GPU touches it. */
        VIDEO,
        /**
         * The CPU writes it, the GPU reads it, perhaps every frame (display lists, the quad indices): video memory
         * the CPU can map if the device has plenty of it (see {@link Device#uploadMemoryType}), otherwise system
         * memory, which the GPU reads over the bus on each draw.
         */
        UPLOAD,
        /** The GPU writes it, the CPU reads it: system memory, cached if it can be, as CPU reads of video memory crawl. */
        READBACK
    }

    final long handle;
    final long memory;
    final long size;
    /** Where the buffer is mapped, or 0 for a buffer in video memory. */
    final long address;

    GpuBuffer(Device gpu, long size, int usage, Memory kind) {
        this.size = size;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkBufferCreateInfo info = VkBufferCreateInfo.calloc(stack).sType$Default()
                    .size(size).usage(usage).sharingMode(VK_SHARING_MODE_EXCLUSIVE);
            LongBuffer created = stack.mallocLong(1);
            Device.check(vkCreateBuffer(gpu.device, info, null, created), "vkCreateBuffer");
            handle = created.get(0);
            VkMemoryRequirements requirements = VkMemoryRequirements.malloc(stack);
            vkGetBufferMemoryRequirements(gpu.device, handle, requirements);
            int host = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
            memory = switch (kind) {
                // Video memory if there is such a type; integrated GPUs may only have host-visible ones.
                case VIDEO -> gpu.allocate(requirements, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, 0);
                case UPLOAD -> gpu.allocateUpload(requirements);
                case READBACK -> gpu.allocate(requirements, host | VK_MEMORY_PROPERTY_HOST_CACHED_BIT, host);
            };
            Device.check(vkBindBufferMemory(gpu.device, handle, memory, 0), "vkBindBufferMemory");
            if (kind != Memory.VIDEO) {
                PointerBuffer mapped = stack.mallocPointer(1);
                Device.check(vkMapMemory(gpu.device, memory, 0, VK_WHOLE_SIZE, 0, mapped), "vkMapMemory");
                address = mapped.get(0);
            } else {
                address = 0;
            }
        }
    }

    void destroy(Device gpu) {
        vkDestroyBuffer(gpu.device, handle, null);
        vkFreeMemory(gpu.device, memory, null);
    }
}
