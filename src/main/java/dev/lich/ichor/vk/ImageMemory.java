package dev.lich.ichor.vk;

import dev.lich.ichor.lwjgl.vulkan.VkMemoryRequirements;

import java.util.ArrayList;
import java.util.List;

import static dev.lich.ichor.lwjgl.vulkan.VK10.*;

/**
 * Video memory for images, in blocks that many textures share: a modded game has thousands of small
 * textures, more than drivers allow allocations. Big images get an allocation of their own.
 */
final class ImageMemory {
    private static final long BLOCK = 64L << 20;
    private static final long OWN_ALLOCATION = 16L << 20;

    /** Where an image's memory is: bind it at {@link #offset} of {@link #memory}. */
    static final class Allocation {
        final long memory;
        final long offset;
        final long size;
        private final Block block;

        private Allocation(long memory, long offset, long size, Block block) {
            this.memory = memory;
            this.offset = offset;
            this.size = size;
            this.block = block;
        }
    }

    private static final class Block {
        final long memory;
        final int type;
        final FreeList free = new FreeList(BLOCK);

        Block(long memory, int type) {
            this.memory = memory;
            this.type = type;
        }
    }

    private final Device gpu;
    private final List<Block> blocks = new ArrayList<>();

    ImageMemory(Device gpu) {
        this.gpu = gpu;
    }

    Allocation allocate(VkMemoryRequirements requirements) {
        int type = gpu.memoryType(requirements.memoryTypeBits(), VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if (type < 0) {
            type = gpu.memoryType(requirements.memoryTypeBits(), 0);
        }
        long size = requirements.size();
        if (size >= OWN_ALLOCATION) {
            return new Allocation(gpu.allocate(size, type), 0, size, null);
        }
        for (Block block : blocks) {
            if (block.type == type) {
                long offset = block.free.allocate(size, requirements.alignment());
                if (offset >= 0) {
                    return new Allocation(block.memory, offset, size, block);
                }
            }
        }
        Block block = new Block(gpu.allocate(BLOCK, type), type);
        blocks.add(block);
        return new Allocation(block.memory, block.free.allocate(size, requirements.alignment()), size, block);
    }

    /** Gives the memory back. Only once the image is destroyed. */
    void release(Allocation allocation) {
        Block block = allocation.block;
        if (block == null) {
            vkFreeMemory(gpu.device, allocation.memory, null);
            return;
        }
        block.free.release(allocation.offset, allocation.size);
        if (block.free.isEmpty(BLOCK) && blocks.size() > 1) {
            blocks.remove(block);
            vkFreeMemory(gpu.device, block.memory, null);
        }
    }

    void destroy() {
        for (Block block : blocks) {
            vkFreeMemory(gpu.device, block.memory, null);
        }
        blocks.clear();
    }
}
