package dev.lich.ichor.patch;

import dev.lich.ichor.shaderpack.ShadowCamera;

import java.util.Arrays;

/**
 * Which chunk sections can be in a shader pack's shadow map: those in the world's grid the light's view spans, that can
 * cast a shadow into the camera's, and that aren't deep in the ground. The sun reaches nothing far below the lowest
 * place around that is open to the sky (nor does the sky's light, without which packs draw no sunlight), so what is
 * down there needn't be drawn, nor on 1.8.9 built, for it.
 */
public final class ShadowGrid {
    /** The lowest height open to the sky in a column of sections: of the heights the game keeps for it, or 0. */
    public interface Heights {
        int lowest(int cx, int cz);
    }

    private ShadowCamera light;
    private double x;
    private double y;
    private double z;
    /** The sections to look at, both ends included. */
    public int x0;
    public int x1;
    public int y0;
    public int y1;
    public int z0;
    public int z1;
    /** Of the columns from (x0 - 1, z0 - 1) on, as a section's sides may open to its neighbours. */
    private int[] lowest = new int[0];
    private int width;

    /** Columns' heights are kept for so long, in ns, and up to as much again, so that they don't all end at once. */
    private static final long KEPT = 250_000_000;
    /** A side of the grid they are kept in: more than the widest world's, 32 chunks to each side. */
    private static final int SIDE = 128;
    private final long[] keptColumn = new long[SIDE * SIDE];
    private final long[] keptUntil = new long[SIDE * SIDE];
    private final int[] kept = new int[SIDE * SIDE];
    private Object world;

    /** The sections around the camera, at (x, y, z), of a world's grid of wide x tall x deep. */
    public void begin(Object world, ShadowCamera light, double x, double y, double z, int wide, int tall, int deep, Heights heights) {
        this.light = light;
        this.x = x;
        this.y = y;
        this.z = z;
        int centerX = section(x);
        int centerZ = section(z);
        x0 = Math.max(section(x + light.min[0]), centerX - wide / 2 - 1);
        x1 = Math.min(section(x + light.max[0]), centerX + wide / 2 + 1);
        y0 = Math.max(section(y + light.min[1]), 0);
        y1 = Math.min(section(y + light.max[1]), tall - 1);
        z0 = Math.max(section(z + light.min[2]), centerZ - deep / 2 - 1);
        z1 = Math.min(section(z + light.max[2]), centerZ + deep / 2 + 1);
        width = Math.max(0, x1 - x0 + 3);
        int depth = Math.max(0, z1 - z0 + 3);
        if (lowest.length < width * depth) {
            lowest = new int[width * depth];
        }
        long now = System.nanoTime();
        if (world != this.world) {
            this.world = world;
            Arrays.fill(keptUntil, now);
        }
        for (int cz = 0; cz < depth; cz++) {
            for (int cx = 0; cx < width; cx++) {
                lowest[cz * width + cx] = lowest(x0 - 1 + cx, z0 - 1 + cz, now, heights);
            }
        }
    }

    /** A column's height, looked up again only now and then: it is the least of 256, for hundreds of columns a frame. */
    private int lowest(int cx, int cz, long now, Heights heights) {
        int at = (cz & SIDE - 1) * SIDE + (cx & SIDE - 1);
        long column = (long) cz << 32 | cx & 0xFFFFFFFFL;
        if (keptColumn[at] != column || keptUntil[at] - now <= 0) {
            keptColumn[at] = column;
            keptUntil[at] = now + KEPT + (at * 0x9E3779B9L & 0xFF) * (KEPT >> 8);
            kept[at] = heights.lowest(cx, cz);
        }
        return kept[at];
    }

    private static int section(double at) {
        return (int) Math.floor(at) >> 4;
    }

    /** The lowest section of a column within the grid that light gets to; one past the highest if none has to be drawn. */
    public int bottom(int cx, int cz) {
        double minX = (cx << 4) - x;
        double minZ = (cz << 4) - z;
        if (!light.reaches(minX, (y0 << 4) - y, minZ, minX + 16, (y1 + 1 << 4) - y, minZ + 16)) {
            return y1 + 1;
        }
        if (light.kept(minX, minZ, minX + 16, minZ + 16)) {
            return Math.max(y0, section(y - light.keep));
        }
        int low = Integer.MAX_VALUE;
        for (int dz = 0; dz < 3; dz++) {
            for (int dx = 0; dx < 3; dx++) {
                low = Math.min(low, lowest[(cz - z0 + dz) * width + cx - x0 + dx]);
            }
        }
        // A section more than that one, for what comes in at a slant.
        return Math.max(y0, (low >> 4) - 1);
    }

    /** Whether the light sees a section, and it can cast a shadow into view. */
    public boolean casts(int cx, int cy, int cz) {
        double minX = (cx << 4) - x;
        double minY = (cy << 4) - y;
        double minZ = (cz << 4) - z;
        return light.reaches(minX, minY, minZ, minX + 16, minY + 16, minZ + 16);
    }

    /** The least of a chunk's heights. The game's own least leaves out columns with nothing in them. */
    public static int least(int[] heights) {
        int least = Integer.MAX_VALUE;
        for (int height : heights) {
            least = Math.min(least, height);
        }
        return heights.length == 0 ? 0 : least;
    }
}
