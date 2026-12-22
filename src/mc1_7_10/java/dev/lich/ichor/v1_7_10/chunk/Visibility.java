package dev.lich.ichor.v1_7_10.chunk;

/**
 * Which of a chunk section's six faces see each other through it: the space in the section that isn't opaque cubes,
 * split into connected parts, and for each part the faces it touches. {@link Culling} only goes on from a section
 * through a face that the face it came in by sees. 1.8 brought this to the game ({@code VisGraph}); 1.7.10 draws
 * every section in the frustum.
 * <p>
 * The result is 36 bits: bit {@code a * 6 + b} is set when faces {@code a} and {@code b} see each other. Faces are
 * numbered as {@link Culling}'s directions: down, up, north (-z), south (+z), west (-x), east (+x). Blocks are
 * indexed {@code x | z << 4 | y << 8} within the section, as the chunk builder numbers them.
 */
public final class Visibility {
    /** Every face sees every other: a section that isn't built yet, or has too few opaque blocks to wall anything off. */
    public static final long ALL = (1L << 36) - 1;
    /** Fewer opaque blocks than one side of the section can't separate two faces (the game's VisGraph shortcut). */
    private static final int MIN_WALL = 256;
    /** The blocks on the section's surface, where a connected part has to start to touch a face. */
    private static final int[] SURFACE = surface();

    private Visibility() {
    }

    /** The faces' visibility for a section whose opaque cubes are the set bits of {@code opaque} (64 longs). */
    public static long compute(long[] opaque) {
        int count = 0;
        for (long bits : opaque) {
            count += Long.bitCount(bits);
        }
        if (count < MIN_WALL) {
            return ALL;
        }
        if (count == 4096) {
            return 0;
        }
        long[] seen = opaque.clone();
        int[] queue = new int[4096];
        long result = 0;
        for (int start : SURFACE) {
            if ((seen[start >> 6] >>> start & 1) != 0) {
                continue;
            }
            seen[start >> 6] |= 1L << start;
            int head = 0;
            int tail = 0;
            queue[tail++] = start;
            int faces = 0;
            while (head < tail) {
                int block = queue[head++];
                int x = block & 15;
                int z = block >> 4 & 15;
                int y = block >> 8;
                faces |= faces(x, y, z);
                if (y > 0) tail = visit(block - 256, seen, queue, tail);
                if (y < 15) tail = visit(block + 256, seen, queue, tail);
                if (z > 0) tail = visit(block - 16, seen, queue, tail);
                if (z < 15) tail = visit(block + 16, seen, queue, tail);
                if (x > 0) tail = visit(block - 1, seen, queue, tail);
                if (x < 15) tail = visit(block + 1, seen, queue, tail);
            }
            for (int a = 0; a < 6; a++) {
                if ((faces >> a & 1) != 0) {
                    result |= (long) faces << (a * 6);
                }
            }
        }
        return result;
    }

    private static int visit(int block, long[] seen, int[] queue, int tail) {
        if ((seen[block >> 6] >>> block & 1) == 0) {
            seen[block >> 6] |= 1L << block;
            queue[tail++] = block;
        }
        return tail;
    }

    /** The faces a block at {@code x, y, z} in the section lies on, as bits. */
    private static int faces(int x, int y, int z) {
        int faces = 0;
        if (y == 0) faces |= 1;
        if (y == 15) faces |= 1 << 1;
        if (z == 0) faces |= 1 << 2;
        if (z == 15) faces |= 1 << 3;
        if (x == 0) faces |= 1 << 4;
        if (x == 15) faces |= 1 << 5;
        return faces;
    }

    private static int[] surface() {
        int[] blocks = new int[4096 - 14 * 14 * 14];
        int n = 0;
        for (int block = 0; block < 4096; block++) {
            if (faces(block & 15, block >> 8, block >> 4 & 15) != 0) {
                blocks[n++] = block;
            }
        }
        return blocks;
    }
}
