package dev.lich.ichor.vk;

import java.util.ArrayList;
import java.util.List;

import static dev.lich.ichor.lwjgl.vulkan.VK10.*;

/**
 * One frame's scratch memory, written by the CPU and read by the GPU during that frame only: vertices drawn
 * straight from the game's buffers, each draw's own data and indirect commands, texture pixels on their way to an
 * image. Space is handed out front to back and all of it is reused once the frame has been drawn. It grows by
 * whole buffers; a request bigger than a buffer gets one of its own, which is dropped after the frame.
 */
final class Stream {
    static final int CHUNK = 8 << 20;
    private static final int USAGE = VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK_BUFFER_USAGE_INDEX_BUFFER_BIT
            | VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT;

    private final Device gpu;
    private final List<GpuBuffer> chunks = new ArrayList<>();
    private final List<GpuBuffer> oversized = new ArrayList<>();
    private int chunk = -1;
    private long used;
    private long total;

    /** The last allocation: its buffer, the offset in it and where to write. */
    long buffer;
    long offset;
    long address;

    Stream(Device gpu) {
        this.gpu = gpu;
    }

    /** Reserves {@code size} bytes at a multiple of {@code alignment}; the result is in the fields. */
    void allocate(long size, long alignment) {
        total += size;
        if (size > CHUNK) {
            GpuBuffer own = new GpuBuffer(gpu, size, USAGE, GpuBuffer.Memory.UPLOAD);
            oversized.add(own);
            buffer = own.handle;
            offset = 0;
            address = own.address;
            return;
        }
        long start = (used + alignment - 1) / alignment * alignment;
        if (chunk < 0 || start + size > CHUNK) {
            chunk++;
            if (chunk == chunks.size()) {
                chunks.add(new GpuBuffer(gpu, CHUNK, USAGE, GpuBuffer.Memory.UPLOAD));
            }
            start = 0;
        }
        GpuBuffer current = chunks.get(chunk);
        buffer = current.handle;
        offset = start;
        address = current.address + start;
        used = start + size;
    }

    /** Bytes handed out since the last {@link #reset}. */
    long total() {
        return total;
    }

    /** Everything handed out is free again: only once the GPU is done with the frame. */
    void reset() {
        for (GpuBuffer own : oversized) {
            own.destroy(gpu);
        }
        oversized.clear();
        // Keep what a busy frame needs, but not the peak forever.
        while (chunks.size() > Math.max(2, chunk + 2)) {
            chunks.remove(chunks.size() - 1).destroy(gpu);
        }
        chunk = -1;
        used = 0;
        total = 0;
    }

    void destroy() {
        reset();
        for (GpuBuffer buffer : chunks) {
            buffer.destroy(gpu);
        }
        chunks.clear();
    }
}
