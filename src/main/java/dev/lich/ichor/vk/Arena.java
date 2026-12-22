package dev.lich.ichor.vk;

import java.util.ArrayList;
import java.util.List;

import static dev.lich.ichor.lwjgl.vulkan.VK10.*;

/**
 * Memory for vertex data that stays: display lists (every chunk of the world is one). Big buffers shared out in
 * ranges, since each of thousands of chunk meshes can't have a Vulkan buffer and allocation of its own. The
 * buffers are host-visible, so a list is written in place when it's compiled, with no copy command that would
 * have to interrupt the frame's render pass; in video memory when the CPU can map enough of it, as every frame
 * draws them again ({@link GpuBuffer.Memory#UPLOAD}).
 *
 * <p>All lists are kept in one buffer as far as it can grow ({@link #MAX_BLOCK}): draws from different buffers
 * can't go to the GPU in one indirect call, and the game draws its chunks nearest first, not by where their
 * lists happen to be. When the buffer is full a buffer twice its size takes its place, the contents copied over by
 * the GPU ({@link Mover}), every range at the offset it had.
 */
public final class Arena {
    private static final long FIRST_BLOCK = 32L << 20;
    /** As far as a block grows; more than that (rare: about 30 million vertices) goes to further blocks. */
    private static final long MAX_BLOCK = 1L << 30;
    private static final int USAGE = VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK_BUFFER_USAGE_INDEX_BUFFER_BIT
            | VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT
            // Shader packs' programs read a chunk quad's other corners.
            | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;

    /** Copies a full block's contents to its bigger replacement, and destroys the old buffer once that's done. */
    interface Mover {
        void move(GpuBuffer from, GpuBuffer to, long bytes);
    }

    /** A range of a block. Its buffer may change as the block grows; its offset doesn't. */
    public static final class Range {
        public final long offset;
        public final long size;
        private final Block block;

        private Range(Block block, long offset, long size) {
            this.block = block;
            this.offset = offset;
            this.size = size;
        }

        /** The buffer to bind. */
        public long buffer() {
            return block.buffer.handle;
        }

        /** Where the CPU writes the range. */
        public long address() {
            return block.buffer.address + offset;
        }
    }

    private static final class Block {
        GpuBuffer buffer;
        final FreeList free;

        Block(GpuBuffer buffer) {
            this.buffer = buffer;
            this.free = new FreeList(buffer.size);
        }
    }

    private final Device gpu;
    private final Mover mover;
    private final List<Block> blocks = new ArrayList<>();

    Arena(Device gpu, Mover mover) {
        this.gpu = gpu;
        this.mover = mover;
    }

    /**
     * A range of {@code size} bytes. Every size the renderer asks for is a whole number of vertices, so as every range
     * is handed out at the start of a free one, every range starts at a vertex index of its block.
     */
    Range allocate(long size) {
        for (Block block : blocks) {
            long offset = block.free.allocate(size, 4);
            if (offset >= 0) {
                return new Range(block, offset, size);
            }
        }
        Block last = blocks.isEmpty() ? null : blocks.get(blocks.size() - 1);
        long grown = last == null ? 0 : Math.max(last.buffer.size * 2, last.buffer.size + size);
        if (last != null && grown <= MAX_BLOCK) {
            GpuBuffer old = last.buffer;
            GpuBuffer bigger = new GpuBuffer(gpu, grown, USAGE, GpuBuffer.Memory.UPLOAD);
            mover.move(old, bigger, old.size);
            last.buffer = bigger;
            last.free.release(old.size, grown - old.size);
            return new Range(last, last.free.allocate(size, 4), size);
        }
        Block block = new Block(new GpuBuffer(gpu, Math.max(FIRST_BLOCK, size), USAGE, GpuBuffer.Memory.UPLOAD));
        blocks.add(block);
        return new Range(block, block.free.allocate(size, 4), size);
    }

    /** Gives the range back. Only once no frame still draws from it. */
    void release(Range range) {
        Block block = range.block;
        block.free.release(range.offset, range.size);
        if (block.free.isEmpty(block.buffer.size) && blocks.size() > 1) {
            blocks.remove(block);
            block.buffer.destroy(gpu);
        }
    }

    boolean isEmpty() {
        return blocks.isEmpty();
    }

    /** The first block's buffer, the only one but in worlds of more vertices than a block takes. */
    long buffer() {
        return blocks.getFirst().buffer.handle;
    }

    /** For the statistics: how many blocks, and how much of them is in use. */
    String describe() {
        long size = 0;
        long used = 0;
        for (Block block : blocks) {
            size += block.buffer.size;
            used += block.buffer.size - block.free.available();
        }
        return blocks.size() + (blocks.size() == 1 ? " block, " : " blocks, ") + (used >> 20) + " of " + (size >> 20) + " MiB used";
    }

    void destroy() {
        for (Block block : blocks) {
            block.buffer.destroy(gpu);
        }
        blocks.clear();
    }
}
