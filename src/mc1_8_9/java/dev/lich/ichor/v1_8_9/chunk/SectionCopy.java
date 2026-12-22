package dev.lich.ichor.v1_8_9.chunk;

import dev.lich.ichor.patch.Settings;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.BlockPos;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * A copy of what a chunk section's build reads of the world, kept with its {@code RegionRenderCache}: the section and
 * two blocks around it. The game's cache finds each block state on first use through the chunk and its storage; the
 * copy reads them all at once, a row at a time, into the cache's own array, with their block ids for
 * {@link ModelMesher}. Biomes are kept per column, as the colour blends of grass, leaves and water ask for nine around
 * every block they colour, each through the world's chunk map. Those blends are kept per block of the section too:
 * the game works one out for every quad that asks, with the temperature noise of nine columns.
 * <p>
 * It returns what the cache and the world would, at the time it was read: a build reads the chunks of a living world
 * from another thread, as the game's does.
 */
public final class SectionCopy {
    static final int SIZE = 20;
    /** The kinds of colour blend ({@code BiomeColorHelper}'s resolvers). */
    public static final int GRASS = 0;
    public static final int FOLIAGE = 1;
    public static final int WATER = 2;
    private static final AtomicInteger STAMPS = new AtomicInteger();
    /** Each thread's colour blends, each marked with the stamp of the copy it belongs to, so none is ever cleared. */
    private static final ThreadLocal<long[]> COLORS = ThreadLocal.withInitial(() -> new long[3 * 4096]);

    private final ChunkCache cache;
    private final World world;
    /** The lowest corner of the region. */
    final int ox;
    final int oy;
    final int oz;
    /** The cache's own array of block states (x * 400 + z * 20 + y), filled by {@link #fill}. */
    final IBlockState[] states;
    /** The block id of each, as {@code Block.getIdFromBlock}. */
    final short[] ids = new short[SIZE * SIZE * SIZE];
    private final BiomeGenBase[] biomes = new BiomeGenBase[SIZE * SIZE];
    private final int stamp;
    private boolean filled;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    /** For the cache {@code cache} of the region whose lowest corner is {@code origin}, with its state array. */
    public SectionCopy(ChunkCache cache, BlockPos origin, IBlockState[] states) {
        this.cache = cache;
        this.world = cache.worldObj;
        this.ox = origin.getX();
        this.oy = origin.getY();
        this.oz = origin.getZ();
        this.states = states;
        int stamp;
        do {
            stamp = STAMPS.incrementAndGet();
        } while (stamp == 0);
        this.stamp = stamp;
        // A section with no blocks around it isn't built: the game asks whether it is before anything else.
        if (!cache.extendedLevelsInChunkCache()) {
            fill();
        }
    }

    /** Reads the block states, unless they have been. */
    void fill() {
        if (filled) {
            return;
        }
        filled = true;
        IBlockState air = Blocks.air.getDefaultState();
        boolean debug = world.getWorldType() == WorldType.DEBUG_WORLD;
        Chunk[][] chunks = cache.chunkArray;
        int i = 0;
        for (int dx = 0; dx < SIZE; dx++) {
            int wx = ox + dx;
            for (int dz = 0; dz < SIZE; dz++) {
                int wz = oz + dz;
                Chunk chunk = chunks[(wx >> 4) - cache.chunkX][(wz >> 4) - cache.chunkZ];
                ExtendedBlockStorage[] storage = chunk.getBlockStorageArray();
                for (int dy = 0; dy < SIZE; dy++, i++) {
                    int wy = oy + dy;
                    if (wy < 0 || wy >= 256) {
                        // RegionRenderCache's own answer outside the world's height.
                        states[i] = air;
                        ids[i] = 0;
                        continue;
                    }
                    if (debug) {
                        // The debug world's chunks make their states up instead of storing them.
                        IBlockState state = chunk.getBlockState(cursor.set(wx, wy, wz));
                        states[i] = state;
                        ids[i] = (short) Block.getIdFromBlock(state.getBlock());
                        continue;
                    }
                    // Chunk.getBlockState: the storage's value, air where there's no storage or no such state.
                    ExtendedBlockStorage section = storage[wy >> 4];
                    IBlockState state = null;
                    int value = 0;
                    if (section != null) {
                        value = section.getData()[(wy & 15) << 8 | (wz & 15) << 4 | (wx & 15)];
                        state = Block.BLOCK_STATE_IDS.getByValue(value);
                    }
                    if (state == null) {
                        states[i] = air;
                        ids[i] = 0;
                    } else {
                        states[i] = state;
                        ids[i] = (short) (value >> 4);
                    }
                }
            }
        }
    }

    /** {@code getBiomeGenForCoords} of the world, kept per column of the region. */
    public BiomeGenBase biome(BlockPos pos) {
        int x = pos.getX() - ox;
        int z = pos.getZ() - oz;
        if (x < 0 || z < 0 || x >= SIZE || z >= SIZE) {
            return world.getBiomeGenForCoords(pos);
        }
        BiomeGenBase biome = biomes[x * SIZE + z];
        if (biome == null) {
            biome = world.getBiomeGenForCoords(pos);
            biomes[x * SIZE + z] = biome;
        }
        return biome;
    }

    /** The copy that {@code world}, a section's region or the mesher drawing one, reads, or null. */
    public static SectionCopy of(IBlockAccess world) {
        if (world instanceof Region region) {
            return region.ichor$copy();
        }
        if (world instanceof ModelMesher mesher) {
            return mesher.copy();
        }
        return null;
    }

    /**
     * {@code BiomeColorHelper}'s colour of {@code kind} at {@code pos}: the average over the 3x3 columns around it, or
     * with Smooth Biomes off its own column's. Kept for the blocks of the section.
     */
    public int color(BlockPos pos, int kind) {
        int x = pos.getX() - ox - 2;
        int y = pos.getY() - oy - 2;
        int z = pos.getZ() - oz - 2;
        if (x < 0 || y < 0 || z < 0 || x >= 16 || y >= 16 || z >= 16) {
            return blend(pos, kind);
        }
        long[] colors = COLORS.get();
        int i = kind << 12 | y << 8 | z << 4 | x;
        long value = colors[i];
        if ((int) (value >>> 32) == stamp) {
            return (int) value;
        }
        int color = blend(pos, kind);
        colors[i] = (long) stamp << 32 | color & 0xFFFFFFFFL;
        return color;
    }

    private int blend(BlockPos pos, int kind) {
        if (!Settings.smoothBiomes()) {
            return color(biome(pos), pos, kind);
        }
        // BiomeColorHelper.getColorAtPos: the sums of the channels, each divided by nine.
        int red = 0;
        int green = 0;
        int blue = 0;
        int px = pos.getX();
        int py = pos.getY();
        int pz = pos.getZ();
        for (int x = px - 1; x <= px + 1; x++) {
            for (int z = pz - 1; z <= pz + 1; z++) {
                cursor.set(x, py, z);
                int color = color(biome(cursor), cursor, kind);
                red += (color & 16711680) >> 16;
                green += (color & 65280) >> 8;
                blue += color & 255;
            }
        }
        return (red / 9 & 255) << 16 | (green / 9 & 255) << 8 | blue / 9 & 255;
    }

    private static int color(BiomeGenBase biome, BlockPos pos, int kind) {
        return switch (kind) {
            case GRASS -> biome.getGrassColorAtPos(pos);
            case FOLIAGE -> biome.getFoliageColorAtPos(pos);
            default -> biome.waterColorMultiplier;
        };
    }
}
