package dev.lich.ichor.vk;

import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Which ranges of a block of {@code size} bytes are free: best fit, neighbours merged when a range comes back. The
 * blocks are video memory or big buffers that many small objects (chunk meshes, textures) share, since drivers only
 * allow a few thousand allocations of their own.
 * <p>
 * The free ranges are kept by offset, to merge neighbours, and by size, to find the smallest that fits without
 * walking all of them: with thousands of chunk meshes coming and going as the camera moves, a first-fit walk from the
 * block's start over the fragments was a noticeable part of compiling a section.
 */
final class FreeList {
    private record Free(long offset, long size) {
    }

    private static final Comparator<Free> BY_SIZE = Comparator.comparingLong(Free::size).thenComparingLong(Free::offset);

    /** Free ranges: offset to size. */
    private final TreeMap<Long, Long> free = new TreeMap<>();
    /** The same ranges, smallest first. */
    private final TreeSet<Free> bySize = new TreeSet<>(BY_SIZE);
    private long available;

    FreeList(long size) {
        add(0, size);
        available = size;
    }

    /** The offset of {@code size} free bytes aligned to {@code alignment} (a power of two), or -1. */
    long allocate(long size, long alignment) {
        if (size > available) {
            return -1;
        }
        // The smallest range of at least size bytes that still fits once aligned (nearly always the first).
        for (Free range : bySize.tailSet(new Free(-1, size), true)) {
            long start = range.offset();
            long length = range.size();
            long aligned = (start + alignment - 1) & -alignment;
            long end = aligned + size;
            if (end > start + length) {
                continue;
            }
            remove(start, length);
            if (aligned > start) {
                add(start, aligned - start);
            }
            if (end < start + length) {
                add(end, start + length - end);
            }
            available -= size;
            return aligned;
        }
        return -1;
    }

    void release(long offset, long size) {
        available += size;
        Map.Entry<Long, Long> before = free.floorEntry(offset);
        if (before != null && before.getKey() + before.getValue() == offset) {
            remove(before.getKey(), before.getValue());
            offset = before.getKey();
            size += before.getValue();
        }
        Long after = free.get(offset + size);
        if (after != null) {
            remove(offset + size, after);
            size += after;
        }
        add(offset, size);
    }

    private void add(long offset, long size) {
        free.put(offset, size);
        bySize.add(new Free(offset, size));
    }

    private void remove(long offset, long size) {
        free.remove(offset);
        bySize.remove(new Free(offset, size));
    }

    /** Free bytes, in all ranges. */
    long available() {
        return available;
    }

    /** Whether nothing is allocated. */
    boolean isEmpty(long size) {
        return available == size;
    }
}
