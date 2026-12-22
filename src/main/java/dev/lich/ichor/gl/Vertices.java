package dev.lich.ichor.gl;

import dev.lich.ichor.vk.Renderer;
import org.lwjgl.system.MemoryUtil;

/**
 * A growable run of vertices in the renderer's format, in native memory:
 * <pre>
 *  0 position   3 x float
 * 12 color      4 x unsigned byte (normalized)
 * 16 texcoord 0 2 x float
 * 24 texcoord 1 2 x float (the lightmap's)
 * 32 normal     4 x signed byte (normalized)
 * </pre>
 */
final class Vertices {
    static final int SIZE = Renderer.VERTEX_SIZE;

    long address;
    int capacity;
    int count;

    Vertices(int capacity) {
        this.capacity = capacity;
        address = MemoryUtil.nmemAlloc((long) capacity * SIZE);
    }

    void clear() {
        count = 0;
    }

    /** Room for {@code more} vertices after {@link #count}; returns the address of vertex {@link #count}. */
    long reserve(int more) {
        if (count + more > capacity) {
            int grown = Math.max(capacity * 2, count + more);
            address = MemoryUtil.nmemRealloc(address, (long) grown * SIZE);
            capacity = grown;
        }
        return address + (long) count * SIZE;
    }

    long at(int index) {
        return address + (long) index * SIZE;
    }

    /** Appends a copy of vertex {@code index} of {@code from}. */
    void copyFrom(Vertices from, int index) {
        long target = reserve(1);
        MemoryUtil.memCopy(from.at(index), target, SIZE);
        count++;
    }

    static int packColor(float r, float g, float b, float a) {
        return unorm(r) | unorm(g) << 8 | unorm(b) << 16 | unorm(a) << 24;
    }

    static int packNormal(float x, float y, float z) {
        return snorm(x) | snorm(y) << 8 | snorm(z) << 16;
    }

    private static int unorm(float value) {
        return Math.round(Math.max(0f, Math.min(1f, value)) * 255f);
    }

    private static int snorm(float value) {
        return Math.round(Math.max(-1f, Math.min(1f, value)) * 127f) & 0xFF;
    }
}
