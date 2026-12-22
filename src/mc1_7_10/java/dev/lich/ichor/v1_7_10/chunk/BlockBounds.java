package dev.lich.ichor.v1_7_10.chunk;

import net.minecraft.block.Block;
import net.minecraft.util.IIcon;

import java.util.IdentityHashMap;

/**
 * A block's bounding box per chunk builder thread. 1.7.10 keeps a block's bounds in the one {@code Block} object, and
 * the game's renderers for stairs, slabs, fences, doors, panes and most other shapes set them
 * ({@code setBlockBoundsBasedOnState}) and read them back for every block they draw, as the main thread does for
 * collisions and the integrated server for its physics. {@link BoundsRedirect} makes every read and write of the six
 * fields a call here: a builder thread ({@link Tessellators.Worker}) gets bounds of its own per block, which start as
 * the block's at the time; every other thread reads and writes the fields as before.
 * <p>
 * Two other fields the renderers read are set by the main thread for a moment and reset: a stair's flag for its
 * ray trace ({@code BlockStairs.collisionRayTrace} tests each of its parts) and the piston head's face while a moving
 * piston is drawn ({@code TileEntityRendererPiston}). A builder thread reads them as they are at rest.
 */
public final class BlockBounds {
    private static final int MIN_X = 0;
    private static final int MIN_Y = 1;
    private static final int MIN_Z = 2;
    private static final int MAX_X = 3;
    private static final int MAX_Y = 4;
    private static final int MAX_Z = 5;

    private final IdentityHashMap<Block, double[]> bounds = new IdentityHashMap<>();
    /** The block last asked for: a renderer reads and writes one block's bounds many times in a row. */
    private Block last;
    private double[] lastBounds;

    BlockBounds() {
    }

    /** This thread's bounds of the block, from the block's own the first time. */
    private double[] of(Block block) {
        if (block == last) {
            return lastBounds;
        }
        double[] value = bounds.get(block);
        if (value == null) {
            value = new double[]{block.minX, block.minY, block.minZ, block.maxX, block.maxY, block.maxZ};
            bounds.put(block, value);
        }
        last = block;
        lastBounds = value;
        return value;
    }

    private static double get(Block block, int which, double field) {
        return Thread.currentThread() instanceof Tessellators.Worker worker ? worker.bounds.of(block)[which] : field;
    }

    private static BlockBounds worker() {
        return Thread.currentThread() instanceof Tessellators.Worker worker ? worker.bounds : null;
    }

    public static double minX(Block block) {
        return get(block, MIN_X, block.minX);
    }

    public static double minY(Block block) {
        return get(block, MIN_Y, block.minY);
    }

    public static double minZ(Block block) {
        return get(block, MIN_Z, block.minZ);
    }

    public static double maxX(Block block) {
        return get(block, MAX_X, block.maxX);
    }

    public static double maxY(Block block) {
        return get(block, MAX_Y, block.maxY);
    }

    public static double maxZ(Block block) {
        return get(block, MAX_Z, block.maxZ);
    }

    public static void setMinX(Block block, double value) {
        BlockBounds worker = worker();
        if (worker == null) {
            block.minX = value;
        } else {
            worker.of(block)[MIN_X] = value;
        }
    }

    public static void setMinY(Block block, double value) {
        BlockBounds worker = worker();
        if (worker == null) {
            block.minY = value;
        } else {
            worker.of(block)[MIN_Y] = value;
        }
    }

    public static void setMinZ(Block block, double value) {
        BlockBounds worker = worker();
        if (worker == null) {
            block.minZ = value;
        } else {
            worker.of(block)[MIN_Z] = value;
        }
    }

    public static void setMaxX(Block block, double value) {
        BlockBounds worker = worker();
        if (worker == null) {
            block.maxX = value;
        } else {
            worker.of(block)[MAX_X] = value;
        }
    }

    public static void setMaxY(Block block, double value) {
        BlockBounds worker = worker();
        if (worker == null) {
            block.maxY = value;
        } else {
            worker.of(block)[MAX_Y] = value;
        }
    }

    public static void setMaxZ(Block block, double value) {
        BlockBounds worker = worker();
        if (worker == null) {
            block.maxZ = value;
        } else {
            worker.of(block)[MAX_Z] = value;
        }
    }

    /** A read of {@code BlockStairs}' ray trace flag: false on a builder thread, as it is outside a ray trace. */
    public static boolean stairRayTrace(boolean value) {
        return !(Thread.currentThread() instanceof Tessellators.Worker) && value;
    }

    /** A read of the piston head's face override: none on a builder thread, as outside a moving piston's drawing. */
    public static IIcon pistonFace(IIcon value) {
        return Thread.currentThread() instanceof Tessellators.Worker ? null : value;
    }
}
