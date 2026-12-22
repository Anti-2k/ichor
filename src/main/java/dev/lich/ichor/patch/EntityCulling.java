package dev.lich.ichor.patch;

import dev.lich.ichor.options.Options;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Entity Culling and Block Entity Culling (as the Entity Culling mod): entities and block entities hidden behind solid
 * blocks aren't drawn. A thread of its own traces lines of sight from the camera to points of each one's box through
 * the blocks (a voxel walk, a block at a time); one no line reaches past solid ({@code isOpaqueCube}) blocks is
 * hidden. The render thread asks {@link #blockVisible} and {@link #entityVisible} of everything it would draw (after
 * the frustum and the sections' tests), which notes it for the next round, and hands the thread a round at most every
 * {@link #ROUND_NANOS} ({@link #frame}): the camera, what was asked about, and a snapshot of the world's blocks
 * ({@link Voxels}, each version's). A round's answers hold until the next; anything not traced yet, or with the camera
 * moved on since, is drawn. An entity moves between rounds: its box is traced grown by two ticks of its movement.
 */
public final class EntityCulling {
    /** The world's blocks as the thread reads them: whether the block at x, y, z is solid. Any thread. */
    public interface Voxels {
        boolean opaque(int x, int y, int z);
    }

    private static final long ROUND_NANOS = 25_000_000L;
    /** How far the camera may have moved from where a round traced from before its answers are dropped. */
    private static final double STALE_DISTANCE_SQ = 1.0;
    /** Entities farther than this aren't traced (drawn), as the Entity Culling mod's tracing distance: long lines cost. */
    public static final int ENTITY_DISTANCE = 128;

    private static long[] blockRequests = new long[256];
    private static int blockCount;
    private static int[] entityRequests = new int[256];
    private static double[] entityBoxes = new double[256 * 6];
    private static int entityCount;
    private static long lastRound;
    private static final AtomicBoolean busy = new AtomicBoolean();
    private static volatile Result result;
    private static Thread thread;
    private static final Object LOCK = new Object();
    private static Round pending;

    private record Round(double x, double y, double z, long[] blocks, int blockCount, int[] entities, double[] boxes,
                         int entityCount, Voxels voxels, int blockDistance) {
    }

    /** A round's answers: the camera it traced from, and the block entities (by position) and entities (by id) it found hidden. */
    private record Result(double x, double y, double z, KeySet blocks, KeySet entities, String counts) {
    }

    private static final long EMPTY = Long.MIN_VALUE;

    /** An open-addressed set of longs, filled once by the thread and then only read. */
    private static final class KeySet {
        private final long[] keys;
        private final int mask;

        KeySet(int count) {
            int capacity = Integer.highestOneBit(Math.max(4, count * 2)) * 2;
            keys = new long[capacity];
            Arrays.fill(keys, EMPTY);
            mask = capacity - 1;
        }

        void add(long key) {
            int i = (int) mix(key) & mask;
            while (keys[i] != EMPTY) {
                if (keys[i] == key) {
                    return;
                }
                i = (i + 1) & mask;
            }
            keys[i] = key;
        }

        boolean contains(long key) {
            int i = (int) mix(key) & mask;
            while (true) {
                long k = keys[i];
                if (k == key) {
                    return true;
                }
                if (k == EMPTY) {
                    return false;
                }
                i = (i + 1) & mask;
            }
        }
    }

    private EntityCulling() {
    }

    public static boolean blocksOn() {
        return Options.BLOCK_ENTITY_CULLING.on();
    }

    public static boolean entitiesOn() {
        return Options.ENTITY_CULLING.on();
    }

    private static long pack(int x, int y, int z) {
        return (long) (x & 0x3FFFFFF) << 38 | (long) (z & 0x3FFFFFF) << 12 | (y & 0xFFF);
    }

    private static long mix(long key) {
        key *= 0x9E3779B97F4A7C15L;
        return key ^ key >>> 29;
    }

    private static double cameraX;
    private static double cameraY;
    private static double cameraZ;

    /** The last round's answers if they still hold from where the camera is now, or null. */
    private static Result current() {
        Result answers = result;
        if (answers == null) {
            return null;
        }
        double dx = answers.x - cameraX;
        double dy = answers.y - cameraY;
        double dz = answers.z - cameraZ;
        return dx * dx + dy * dy + dz * dz > STALE_DISTANCE_SQ ? null : answers;
    }

    /**
     * Whether the block entity at x, y, z is drawn, as the last round found from where the camera is now
     * ({@code cameraX..Z}, as given to {@link #frame}); noted for the next round. Render thread.
     */
    public static boolean blockVisible(int x, int y, int z) {
        if (!blocksOn()) {
            return true;
        }
        long key = pack(x, y, z);
        if (blockCount == blockRequests.length) {
            blockRequests = Arrays.copyOf(blockRequests, blockCount * 2);
        }
        blockRequests[blockCount++] = key;
        Result answers = current();
        return answers == null || !answers.blocks.contains(key);
    }

    /**
     * Whether the entity with this id, its box {@code minX..maxZ} and moving by {@code dx, dy, dz} a tick, is drawn, as
     * the last round found; noted for the next round. Render thread.
     */
    public static boolean entityVisible(int id, double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                        double dx, double dy, double dz) {
        if (!entitiesOn()) {
            return true;
        }
        double ex = cameraX - (minX + maxX) * 0.5;
        double ey = cameraY - (minY + maxY) * 0.5;
        double ez = cameraZ - (minZ + maxZ) * 0.5;
        if (ex * ex + ey * ey + ez * ez > ENTITY_DISTANCE * ENTITY_DISTANCE) {
            return true;
        }
        if (entityCount == entityRequests.length) {
            entityRequests = Arrays.copyOf(entityRequests, entityCount * 2);
            entityBoxes = Arrays.copyOf(entityBoxes, entityCount * 12);
        }
        int b = entityCount * 6;
        double gx = 2 * Math.abs(dx);
        double gy = 2 * Math.abs(dy);
        double gz = 2 * Math.abs(dz);
        entityBoxes[b] = minX - gx;
        entityBoxes[b + 1] = minY - gy;
        entityBoxes[b + 2] = minZ - gz;
        entityBoxes[b + 3] = maxX + gx;
        entityBoxes[b + 4] = maxY + gy;
        entityBoxes[b + 5] = maxZ + gz;
        entityRequests[entityCount++] = id;
        Result answers = current();
        return answers == null || !answers.entities.contains(id);
    }

    /**
     * At the start of the frame's entities, with the camera (the eye) where it is: hands the thread what was asked
     * about since the last round, if it's done with that one and the time has come. {@code voxels} is asked for only
     * then, and must reach {@link #ENTITY_DISTANCE} and {@code blockDistance}. {@code blockDistance}: the farthest a
     * block entity is drawn, in blocks. Render thread.
     */
    public static void frame(double x, double y, double z, Supplier<Voxels> voxels, int blockDistance) {
        cameraX = x;
        cameraY = y;
        cameraZ = z;
        if (!blocksOn() && !entitiesOn()) {
            reset();
            return;
        }
        long now = System.nanoTime();
        if (blockCount + entityCount == 0 || now - lastRound < ROUND_NANOS || busy.get()) {
            // The thread is behind (or the frames come fast): what was asked since is asked again later.
            if (blockCount > 1 << 16) {
                blockCount = 0;
            }
            if (entityCount > 1 << 16) {
                entityCount = 0;
            }
            return;
        }
        lastRound = now;
        busy.set(true);
        Round round = new Round(x, y, z, Arrays.copyOf(blockRequests, blockCount), blockCount,
                Arrays.copyOf(entityRequests, entityCount), Arrays.copyOf(entityBoxes, entityCount * 6), entityCount,
                voxels.get(), blockDistance);
        blockCount = 0;
        entityCount = 0;
        synchronized (LOCK) {
            pending = round;
            LOCK.notifyAll();
        }
        if (thread == null) {
            thread = new Thread(EntityCulling::run, "Ichor entity culling");
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            thread.start();
        }
    }

    /** What the last round found, for the {@code culled} debug command. */
    public static String describe() {
        Result answers = result;
        return answers == null ? "no answers (off, third person or none traced yet)" : answers.counts();
    }

    /** A new world, or the camera in third person: the last answers go. */
    public static void reset() {
        result = null;
        blockCount = 0;
        entityCount = 0;
    }

    private static void run() {
        while (true) {
            Round round;
            synchronized (LOCK) {
                while (pending == null) {
                    try {
                        LOCK.wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                round = pending;
                pending = null;
            }
            try {
                result = trace(round);
            } catch (RuntimeException e) {
                // A chunk changed under the walk: the round's answers are dropped (everything drawn).
                result = null;
            } finally {
                busy.set(false);
            }
        }
    }

    private static Result trace(Round round) {
        long[] positions = round.blocks();
        int count = round.blockCount();
        Arrays.sort(positions, 0, count);
        KeySet hiddenBlocks = new KeySet(count);
        int tracedBlocks = 0;
        int hiddenBlockCount = 0;
        long previous = EMPTY;
        double max = round.blockDistance() + 2;
        for (int n = 0; n < count; n++) {
            long key = positions[n];
            if (key == previous) {
                continue;
            }
            previous = key;
            int x = (int) (key >> 38);
            int z = (int) (key << 26 >> 38);
            int y = (int) (key & 0xFFF);
            if (y >= 0x800) {
                y -= 0x1000;
            }
            double dx = x + 0.5 - round.x();
            double dy = y + 0.5 - round.y();
            double dz = z + 0.5 - round.z();
            if (dx * dx + dy * dy + dz * dz > max * max) {
                continue;
            }
            tracedBlocks++;
            if (blockSeen(round, x, y, z)) {
                continue;
            }
            hiddenBlocks.add(key);
            hiddenBlockCount++;
        }
        int entities = round.entityCount();
        int[] ids = round.entities();
        double[] boxes = round.boxes();
        KeySet done = new KeySet(entities);
        KeySet hiddenEntities = new KeySet(entities);
        int tracedEntities = 0;
        int hiddenEntityCount = 0;
        for (int n = entities - 1; n >= 0; n--) {
            // An entity asked about in several frames since the last round: its latest box.
            if (done.contains(ids[n])) {
                continue;
            }
            done.add(ids[n]);
            tracedEntities++;
            int b = n * 6;
            if (!boxSeen(round, boxes[b], boxes[b + 1], boxes[b + 2], boxes[b + 3], boxes[b + 4], boxes[b + 5])) {
                hiddenEntities.add(ids[n]);
                hiddenEntityCount++;
            }
        }
        return new Result(round.x(), round.y(), round.z(), hiddenBlocks, hiddenEntities,
                hiddenEntityCount + " of " + tracedEntities + " entities hidden, " + hiddenBlockCount + " of " + tracedBlocks
                        + " block entities");
    }

    /** The points of a block entity's box the lines of sight go to: its corners pulled in a little, and its middle. */
    private static final double[] POINTS = {
            0.5, 0.5, 0.5,
            0.05, 0.05, 0.05, 0.95, 0.05, 0.05, 0.05, 0.95, 0.05, 0.95, 0.95, 0.05,
            0.05, 0.05, 0.95, 0.95, 0.05, 0.95, 0.05, 0.95, 0.95, 0.95, 0.95, 0.95};

    /** Whether any line of sight from the camera reaches a point of the block at x, y, z (or the block above it). */
    private static boolean blockSeen(Round round, int x, int y, int z) {
        double ex = round.x();
        double ey = round.y();
        double ez = round.z();
        int cx = (int) Math.floor(ex);
        int cy = (int) Math.floor(ey);
        int cz = (int) Math.floor(ez);
        if (Math.abs(cx - x) <= 1 && Math.abs(cy - y) <= 2 && Math.abs(cz - z) <= 1) {
            return true;
        }
        Voxels voxels = round.voxels();
        // The block and the one above (banners and standing signs reach into it).
        for (int part = 0; part < 2; part++) {
            if (part == 1 && voxels.opaque(x, y + 1, z)) {
                break;
            }
            for (int p = 0; p < POINTS.length; p += 3) {
                if (clear(voxels, ex, ey, ez, x + POINTS[p], y + part + POINTS[p + 1], z + POINTS[p + 2])) {
                    return true;
                }
            }
        }
        return false;
    }

    /** At most this many points across a face of an entity's box, along each of its sides. */
    private static final int MAX_FACE_POINTS = 5;

    /**
     * Whether any line of sight from the camera reaches a point of the box: its middle, and a grid (a point about every
     * block, corners pulled in a little) over each face turned towards the camera. Seen from within a block of it.
     */
    private static boolean boxSeen(Round round, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        double ex = round.x();
        double ey = round.y();
        double ez = round.z();
        if (ex > minX - 1 && ex < maxX + 1 && ey > minY - 1 && ey < maxY + 1 && ez > minZ - 1 && ez < maxZ + 1) {
            return true;
        }
        Voxels voxels = round.voxels();
        if (clear(voxels, ex, ey, ez, (minX + maxX) * 0.5, (minY + maxY) * 0.5, (minZ + maxZ) * 0.5)) {
            return true;
        }
        double[] lo = {minX, minY, minZ};
        double[] hi = {maxX, maxY, maxZ};
        double[] eye = {ex, ey, ez};
        double[] point = new double[3];
        for (int axis = 0; axis < 3; axis++) {
            double face;
            if (eye[axis] < lo[axis]) {
                face = lo[axis] + 0.01;
            } else if (eye[axis] > hi[axis]) {
                face = hi[axis] - 0.01;
            } else {
                continue;
            }
            int u = (axis + 1) % 3;
            int v = (axis + 2) % 3;
            int nu = points(hi[u] - lo[u]);
            int nv = points(hi[v] - lo[v]);
            point[axis] = face;
            for (int i = 0; i < nu; i++) {
                point[u] = spread(lo[u], hi[u], i, nu);
                for (int j = 0; j < nv; j++) {
                    point[v] = spread(lo[v], hi[v], j, nv);
                    if (clear(voxels, ex, ey, ez, point[0], point[1], point[2])) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static int points(double size) {
        return Math.min(MAX_FACE_POINTS, Math.max(2, (int) Math.ceil(size) + 1));
    }

    /** The i-th of n points from lo to hi, the ends pulled in a little (a box's edge is often a block's face). */
    private static double spread(double lo, double hi, int i, int n) {
        double inset = Math.min(0.05, (hi - lo) * 0.25);
        return lo + inset + (hi - lo - 2 * inset) * i / (n - 1);
    }

    /**
     * Whether the line from the eye to the target point meets no solid block before the target's block (Amanatides and
     * Woo's walk through the grid, a block at a time). Neither the eye's block nor the target's counts.
     */
    private static boolean clear(Voxels voxels, double x0, double y0, double z0, double x1, double y1, double z1) {
        int x = (int) Math.floor(x0);
        int y = (int) Math.floor(y0);
        int z = (int) Math.floor(z0);
        int tx = (int) Math.floor(x1);
        int ty = (int) Math.floor(y1);
        int tz = (int) Math.floor(z1);
        double dx = x1 - x0;
        double dy = y1 - y0;
        double dz = z1 - z0;
        int stepX = dx > 0 ? 1 : dx < 0 ? -1 : 0;
        int stepY = dy > 0 ? 1 : dy < 0 ? -1 : 0;
        int stepZ = dz > 0 ? 1 : dz < 0 ? -1 : 0;
        double deltaX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dx);
        double deltaY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dy);
        double deltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dz);
        double maxX = stepX == 0 ? Double.POSITIVE_INFINITY : (stepX > 0 ? x + 1 - x0 : x0 - x) * deltaX;
        double maxY = stepY == 0 ? Double.POSITIVE_INFINITY : (stepY > 0 ? y + 1 - y0 : y0 - y) * deltaY;
        double maxZ = stepZ == 0 ? Double.POSITIVE_INFINITY : (stepZ > 0 ? z + 1 - z0 : z0 - z) * deltaZ;
        // At most as many steps as blocks the line crosses, and a few more for rounding.
        int steps = Math.abs(tx - x) + Math.abs(ty - y) + Math.abs(tz - z) + 3;
        if (x == tx && y == ty && z == tz) {
            return true;
        }
        for (int i = 0; i < steps; i++) {
            if (maxX < maxY && maxX < maxZ) {
                x += stepX;
                maxX += deltaX;
            } else if (maxY < maxZ) {
                y += stepY;
                maxY += deltaY;
            } else {
                z += stepZ;
                maxZ += deltaZ;
            }
            if (x == tx && y == ty && z == tz) {
                return true;
            }
            if (voxels.opaque(x, y, z)) {
                return false;
            }
        }
        return true;
    }
}
